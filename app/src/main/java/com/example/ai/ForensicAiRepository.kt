package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.DvrPreset
import com.example.model.ForensicAiReport
import com.example.model.OutputResolution
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "ForensicAiRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_RESTORE_TIMEOUT_MS = 65_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class ForensicAiRepository {

    private val forensicReportSchema = Schema.obj(
        properties = mapOf(
            "sceneAssessment" to Schema.string(
                description = "Concise forensic summary in Persian describing the scene, clarity, and key subjects"
            ),
            "lightingAndArtifacts" to Schema.string(
                description = "Analysis in Persian of DVR compression, motion blur, IR night lighting, or glare"
            ),
            "plateCandidates" to Schema.array(
                items = Schema.string(),
                description = "Readable or partially reconstructed license plate strings observed across frames"
            ),
            "vehicleDescriptions" to Schema.array(
                items = Schema.string(),
                description = "Vehicle descriptions in Persian (type, color, make/model estimate, direction)"
            ),
            "subjectDescriptions" to Schema.array(
                items = Schema.string(),
                description = "Person/face descriptions in Persian (clothing, posture, distinguishing visual cues)"
            ),
            "forensicRecommendations" to Schema.array(
                items = Schema.string(),
                description = "Actionable enhancement recommendations in Persian"
            )
        )
    )

    private val systemPrompt = """
        You are an objective forensic optical analyst assisting a user reviewing blurry, low-light, or DVR/CCTV images.
        Analyze ONLY what is visually grounded in the supplied image(s). Never fabricate exact license plate numbers or identities if unreadable; mark uncertain characters with '?' and explain visual evidence in clear, concise Persian (Farsi).
    """.trimIndent()

    private fun buildAnalysisConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = forensicReportSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryAnalysisModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildAnalysisConfig(ThinkingLevel.LOW),
            systemInstruction = content { text(systemPrompt) }
        )
    }

    private val fallbackAnalysisModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildAnalysisConfig(ThinkingLevel.MINIMAL),
            systemInstruction = content { text(systemPrompt) }
        )
    }

    private fun createRestoreModel(aspectRatio: AspectRatio, imageSize: ImageSize): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(aspectRatio)
                    .setImageSize(imageSize)
                    .build()
            }
        )

    private fun selectClosestAspectRatio(width: Int, height: Int): AspectRatio {
        if (width <= 0 || height <= 0) return AspectRatio.SQUARE_1x1
        val ratio = width.toFloat() / height.toFloat()
        val candidates = listOf(
            AspectRatio.SQUARE_1x1 to 1.0f,
            AspectRatio.PORTRAIT_4x5 to 0.8f,
            AspectRatio.LANDSCAPE_5x4 to 1.25f,
            AspectRatio.PORTRAIT_3x4 to 0.75f,
            AspectRatio.LANDSCAPE_4x3 to (4f / 3f),
            AspectRatio.PORTRAIT_2x3 to (2f / 3f),
            AspectRatio.LANDSCAPE_3x2 to 1.5f,
            AspectRatio.PORTRAIT_9x16 to (9f / 16f),
            AspectRatio.LANDSCAPE_16x9 to (16f / 9f),
            AspectRatio.LANDSCAPE_21x9 to (21f / 9f)
        )
        return candidates.minByOrNull { abs(it.second - ratio) }?.first ?: AspectRatio.SQUARE_1x1
    }

    private fun selectTargetImageSize(resolution: OutputResolution): ImageSize = when (resolution) {
        OutputResolution.R360P,
        OutputResolution.R720P,
        OutputResolution.R760P -> ImageSize.SIZE_1K
        OutputResolution.R1080P -> ImageSize.SIZE_2K
        OutputResolution.R4K -> ImageSize.SIZE_4K
    }

    private fun buildRestorationPrompt(
        preset: DvrPreset,
        refCount: Int
    ): String {
        val presetDirective = when (preset) {
            DvrPreset.BALANCED ->
                "Perform realistic, crisp optical super-resolution and deblurring on all subjects, faces, objects, and backgrounds."
            DvrPreset.DVR_DEINTERLACE ->
                "Remove CCTV/DVR analog interlacing lines, macroblocking, H.264 compression artifacts, and heavy sensor noise while recovering real optical sharpness."
            DvrPreset.NIGHT_IR ->
                "Naturally brighten underexposed dark areas and lift shadow detail with clean noise reduction so subjects in low-light/night footage are clearly visible without blowing out lights or washing out blacks."
            DvrPreset.MOTION_DEBLUR ->
                "Perform aggressive motion-blur deconvolution to freeze and clarify moving people, vehicles, edges, and text into sharp focus."
            DvrPreset.PLATE_GLARE ->
                "Suppress blinding headlight glare and reflections, equalize dynamic range around vehicles, and recover maximum sharpness and legibility of license plate characters and surrounding bumper/car details."
        }
        val refDirective = if (refCount > 0) {
            " Use the $refCount additional reference frame(s) of the same scene to combine complementary sharp detail, remove blur, and reduce noise in the primary image."
        } else {
            ""
        }
        return "You are a professional optical photograph restoration and super-resolution system. " +
            "Restore the FIRST supplied image into a genuinely sharp, clear, high-resolution, natural-looking photograph. " +
            "$presetDirective$refDirective " +
            "Crucial rules: " +
            "1) Remove blur, out-of-focus softness, pixelation, grain, JPEG/DVR compression blocks, and haze so people, faces, clothing, vehicles, signs, and objects are clearly visible. " +
            "2) Preserve the EXACT original camera framing, aspect ratio, perspective, natural colors, natural lighting, positions, and identity of every subject and object. " +
            "3) Do NOT apply any stylistic filter, color grading, HDR halo, oversaturation, vignette, oil-painting smoothing, or artificial sharpening rings. " +
            "4) Do NOT invent unrelated objects, alter text content, or crop the scene. Return only the clean restored photograph."
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryAnalysisModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient failure; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackAnalysisModel) }
    }

    suspend fun analyzeForensicFrames(
        enhancedPrimary: Bitmap,
        referenceFrames: List<Bitmap> = emptyList(),
        presetCode: String
    ): ForensicAiReport {
        val scaledPrimary = scaleForAiPayload(enhancedPrimary, maxDim = 1280)
        val scaledRefs = referenceFrames.take(3).map { scaleForAiPayload(it, maxDim = 960) }

        val promptContent = content {
            image(scaledPrimary)
            scaledRefs.forEach { ref -> image(ref) }
            text(
                "Perform a forensic visual inspection of the primary restored frame (and ${scaledRefs.size} supplementary frames if provided). " +
                    "Active mode: $presetCode. Extract visible license plate characters (mark unclear chars with '?'), vehicle attributes, person/face visual traits, and visual artifact notes in Persian."
            )
        }

        val jsonString = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (scaledPrimary !== enhancedPrimary) scaledPrimary.recycle()
        scaledRefs.forEachIndexed { idx, bmp ->
            if (bmp !== referenceFrames[idx]) bmp.recycle()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("پاسخی از سامانه تحلیل دریافت نشد.")
        }

        val json = JSONObject(jsonString)
        return ForensicAiReport(
            sceneAssessment = json.optString("sceneAssessment", ""),
            lightingAndArtifacts = json.optString("lightingAndArtifacts", ""),
            plateCandidates = json.optJSONArray("plateCandidates")?.toStringList().orEmpty(),
            vehicleDescriptions = json.optJSONArray("vehicleDescriptions")?.toStringList().orEmpty(),
            subjectDescriptions = json.optJSONArray("subjectDescriptions")?.toStringList().orEmpty(),
            forensicRecommendations = json.optJSONArray("forensicRecommendations")?.toStringList().orEmpty()
        )
    }

    suspend fun deepRestoreImageWithGemini(
        cleanPrimary: Bitmap,
        referenceFrames: List<Bitmap> = emptyList(),
        resolution: OutputResolution = OutputResolution.R1080P,
        preset: DvrPreset = DvrPreset.BALANCED
    ): Bitmap {
        val scaledPrimary = scaleForAiPayload(cleanPrimary, maxDim = 1536)
        val scaledRefs = referenceFrames.take(3).map { scaleForAiPayload(it, maxDim = 1024) }
        val aspectRatio = selectClosestAspectRatio(cleanPrimary.width, cleanPrimary.height)
        val requestedSize = selectTargetImageSize(resolution)
        val promptText = buildRestorationPrompt(preset, scaledRefs.size)

        val promptContent = content {
            image(scaledPrimary)
            scaledRefs.forEach { image(it) }
            text(promptText)
        }

        try {
            val primaryAttempt = runCatching {
                val model = createRestoreModel(aspectRatio, requestedSize)
                withTimeout(IMAGE_RESTORE_TIMEOUT_MS) {
                    model.generateContent(promptContent)
                }
            }

            val response = primaryAttempt.getOrElse { firstErr ->
                if (firstErr is CancellationException && firstErr !is TimeoutCancellationException) {
                    throw firstErr
                }
                if (requestedSize != ImageSize.SIZE_1K) {
                    Log.w(TAG, "Image restore at $requestedSize failed; retrying at SIZE_1K", firstErr)
                    val fallbackModel = createRestoreModel(aspectRatio, ImageSize.SIZE_1K)
                    withTimeout(IMAGE_RESTORE_TIMEOUT_MS) {
                        fallbackModel.generateContent(promptContent)
                    }
                } else {
                    throw firstErr
                }
            }

            val restoredBitmap = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
                ?.image

            return restoredBitmap
                ?: throw IllegalStateException("خروجی تصویری از موتور بازسازی دریافت نشد.")
        } finally {
            if (scaledPrimary !== cleanPrimary) scaledPrimary.recycle()
            scaledRefs.forEachIndexed { idx, bmp ->
                if (bmp !== referenceFrames[idx]) bmp.recycle()
            }
        }
    }

    private fun scaleForAiPayload(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxCurrent = max(bitmap.width, bitmap.height)
        if (maxCurrent <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxCurrent.toFloat()
        val w = max(1, (bitmap.width * ratio).roundToInt())
        val h = max(1, (bitmap.height * ratio).roundToInt())
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    private fun org.json.JSONArray.toStringList(): List<String> =
        (0 until length()).mapNotNull { idx ->
            optString(idx)?.takeIf { it.isNotBlank() }
        }
}
