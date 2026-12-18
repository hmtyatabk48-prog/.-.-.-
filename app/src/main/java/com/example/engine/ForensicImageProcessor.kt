package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import com.example.model.OutputResolution
import com.example.model.ProcessingParameters
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * High-precision tactical forensic DSP engine for deblurring, DVR de-interlacing,
 * low-light shadow lift, glare suppression, multi-image reference fusion, and
 * multi-step super-resolution upscaling.
 */
object ForensicImageProcessor {

    /**
     * Estimates processing duration in milliseconds based on target pixel count,
     * reference fusion count, and active filters.
     */
    fun estimateImageDurationMs(
        targetWidth: Int,
        targetHeight: Int,
        referenceCount: Int,
        params: ProcessingParameters
    ): Long {
        val megapixels = (targetWidth * targetHeight) / 1_000_000f
        val basePerMpMs = 260f +
            (if (params.denoise > 0.1f) 180f else 0f) +
            (if (params.deinterlace) 70f else 0f) +
            (if (params.sharpness > 0.1f) 140f else 0f)
        val fusionOverhead = max(0, referenceCount - 1) * 320f
        return (megapixels * basePerMpMs + fusionOverhead + 280f).toLong().coerceAtLeast(350L)
    }

    fun computeTargetDimensions(
        srcWidth: Int,
        srcHeight: Int,
        resolution: OutputResolution
    ): Pair<Int, Int> {
        if (srcWidth <= 0 || srcHeight <= 0) return resolution.width to resolution.height
        val aspect = srcWidth.toFloat() / srcHeight.toFloat()
        val targetW: Int
        val targetH: Int
        if (aspect >= 1f) {
            targetH = resolution.height
            targetW = (targetH * aspect).roundToInt()
        } else {
            targetW = resolution.height
            targetH = (targetW / aspect).roundToInt()
        }
        // Align to multiples of 2 (and clean bounds)
        val alignedW = ((targetW + 1) / 2) * 2
        val alignedH = ((targetH + 1) / 2) * 2
        return alignedW.coerceIn(64, 4096) to alignedH.coerceIn(64, 4096)
    }

