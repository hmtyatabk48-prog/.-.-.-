package com.example.engine

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import com.example.model.DetectedFaceCrop
import com.example.model.DetectedPlateCrop
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min

private const val TAG = "TargetDetector"

/**
 * Isolates Faces and Vehicle License Plates from enhanced frames using ML Kit Face Detection
 * and ML Kit Text Recognition + license-plate geometric/alphanumeric heuristics.
 */
object TargetDetector {

    private val faceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.04f)
            .build()
        FaceDetection.getClient(options)
    }

    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val plateCharRegex = Regex("[A-Z0-9]{2,10}")

    suspend fun detectTargets(
        bitmap: Bitmap,
        frameIndex: Int = 0
    ): Pair<List<DetectedFaceCrop>, List<DetectedPlateCrop>> {
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        val faces = detectFacesInternal(bitmap, inputImage, frameIndex)
        val plates = detectPlatesInternal(bitmap, inputImage, frameIndex)
        return faces to plates
    }

    private suspend fun detectFacesInternal(
        bitmap: Bitmap,
        inputImage: InputImage,
        frameIndex: Int
    ): List<DetectedFaceCrop> = suspendCancellableCoroutine { cont ->
        faceDetector.process(inputImage)
            .addOnSuccessListener { mlFaces ->
                val results = mlFaces.mapIndexedNotNull { idx, face ->
                    val box = face.boundingBox
                    val padded = padRect(box, bitmap.width, bitmap.height, 0.22f)
                    if (padded.width() < 12 || padded.height() < 12) return@mapIndexedNotNull null
                    val rawCrop = Bitmap.createBitmap(
                        bitmap,
                        padded.left,
                        padded.top,
                        padded.width(),
                        padded.height()
                    )
                    val sharpenedCrop = ForensicImageProcessor.sharpenTargetCrop(rawCrop)
                    if (sharpenedCrop !== rawCrop) rawCrop.recycle()

                    val normBox = RectF(
                        box.left.toFloat() / bitmap.width,
                        box.top.toFloat() / bitmap.height,
                        box.right.toFloat() / bitmap.width,
                        box.bottom.toFloat() / bitmap.height
                    )
                    DetectedFaceCrop(
                        id = "FACE-${frameIndex}-${idx}-${UUID.randomUUID().toString().take(4)}",
                        normalizedBox = normBox,
                        confidence = 0.92f,
                        cropBitmap = sharpenedCrop,
                        frameIndex = frameIndex,
                        label = "SUBJECT #${idx + 1}"
                    )
                }
                if (cont.isActive) cont.resume(results)
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "Face detection failed", e)
                if (cont.isActive) cont.resume(emptyList())
            }
    }

    private suspend fun detectPlatesInternal(
        bitmap: Bitmap,
        inputImage: InputImage,
        frameIndex: Int
    ): List<DetectedPlateCrop> = suspendCancellableCoroutine { cont ->
        textRecognizer.process(inputImage)
            .addOnSuccessListener { visionText ->
                val candidates = mutableListOf<DetectedPlateCrop>()
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val box = line.boundingBox ?: continue
                        val cleaned = line.text
                            .uppercase()
                            .replace(Regex("[^A-Z0-9\\-\\s]"), "")
                            .trim()
                        val compact = cleaned.replace(Regex("[\\s\\-]"), "")
                        if (compact.length !in 4..11) continue
                        val hasDigit = compact.any { it.isDigit() }
                        val aspect = box.width().toFloat() / max(1, box.height()).toFloat()
                        // License plates typically have digits, alphanumeric density, and horizontal aspect
                        if (!hasDigit || aspect < 1.25f || aspect > 8.5f) continue
                        if (!plateCharRegex.containsMatchIn(compact)) continue

                        val padded = padRect(box, bitmap.width, bitmap.height, 0.18f)
                        if (padded.width() < 16 || padded.height() < 8) continue

                        val rawCrop = Bitmap.createBitmap(
                            bitmap,
                            padded.left,
                            padded.top,
                            padded.width(),
                            padded.height()
                        )
                        val upscaled = if (rawCrop.width < 220) {
                            val scale = 220f / rawCrop.width
                            Bitmap.createScaledBitmap(
                                rawCrop,
                                220,
                                max(24, (rawCrop.height * scale).toInt()),
                                true
                            ).also { rawCrop.recycle() }
                        } else {
                            rawCrop
                        }
                        val sharpened = ForensicImageProcessor.sharpenTargetCrop(upscaled)
                        if (sharpened !== upscaled) upscaled.recycle()

                        val normBox = RectF(
                            box.left.toFloat() / bitmap.width,
                            box.top.toFloat() / bitmap.height,
                            box.right.toFloat() / bitmap.width,
                            box.bottom.toFloat() / bitmap.height
                        )
                        val score = computePlateLikelihood(compact, aspect)
                        candidates.add(
                            DetectedPlateCrop(
                                id = "PLT-${frameIndex}-${candidates.size}-${UUID.randomUUID().toString().take(4)}",
                                normalizedBox = normBox,
                                rawText = line.text.trim(),
                                formattedText = cleaned,
                                confidence = score,
                                cropBitmap = sharpened,
                                frameIndex = frameIndex
                            )
                        )
                    }
                }
                if (cont.isActive) cont.resume(candidates.sortedByDescending { it.confidence })
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "Text/Plate recognition failed", e)
                if (cont.isActive) cont.resume(emptyList())
            }
    }

    private fun computePlateLikelihood(compact: String, aspect: Float): Float {
        var score = 0.55f
        if (compact.length in 5..8) score += 0.2f
        if (compact.any { it.isLetter() } && compact.any { it.isDigit() }) score += 0.15f
        if (aspect in 2.0f..5.5f) score += 0.1f
        return score.coerceIn(0f, 0.99f)
    }

    private fun padRect(rect: Rect, maxW: Int, maxH: Int, padFrac: Float): Rect {
        val padX = (rect.width() * padFrac).toInt()
        val padY = (rect.height() * padFrac).toInt()
        return Rect(
            max(0, rect.left - padX),
            max(0, rect.top - padY),
            min(maxW, rect.right + padX),
            min(maxH, rect.bottom + padY)
        )
    }
}
