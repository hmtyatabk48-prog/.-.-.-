package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.ForensicAiReport
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ImagePart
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
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "ForensicAiRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_GEN_TIMEOUT_MS = 60_000L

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
                description = "Actionable enhancement recommendations in Persian (e.g. glare suppression, multi-frame fusion)"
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

    private val deepRestoreModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )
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
                "Perform a forensic visual inspection of the primary enhanced frame (and ${scaledRefs.size} supplementary frames if provided). " +
                    "Active filter preset: $presetCode. Extract visible license plate characters (mark unclear chars with '?'), vehicle attributes, person/face visual traits, and DVR artifact notes in Persian."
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
            throw IllegalStateException("مدل هوش مصنوعی پاسخ خالی برگرداند.")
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
        primary: Bitmap,
        referenceFrames: List<Bitmap> = emptyList()
    ): Bitmap {
        val scaledPrimary = scaleForAiPayload(primary, maxDim = 1280)
        val scaledRefs = referenceFrames.take(2).map { scaleForAiPayload(it, maxDim = 960) }

        val promptContent = content {
            image(scaledPrimary)
            scaledRefs.forEach { image(it) }
            text(
                "Restore sharpness, optical clarity, fine surface textures, facial structure, and readable edge contrast in the primary image. " +
                    "Remove motion blur, low-light noise, and DVR compression artifacts while strictly preserving the exact scene geometry, objects, people, and text layout without adding fictional elements."
            )
        }

        val response = withTimeout(IMAGE_GEN_TIMEOUT_MS) {
            deepRestoreModel.generateContent(promptContent)
        }

        if (scaledPrimary !== primary) scaledPrimary.recycle()
        scaledRefs.forEachIndexed { idx, bmp ->
            if (bmp !== referenceFrames[idx]) bmp.recycle()
        }

        val restoredBitmap = response.candidates.firstOrNull()
            ?.content?.parts?.filterIsInstance<ImagePart>()
            ?.firstOrNull()
            ?.image

        return restoredBitmap
            ?: throw IllegalStateException("مدل بازسازی تصویر خروجی تصویری برنگرداند.")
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