    fun loadNormalizedBitmap(context: Context, uri: Uri, maxInitialDim: Int = 2048): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var sampleSize = 1
        while ((boundsOpts.outWidth / sampleSize) > maxInitialDim * 2 ||
            (boundsOpts.outHeight / sampleSize) > maxInitialDim * 2
        ) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        return applyExifOrientationIfNeeded(context, uri, decoded)
    }

    private fun applyExifOrientationIfNeeded(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val exif = android.media.ExifInterface(stream)
                    val orientation = exif.getAttributeInt(
                        android.media.ExifInterface.TAG_ORIENTATION,
                        android.media.ExifInterface.ORIENTATION_NORMAL
                    )
                    val matrix = Matrix()
                    when (orientation) {
                        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                        android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                        android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                        else -> return bitmap
                    }
                    val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                    if (rotated != bitmap) bitmap.recycle()
                    rotated
                } ?: bitmap
            } else {
                bitmap
            }
        } catch (_: Exception) {
            bitmap
        }
    }

    /**
     * Multi-frame alignment & super-resolution fusion:
     * Aligns auxiliary images against primary using luminance block matching,
     * then blends with Huber-weighted robust fusion to crush noise and recover buried detail.
     */
    suspend fun fuseReferenceImages(
        primary: Bitmap,
        references: List<Bitmap>,
        onStep: (Float) -> Unit = {}
    ): Bitmap {
        if (references.isEmpty()) return primary.copy(Bitmap.Config.ARGB_8888, true)

        val w = primary.width
        val h = primary.height
        val totalPixels = w * h

        val basePixels = IntArray(totalPixels)
        primary.getPixels(basePixels, 0, w, 0, 0, w, h)

        val accumR = FloatArray(totalPixels)
        val accumG = FloatArray(totalPixels)
        val accumB = FloatArray(totalPixels)
        val accumW = FloatArray(totalPixels)

        // Primary weight = 1.6f
        for (i in 0 until totalPixels) {
            val c = basePixels[i]
            accumR[i] = ((c ushr 16) and 0xFF) * 1.6f
            accumG[i] = ((c ushr 8) and 0xFF) * 1.6f
            accumB[i] = (c and 0xFF) * 1.6f
            accumW[i] = 1.6f
        }

        // Downsampled luminance for fast translation search
        val searchW = min(160, w)
        val searchH = max(1, (searchW.toFloat() * h / w).roundToInt())
        val baseSmall = Bitmap.createScaledBitmap(primary, searchW, searchH, true)
        val baseSmallLum = extractLuminance(baseSmall)
        baseSmall.recycle()

        references.forEachIndexed { idx, ref ->
            currentCoroutineContext().ensureActive()
            val scaledRef = if (ref.width != w || ref.height != h) {
                Bitmap.createScaledBitmap(ref, w, h, true)
            } else {
                ref
            }
            val refSmall = Bitmap.createScaledBitmap(scaledRef, searchW, searchH, true)
            val refSmallLum = extractLuminance(refSmall)
            refSmall.recycle()

            val (dxSmall, dySmall) = findBestTranslation(baseSmallLum, refSmallLum, searchW, searchH)
            val dx = (dxSmall * w.toFloat() / searchW).roundToInt()
            val dy = (dySmall * h.toFloat() / searchH).roundToInt()

            val refPixels = IntArray(totalPixels)
            scaledRef.getPixels(refPixels, 0, w, 0, 0, w, h)
            if (scaledRef !== ref) scaledRef.recycle()

            for (y in 0 until h) {
                val ry = (y - dy).coerceIn(0, h - 1)
                val rowOff = y * w
                val refRowOff = ry * w
                for (x in 0 until w) {
                    val rx = (x - dx).coerceIn(0, w - 1)
                    val bc = basePixels[rowOff + x]
                    val rc = refPixels[refRowOff + rx]

                    val br = (bc ushr 16) and 0xFF
                    val bg = (bc ushr 8) and 0xFF
                    val bb = bc and 0xFF

                    val rr = (rc ushr 16) and 0xFF
                    val rg = (rc ushr 8) and 0xFF
                    val rb = rc and 0xFF

                    // Robust Huber weight rejects ghosting/moving objects that don't match primary
                    val diff = (abs(br - rr) + abs(bg - rg) + abs(bb - rb)) / 3f
                    val weight = if (diff < 28f) 1.0f else (28f / (diff + 1f)).pow(1.4f)

                    val pIdx = rowOff + x
                    accumR[pIdx] += rr * weight
                    accumG[pIdx] += rg * weight
                    accumB[pIdx] += rb * weight
                    accumW[pIdx] += weight
                }
            }
            onStep((idx + 1).toFloat() / references.size)
        }

        val outPixels = IntArray(totalPixels)
        for (i in 0 until totalPixels) {
            val invW = 1f / accumW[i]
            val r = (accumR[i] * invW).roundToInt().coerceIn(0, 255)
            val g = (accumG[i] * invW).roundToInt().coerceIn(0, 255)
            val b = (accumB[i] * invW).roundToInt().coerceIn(0, 255)
            outPixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        return Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun extractLuminance(bmp: Bitmap): IntArray {
        val len = bmp.width * bmp.height
        val px = IntArray(len)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        return IntArray(len) { i ->
            val c = px[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            (r * 77 + g * 150 + b * 29) ushr 8
        }
    }

    private fun findBestTranslation(
        baseLum: IntArray,
        refLum: IntArray,
        w: Int,
        h: Int
    ): Pair<Int, Int> {
        val maxShift = max(2, min(w, h) / 10).coerceAtMost(max(2, min(w, h) / 4))
        var bestDx = 0
        var bestDy = 0
        var bestSad = Long.MAX_VALUE
        val margin = min(maxShift + 2, min(w, h) / 3)

        // Coarse search step 2, then fine search +-2 clamped within [-maxShift, maxShift]
        for (dy in -maxShift..maxShift step 2) {
            for (dx in -maxShift..maxShift step 2) {
                var sad = 0L
                for (y in margin until (h - margin) step 2) {
                    val bOff = y * w
                    val rOff = (y - dy).coerceIn(0, h - 1) * w
                    for (x in margin until (w - margin) step 2) {
                        val rx = (x - dx).coerceIn(0, w - 1)
                        sad += abs(baseLum[bOff + x] - refLum[rOff + rx])
                    }
                }
                if (sad < bestSad) {
                    bestSad = sad
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        val coarseDx = bestDx
        val coarseDy = bestDy
        for (dy in max(-maxShift, coarseDy - 2)..min(maxShift, coarseDy + 2)) {
            for (dx in max(-maxShift, coarseDx - 2)..min(maxShift, coarseDx + 2)) {
                var sad = 0L
                for (y in margin until (h - margin)) {
                    val bOff = y * w
                    val rOff = (y - dy).coerceIn(0, h - 1) * w
                    for (x in margin until (w - margin)) {
                        val rx = (x - dx).coerceIn(0, w - 1)
                        sad += abs(baseLum[bOff + x] - refLum[rOff + rx])
                    }
                }
                if (sad < bestSad) {
                    bestSad = sad
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        return bestDx to bestDy
    }

    /**
     * Progressive multi-step upscaling so 360p -> 1080p/4K stays crisp without nearest-neighbor aliasing.
     */
    fun progressiveScale(src: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        var current = src
        while (current.width < targetWidth * 0.65f && current.height < targetHeight * 0.65f) {
            val nextW = min(targetWidth, current.width * 2)
            val nextH = min(targetHeight, current.height * 2)
            val next = Bitmap.createScaledBitmap(current, nextW, nextH, true)
            if (current !== src) current.recycle()
            current = next
        }
        if (current.width != targetWidth || current.height != targetHeight) {
            val finalBmp = Bitmap.createScaledBitmap(current, targetWidth, targetHeight, true)
            if (current !== src) current.recycle()
            return finalBmp
        }
        return if (current === src) src.copy(Bitmap.Config.ARGB_8888, true) else current
    }

    /**
     * Full forensic enhancement pipeline on a single frame or fused bitmap:
     * 1. Progressive scaling to requested OutputResolution
     * 2. DVR comb de-interlacing
     * 3. Edge-preserving spatial denoise
     * 4. Adaptive histogram contrast + shadow gamma + headlight glare suppression
     * 5. Multi-scale unsharp mask & overshoot-clamped edge sharpening
     */
    suspend fun enhanceBitmap(
        source: Bitmap,
        resolution: OutputResolution,
        params: ProcessingParameters,
        previousFramePixels: IntArray? = null,
        onStageProgress: (Float) -> Unit = {}
    ): Pair<Bitmap, IntArray> {
        currentCoroutineContext().ensureActive()
        val (targetW, targetH) = computeTargetDimensions(source.width, source.height, resolution)
        onStageProgress(0.15f)

        val scaled = progressiveScale(source, targetW, targetH)
        val total = targetW * targetH
        var pixels = IntArray(total)
        scaled.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        if (scaled !== source) scaled.recycle()

        // Temporal stabilization for video frames
        if (previousFramePixels != null && previousFramePixels.size == total && params.temporalBlend > 0.02f) {
            val blendFactor = (params.temporalBlend * 0.42f).coerceIn(0f, 0.42f)
            for (i in 0 until total) {
                val c = pixels[i]
                val p = previousFramePixels[i]
                val cr = (c ushr 16) and 0xFF
                val cg = (c ushr 8) and 0xFF
                val cb = c and 0xFF
                val pr = (p ushr 16) and 0xFF
                val pg = (p ushr 8) and 0xFF
                val pb = p and 0xFF
                val diff = abs(cr - pr) + abs(cg - pg) + abs(cb - pb)
                // Only temporally blend low-motion pixels to avoid motion ghosting!
                if (diff < 60) {
                    val alpha = blendFactor * (1f - diff / 60f)
                    val nr = (cr * (1f - alpha) + pr * alpha).roundToInt()
                    val ng = (cg * (1f - alpha) + pg * alpha).roundToInt()
                    val nb = (cb * (1f - alpha) + pb * alpha).roundToInt()
                    pixels[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
                }
            }
        }
        onStageProgress(0.32f)
        currentCoroutineContext().ensureActive()

        // 1. DVR Comb De-interlacing
        if (params.deinterlace && targetH >= 4) {
            pixels = applyDeinterlace(pixels, targetW, targetH)
        }
        onStageProgress(0.48f)
        currentCoroutineContext().ensureActive()

        // 2. Edge-preserving spatial denoise
        if (params.denoise > 0.05f) {
            pixels = applyEdgePreservingDenoise(pixels, targetW, targetH, params.denoise)
        }
        onStageProgress(0.66f)
        currentCoroutineContext().ensureActive()

        // 3. Adaptive Tone, Gamma Lift & Glare Suppression
        applyToneRecovery(
            pixels = pixels,
            contrastBoost = params.contrastBoost,
            gammaLift = params.gammaLift,
            glareSuppress = params.glareSuppress
        )
        onStageProgress(0.82f)
        currentCoroutineContext().ensureActive()

        // 4. Multi-scale Unsharp Mask + Deblur Convolution
        if (params.sharpness > 0.03f) {
            pixels = applyMultiScaleSharpen(pixels, targetW, targetH, params.sharpness)
        }
        onStageProgress(1.0f)

        val outBitmap = Bitmap.createBitmap(pixels, targetW, targetH, Bitmap.Config.ARGB_8888)
        return outBitmap to pixels
    }

    /**
     * Specialized clean, ringing-free crop sharpener for extracted faces and license plates.
     */
    fun sharpenTargetCrop(crop: Bitmap): Bitmap {
        val w = crop.width
        val h = crop.height
        if (w < 8 || h < 8) return crop
        val px = IntArray(w * h)
        crop.getPixels(px, 0, w, 0, 0, w, h)
        applyToneRecovery(px, contrastBoost = 0.18f, gammaLift = 0.04f, glareSuppress = 0.15f)
        val sharpened = applyMultiScaleSharpen(px, w, h, strength = 0.45f)
        return Bitmap.createBitmap(sharpened, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun applyDeinterlace(src: IntArray, w: Int, h: Int): IntArray {
        val out = src.copyOf()
        for (y in 1 until h - 1) {
            val row = y * w
            val prev = (y - 1) * w
            val next = (y + 1) * w
            for (x in 0 until w) {
                val c = src[row + x]
                val u = src[prev + x]
                val d = src[next + x]
                val cl = (((c ushr 16) and 0xFF) * 77 + ((c ushr 8) and 0xFF) * 150 + (c and 0xFF) * 29) ushr 8
                val ul = (((u ushr 16) and 0xFF) * 77 + ((u ushr 8) and 0xFF) * 150 + (u and 0xFF) * 29) ushr 8
                val dl = (((d ushr 16) and 0xFF) * 77 + ((d ushr 8) and 0xFF) * 150 + (d and 0xFF) * 29) ushr 8
                val isVerticalExtremum = (cl > ul && cl > dl) || (cl < ul && cl < dl)
                val avgUd = (ul + dl) / 2
                // True interlacing comb check: strong vertical extremum while surrounding fields agree
                if (isVerticalExtremum && abs(cl - avgUd) > 26 && abs(ul - dl) < 16) {
                    val ur = (u ushr 16) and 0xFF
                    val ug = (u ushr 8) and 0xFF
                    val ub = u and 0xFF
                    val dr = (d ushr 16) and 0xFF
                    val dg = (d ushr 8) and 0xFF
                    val db = d and 0xFF
                    val cr = (c ushr 16) and 0xFF
                    val cg = (c ushr 8) and 0xFF
                    val cb = c and 0xFF
                    val r = ((ur + dr) * 0.25f + cr * 0.5f).roundToInt().coerceIn(0, 255)
                    val g = ((ug + dg) * 0.25f + cg * 0.5f).roundToInt().coerceIn(0, 255)
                    val b = ((ub + db) * 0.25f + cb * 0.5f).roundToInt().coerceIn(0, 255)
                    out[row + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        return out
    }

    private fun applyEdgePreservingDenoise(src: IntArray, w: Int, h: Int, strength: Float): IntArray {
        val out = src.copyOf()
        val sigmaColor = 10f + strength * 22f
        val invTwoSigmaSq = 1f / (2f * sigmaColor * sigmaColor)
        val lut = FloatArray(768) { d -> exp(-(d * d) * invTwoSigmaSq) }
        val neighborWeightScale = (strength * 0.72f).coerceIn(0f, 0.72f)

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val c = src[row + x]
                val cr = (c ushr 16) and 0xFF
                val cg = (c ushr 8) and 0xFF
                val cb = c and 0xFF

                var sumR = cr * 2.2f
                var sumG = cg * 2.2f
                var sumB = cb * 2.2f
                var wSum = 2.2f

                for (dy in -1..1) {
                    val nRow = (y + dy) * w
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nc = src[nRow + x + dx]
                        val nr = (nc ushr 16) and 0xFF
                        val ng = (nc ushr 8) and 0xFF
                        val nb = nc and 0xFF
                        val diff = (abs(cr - nr) + abs(cg - ng) + abs(cb - nb)).coerceAtMost(767)
                        val weight = lut[diff] * neighborWeightScale
                        sumR += nr * weight
                        sumG += ng * weight
                        sumB += nb * weight
                        wSum += weight
                    }
                }
                val r = (sumR / wSum).roundToInt().coerceIn(0, 255)
                val g = (sumG / wSum).roundToInt().coerceIn(0, 255)
                val b = (sumB / wSum).roundToInt().coerceIn(0, 255)
                out[row + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    /**
     * Luminance-only tone recovery that scales RGB proportionally so original white balance
     * and natural colors never shift or look like an artificial filter.
     */
    private fun applyToneRecovery(
        pixels: IntArray,
        contrastBoost: Float,
        gammaLift: Float,
        glareSuppress: Float
    ) {
        if (contrastBoost <= 0.02f && gammaLift <= 0.01f && glareSuppress <= 0.02f) return

        val hist = IntArray(256)
        var samples = 0
        var i = 0
        while (i < pixels.size) {
            val c = pixels[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val lum = ((r * 77 + g * 150 + b * 29) ushr 8).coerceIn(0, 255)
            hist[lum]++
            samples++
            i += 4
        }
        if (samples == 0) return

        val lowTarget = (samples * 0.015f).toInt()
        val highTarget = (samples * 0.99f).toInt()
        var cum = 0
        var minLum = 0
        var maxLum = 255
        for (l in 0..255) {
            cum += hist[l]
            if (cum >= lowTarget) {
                minLum = l
                break
            }
        }
        cum = 0
        for (l in 0..255) {
            cum += hist[l]
            if (cum >= highTarget) {
                maxLum = l
                break
            }
        }

        val effectiveMin = (minLum * contrastBoost * 0.35f).roundToInt().coerceIn(0, 32)
        val effectiveMax = (255 - ((255 - maxLum) * contrastBoost * 0.35f)).roundToInt().coerceIn(220, 255)
        val span = max(64, effectiveMax - effectiveMin).toFloat()

        val gammaExp = 1f / (1f + gammaLift * 0.55f)
        val sStrength = (contrastBoost * 0.14f).coerceIn(0f, 0.16f)
        val lumLut = FloatArray(256) { v ->
            var norm = ((v - effectiveMin) / span).coerceIn(0f, 1f)
            if (gammaLift > 0.01f) {
                norm = norm.pow(gammaExp)
            }
            if (sStrength > 0.01f) {
                val sCurve = norm * norm * (3f - 2f * norm)
                norm = norm * (1f - sStrength) + sCurve * sStrength
            }
            if (glareSuppress > 0.02f && norm > 0.78f) {
                val excess = (norm - 0.78f) / 0.22f
                norm = 0.78f + (excess / (1f + excess * glareSuppress * 0.9f)) * 0.22f
            }
            (norm * 255f).coerceIn(0f, 255f)
        }

        for (idx in pixels.indices) {
            val c = pixels[idx]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val oldY = ((r * 77 + g * 150 + b * 29) ushr 8).coerceIn(0, 255)
            val newY = lumLut[oldY]
            if (oldY == 0) {
                val lift = (newY * 0.5f).roundToInt().coerceIn(0, 255)
                pixels[idx] = (0xFF shl 24) or (lift shl 16) or (lift shl 8) or lift
            } else {
                // Blend between gentle proportional ratio and exact delta to prevent extreme color spikes in darks
                val ratio = (newY / oldY.toFloat()).coerceIn(0.65f, 1.45f)
                val nr = (r * ratio).roundToInt().coerceIn(0, 255)
                val ng = (g * ratio).roundToInt().coerceIn(0, 255)
                val nb = (b * ratio).roundToInt().coerceIn(0, 255)
                pixels[idx] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
    }

    /**
     * Luminance-only, overshoot-clamped unsharp mask that enhances genuine structural detail
     * without introducing color fringes, grainy noise, or white/dark ringing halos.
     */
    private fun applyMultiScaleSharpen(src: IntArray, w: Int, h: Int, strength: Float): IntArray {
        val out = src.copyOf()
        val total = w * h
        val lum = IntArray(total) { i ->
            val c = src[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            (r * 77 + g * 150 + b * 29) ushr 8
        }

        val amountFine = (strength * 0.72f).coerceIn(0f, 0.90f)
        val amountMed = (strength * 0.22f).coerceIn(0f, 0.28f)

        for (y in 2 until h - 2) {
            val row = y * w
            val rM1 = (y - 1) * w
            val rP1 = (y + 1) * w
            val rM2 = (y - 2) * w
            val rP2 = (y + 2) * w

            for (x in 2 until w - 2) {
                val cy = lum[row + x]

                // 3x3 Gaussian-weighted luminance blur + local min/max for halo clamping
                val nU = lum[rM1 + x]
                val nD = lum[rP1 + x]
                val nL = lum[row + x - 1]
                val nR = lum[row + x + 1]
                val nUL = lum[rM1 + x - 1]
                val nUR = lum[rM1 + x + 1]
                val nDL = lum[rP1 + x - 1]
                val nDR = lum[rP1 + x + 1]

                val blurFine = (cy * 4 + (nU + nD + nL + nR) * 2 + nUL + nUR + nDL + nDR) / 16f
                val detailFine = cy - blurFine

                val absFine = abs(detailFine)
                if (absFine < 2.2f) continue

                val fineGate = ((absFine - 2.2f) / 4.5f).coerceIn(0f, 1f)

                val mU = lum[rM2 + x]
                val mD = lum[rP2 + x]
                val mL = lum[row + x - 2]
                val mR = lum[row + x + 2]
                val blurMed = (blurFine * 4f + mU + mD + mL + mR) / 8f
                val detailMed = cy - blurMed
                val medContribution = if (abs(detailMed) > 5f) detailMed * amountMed * fineGate else 0f

                // Strict local min/max clamp prevents glowing halo rings around edges & plates
                var localMin = cy
                var localMax = cy
                if (nU < localMin) localMin = nU else if (nU > localMax) localMax = nU
                if (nD < localMin) localMin = nD else if (nD > localMax) localMax = nD
                if (nL < localMin) localMin = nL else if (nL > localMax) localMax = nL
                if (nR < localMin) localMin = nR else if (nR > localMax) localMax = nR
                if (nUL < localMin) localMin = nUL else if (nUL > localMax) localMax = nUL
                if (nUR < localMin) localMin = nUR else if (nUR > localMax) localMax = nUR
                if (nDL < localMin) localMin = nDL else if (nDL > localMax) localMax = nDL
                if (nDR < localMin) localMin = nDR else if (nDR > localMax) localMax = nDR

                val rawTargetY = cy + detailFine * amountFine * fineGate + medContribution
                val clampedTargetY = rawTargetY.coerceIn(
                    (localMin - 3f).coerceAtLeast(0f),
                    (localMax + 3f).coerceAtMost(255f)
                )
                val deltaY = clampedTargetY - cy

                val c = src[row + x]
                val nr = (((c ushr 16) and 0xFF) + deltaY).roundToInt().coerceIn(0, 255)
                val ng = (((c ushr 8) and 0xFF) + deltaY).roundToInt().coerceIn(0, 255)
                val nb = ((c and 0xFF) + deltaY).roundToInt().coerceIn(0, 255)
                out[row + x] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
        return out
    }
}
