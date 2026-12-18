package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.util.Log
import com.example.model.DetectedFaceCrop
import com.example.model.DetectedPlateCrop
import com.example.model.OutputResolution
import com.example.model.ProcessingParameters
import com.example.model.ProcessingProgress
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val TAG = "ForensicVideoProcessor"

data class VideoMetadataInfo(
    val width: Int,
    val height: Int,
    val rotation: Int,
    val durationMs: Long,
    val frameRate: Float,
    val estimatedTotalFrames: Int,
    val hasAudio: Boolean
)

data class VideoEnhancementResult(
    val outputFile: File,
    val outputWidth: Int,
    val outputHeight: Int,
    val framesProcessed: Int,
    val elapsedMs: Long,
    val firstOriginalFrame: Bitmap?,
    val firstEnhancedFrame: Bitmap?,
    val detectedFaces: List<DetectedFaceCrop>,
    val detectedPlates: List<DetectedPlateCrop>
)

/**
 * Streaming, memory-safe, frame-by-frame DVR/Video forensic enhancement engine.
 * Processes videos of arbitrary length/file size by decoding, enhancing, scanning,
 * and re-encoding one frame at a time with real-time ETA telemetry.
 */
object ForensicVideoProcessor {

    fun inspectVideo(context: Context, uri: Uri): VideoMetadataInfo {
        val retriever = MediaMetadataRetriever()
        var width = 640
        var height = 360
        var rotation = 0
        var durationMs = 0L
        var frameRate = 25f
        var frameCountFromMeta = 0

        try {
            retriever.setDataSource(context, uri)
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 640
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 360
            rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            frameRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull() ?: 0f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                frameCountFromMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull() ?: 0
            }
        } catch (e: Exception) {
            Log.w(TAG, "Retriever metadata warning", e)
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {}
        }

        var hasAudio = false
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE) && frameRate <= 0f) {
                        frameRate = runCatching { fmt.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                            .getOrElse { runCatching { fmt.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(25f) }
                    }
                    if (durationMs <= 0L && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        durationMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1000L
                    }
                } else if (mime.startsWith("audio/")) {
                    hasAudio = true
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Extractor metadata warning", e)
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {}
        }

        if (frameRate <= 1f || frameRate > 120f) frameRate = 25f
        val orientedW = if (rotation == 90 || rotation == 270) height else width
        val orientedH = if (rotation == 90 || rotation == 270) width else height
        val estimatedFrames = if (frameCountFromMeta > 0) {
            frameCountFromMeta
        } else {
            max(1, ((durationMs / 1000f) * frameRate).roundToInt())
        }

        return VideoMetadataInfo(
            width = orientedW,
            height = orientedH,
            rotation = rotation,
            durationMs = durationMs,
            frameRate = frameRate,
            estimatedTotalFrames = estimatedFrames,
            hasAudio = hasAudio
        )
    }

    fun estimateInitialTotalTimeMs(meta: VideoMetadataInfo, resolution: OutputResolution): Long {
        val (tw, th) = ForensicImageProcessor.computeTargetDimensions(meta.width, meta.height, resolution)
        val mp = (tw * th) / 1_000_000f
        val msPerFrame = (35f + mp * 120f).coerceAtLeast(40f)
        return (meta.estimatedTotalFrames * msPerFrame).toLong()
    }

    suspend fun enhanceVideoFrameByFrame(
        context: Context,
        sourceUri: Uri,
        outputFile: File,
        resolution: OutputResolution,
        params: ProcessingParameters,
        onProgress: suspend (ProcessingProgress) -> Unit
    ): VideoEnhancementResult {
        val startWallMs = System.currentTimeMillis()
        val meta = inspectVideo(context, sourceUri)
        val (rawTargetW, rawTargetH) = ForensicImageProcessor.computeTargetDimensions(
            meta.width,
            meta.height,
            resolution
        )
        val (encW, encH, colorFormat) = resolveSafeEncoderDimensions(rawTargetW, rawTargetH)
        val fpsInt = meta.frameRate.roundToInt().coerceIn(15, 60)

        onProgress(
            ProcessingProgress(
                stageTitleFa = "آماده‌سازی پردازش فریم‌به‌فریم (${encW}×${encH})...",
                stageCode = "آماده‌سازی",
                currentFrame = 0,
                totalFrames = meta.estimatedTotalFrames,
                progressFraction = 0.02f,
                estimatedRemainingMs = estimateInitialTotalTimeMs(meta, resolution)
            )
        )

        val collectedFaces = mutableListOf<DetectedFaceCrop>()
        val collectedPlates = mutableListOf<DetectedPlateCrop>()
        var firstOrigBmp: Bitmap? = null
        var firstEnhBmp: Bitmap? = null
        var framesProcessed = 0

        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            extractor.setDataSource(context, sourceUri, null)
            var videoTrackIndex = -1
            var audioTrackIndex = -1
            var videoFormat: MediaFormat? = null
            var audioFormat: MediaFormat? = null

            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") && videoTrackIndex == -1) {
                    videoTrackIndex = i
                    videoFormat = fmt
                } else if (mime.startsWith("audio/") && audioTrackIndex == -1) {
                    audioTrackIndex = i
                    audioFormat = fmt
                }
            }
            require(videoTrackIndex != -1 && videoFormat != null) { "تراک ویدیویی معتبری در فایل یافت نشد." }

            val videoMime = videoFormat.getString(MediaFormat.KEY_MIME)!!
            extractor.selectTrack(videoTrackIndex)

            // Configure H.264 encoder
            val bitrate = when (resolution) {
                OutputResolution.R360P -> 1_400_000
                OutputResolution.R760P -> 3_800_000
                OutputResolution.R720P -> 3_500_000
                OutputResolution.R1080P -> 7_500_000
                OutputResolution.R4K -> 16_000_000
            }
            val outFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fpsInt)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(outFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            decoder = MediaCodec.createDecoderByType(videoMime)
            // Request flexible YUV420 output for clean CPU pixel access
            videoFormat.setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )
            decoder.configure(videoFormat, null, null, 0)
            decoder.start()

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerVideoTrack = -1
            var muxerAudioTrack = -1

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var prevEnhancedPixels: IntArray? = null
            var emaFrameMs = 0f

            fun drainEncoder(endOfStream: Boolean) {
                var eosSent = !endOfStream
                var tryAgainCount = 0
                while (true) {
                    if (!eosSent) {
                        val inIdx = encoder!!.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            encoder!!.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            eosSent = true
                        }
                    }
                    val outIdx = encoder!!.dequeueOutputBuffer(encInfo, if (endOfStream) 10_000 else 0)
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!endOfStream) break
                        tryAgainCount++
                        if (eosSent && tryAgainCount > 45) break
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            muxerVideoTrack = muxer!!.addTrack(encoder!!.outputFormat)
                            if (audioFormat != null) {
                                runCatching {
                                    muxerAudioTrack = muxer!!.addTrack(audioFormat)
                                }
                            }
                            muxer!!.start()
                            muxerStarted = true
                        }
                    } else if (outIdx >= 0) {
                        tryAgainCount = 0
                        val encodedData = encoder!!.getOutputBuffer(outIdx)
                        if (encodedData != null && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0 && muxerStarted) {
                            encodedData.position(encInfo.offset)
                            encodedData.limit(encInfo.offset + encInfo.size)
                            muxer!!.writeSampleData(muxerVideoTrack, encodedData, encInfo)
                        }
                        encoder!!.releaseOutputBuffer(outIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            break
                        }
                    }
                }
            }

            while (!outputDone) {
                currentCoroutineContext().ensureActive()

                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val pts = extractor.sampleTime
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = decoder.dequeueOutputBuffer(decInfo, 10_000)
                if (outIdx >= 0) {
                    val doRender = decInfo.size > 0
                    val ptsUs = decInfo.presentationTimeUs
                    var decodedBmp: Bitmap? = null

                    if (doRender) {
                        val img = runCatching { decoder.getOutputImage(outIdx) }.getOrNull()
                        if (img != null) {
                            decodedBmp = yuvImageToBitmap(img)
                            img.close()
                        }
                    }
                    decoder.releaseOutputBuffer(outIdx, false)

                    if (decodedBmp != null) {
                        val frameStartMs = System.currentTimeMillis()
                        val orientedBmp = rotateBitmapIfNeeded(decodedBmp, meta.rotation)
                        if (orientedBmp !== decodedBmp) decodedBmp.recycle()

                        if (firstOrigBmp == null) {
                            firstOrigBmp = orientedBmp.copy(Bitmap.Config.ARGB_8888, false)
                        }

                        // Enhance frame
                        val (enhancedFrame, nextPrevPixels) = ForensicImageProcessor.enhanceBitmap(
                            source = orientedBmp,
                            resolution = resolution,
                            params = params,
                            previousFramePixels = prevEnhancedPixels
                        )
                        prevEnhancedPixels = nextPrevPixels
                        orientedBmp.recycle()

                        // Guarantee exact encoder dimensions
                        val encBitmap = if (enhancedFrame.width != encW || enhancedFrame.height != encH) {
                            Bitmap.createScaledBitmap(enhancedFrame, encW, encH, true).also {
                                enhancedFrame.recycle()
                            }
                        } else {
                            enhancedFrame
                        }

                        if (firstEnhBmp == null) {
                            firstEnhBmp = encBitmap.copy(Bitmap.Config.ARGB_8888, false)
                        }

                        // Scan every Nth frame for Faces & Plates without slowing every frame down
                        val scanInterval = max(1, fpsInt / 2)
                        if (framesProcessed % scanInterval == 0 && (collectedFaces.size < 12 || collectedPlates.size < 12)) {
                            val (faces, plates) = TargetDetector.detectTargets(encBitmap, framesProcessed)
                            for (f in faces) {
                                if (collectedFaces.size < 12) collectedFaces.add(f)
                                else f.cropBitmap.recycle()
                            }
                            for (p in plates) {
                                val duplicate = collectedPlates.any { it.formattedText == p.formattedText }
                                if (!duplicate && collectedPlates.size < 12) collectedPlates.add(p)
                                else p.cropBitmap.recycle()
                            }
                        }

                        // Drain any ready encoded packets before requesting input buffer
                        drainEncoder(false)
                        val encInIdx = encoder.dequeueInputBuffer(30_000)
                        if (encInIdx >= 0) {
                            val safePtsUs = max(0L, ptsUs)
                            val encImg = runCatching { encoder.getInputImage(encInIdx) }.getOrNull()
                            if (encImg != null) {
                                writeBitmapToYuvImage(encBitmap, encImg)
                                encImg.close()
                                val approxSize = encW * encH * 3 / 2
                                encoder.queueInputBuffer(encInIdx, 0, approxSize, safePtsUs, 0)
                            } else {
                                val buf = encoder.getInputBuffer(encInIdx)!!
                                val bytesWritten = writeBitmapToYuvBuffer(encBitmap, buf, colorFormat)
                                encoder.queueInputBuffer(encInIdx, 0, bytesWritten, safePtsUs, 0)
                            }
                            drainEncoder(false)
                        }

                        framesProcessed++
                        val frameCostMs = (System.currentTimeMillis() - frameStartMs).coerceAtLeast(1L).toFloat()
                        emaFrameMs = if (emaFrameMs == 0f) frameCostMs else (emaFrameMs * 0.85f + frameCostMs * 0.15f)

                        val totalEst = max(framesProcessed, meta.estimatedTotalFrames)
                        val remainingFrames = max(0, totalEst - framesProcessed)
                        val etaMs = (remainingFrames * emaFrameMs).toLong()
                        val fpsProc = 1000f / emaFrameMs
                        val frac = (framesProcessed.toFloat() / totalEst).coerceIn(0.03f, 0.96f)

                        // Lightweight preview thumbnail for live UI HUD
                        val previewThumb = Bitmap.createScaledBitmap(
                            encBitmap,
                            min(480, encBitmap.width),
                            max(1, (min(480, encBitmap.width).toFloat() * encBitmap.height / encBitmap.width).roundToInt()),
                            false
                        )
                        encBitmap.recycle()

                        onProgress(
                            ProcessingProgress(
                                stageTitleFa = "بازسازی فریم‌به‌فریم (${framesProcessed} از $totalEst)",
                                stageCode = "بازسازی فریم",
                                currentFrame = framesProcessed,
                                totalFrames = totalEst,
                                progressFraction = frac,
                                processingFps = fpsProc,
                                estimatedRemainingMs = etaMs,
                                elapsedMs = System.currentTimeMillis() - startWallMs,
                                livePreviewBitmap = previewThumb
                            )
                        )
                    }

                    if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }

            drainEncoder(endOfStream = true)

            // Copy audio track if present and muxer started
            if (muxerStarted && audioTrackIndex != -1 && muxerAudioTrack != -1) {
                onProgress(
                    ProcessingProgress(
                        stageTitleFa = "همگام‌سازی صوت و ذخیره‌سازی نهایی فیلم...",
                        stageCode = "بسته‌بندی نهایی",
                        currentFrame = framesProcessed,
                        totalFrames = framesProcessed,
                        progressFraction = 0.98f,
                        estimatedRemainingMs = 500L,
                        elapsedMs = System.currentTimeMillis() - startWallMs
                    )
                )
                extractor.unselectTrack(videoTrackIndex)
                extractor.selectTrack(audioTrackIndex)
                extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                val audioBuf = ByteBuffer.allocate(256 * 1024)
                val audioInfo = MediaCodec.BufferInfo()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val size = extractor.readSampleData(audioBuf, 0)
                    if (size < 0) break
                    audioInfo.offset = 0
                    audioInfo.size = size
                    audioInfo.presentationTimeUs = max(0L, extractor.sampleTime)
                    audioInfo.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else 0
                    muxer.writeSampleData(muxerAudioTrack, audioBuf, audioInfo)
                    extractor.advance()
                }
            }
        } finally {
            runCatching { decoder?.stop(); decoder?.release() }
            runCatching { encoder?.stop(); encoder?.release() }
            runCatching { if (muxerStarted) muxer?.stop(); muxer?.release() }
            runCatching { extractor.release() }
        }

        // Fallback if MediaCodec decoder yielded 0 frames (some exotic DVR containers)
        if (framesProcessed == 0) {
            runCatching { outputFile.delete() }
            return enhanceViaRetrieverFallback(
                context = context,
                sourceUri = sourceUri,
                outputFile = outputFile,
                meta = meta,
                encW = encW,
                encH = encH,
                colorFormat = colorFormat,
                fpsInt = fpsInt,
                resolution = resolution,
                params = params,
                startWallMs = startWallMs,
                onProgress = onProgress
            )
        }

        return VideoEnhancementResult(
            outputFile = outputFile,
            outputWidth = encW,
            outputHeight = encH,
            framesProcessed = framesProcessed,
            elapsedMs = System.currentTimeMillis() - startWallMs,
            firstOriginalFrame = firstOrigBmp,
            firstEnhancedFrame = firstEnhBmp,
            detectedFaces = collectedFaces,
            detectedPlates = collectedPlates
        )
    }

    private suspend fun enhanceViaRetrieverFallback(
        context: Context,
        sourceUri: Uri,
        outputFile: File,
        meta: VideoMetadataInfo,
        encW: Int,
        encH: Int,
        colorFormat: Int,
        fpsInt: Int,
        resolution: OutputResolution,
        params: ProcessingParameters,
        startWallMs: Long,
        onProgress: suspend (ProcessingProgress) -> Unit
    ): VideoEnhancementResult {
        val retriever = MediaMetadataRetriever()
        val collectedFaces = mutableListOf<DetectedFaceCrop>()
        val collectedPlates = mutableListOf<DetectedPlateCrop>()
        var firstOrig: Bitmap? = null
        var firstEnh: Bitmap? = null
        var frames = 0

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val outFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fpsInt)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        encoder.configure(outFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var trackIdx = -1
        val encInfo = MediaCodec.BufferInfo()

        try {
            retriever.setDataSource(context, sourceUri)
            val totalDurationUs = max(1_000_000L, meta.durationMs * 1000L)
            val stepUs = (1_000_000L / fpsInt).coerceAtLeast(16_666L)
            val totalEst = max(1, (totalDurationUs / stepUs).toInt())
            var prevPixels: IntArray? = null
            var emaMs = 0f

            var timeUs = 0L
            while (timeUs < totalDurationUs) {
                currentCoroutineContext().ensureActive()
                val frameStart = System.currentTimeMillis()
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                if (raw != null) {
                    if (firstOrig == null) firstOrig = raw.copy(Bitmap.Config.ARGB_8888, false)
                    val (enh, nextPrev) = ForensicImageProcessor.enhanceBitmap(raw, resolution, params, prevPixels)
                    prevPixels = nextPrev
                    raw.recycle()

                    val encBmp = if (enh.width != encW || enh.height != encH) {
                        Bitmap.createScaledBitmap(enh, encW, encH, true).also { enh.recycle() }
                    } else enh
                    if (firstEnh == null) firstEnh = encBmp.copy(Bitmap.Config.ARGB_8888, false)

                    if (frames % max(1, fpsInt / 2) == 0 && (collectedFaces.size < 10 || collectedPlates.size < 10)) {
                        val (faces, plates) = TargetDetector.detectTargets(encBmp, frames)
                        collectedFaces.addAll(faces.take(10 - collectedFaces.size))
                        collectedPlates.addAll(plates.take(10 - collectedPlates.size))
                    }

                    val inIdx = encoder.dequeueInputBuffer(15_000)
                    if (inIdx >= 0) {
                        val img = runCatching { encoder.getInputImage(inIdx) }.getOrNull()
                        if (img != null) {
                            writeBitmapToYuvImage(encBmp, img)
                            img.close()
                            encoder.queueInputBuffer(inIdx, 0, encW * encH * 3 / 2, timeUs, 0)
                        } else {
                            val buf = encoder.getInputBuffer(inIdx)!!
                            val sz = writeBitmapToYuvBuffer(encBmp, buf, colorFormat)
                            encoder.queueInputBuffer(inIdx, 0, sz, timeUs, 0)
                        }
                    }

                    while (true) {
                        val outIdx = encoder.dequeueOutputBuffer(encInfo, 0)
                        if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && !muxerStarted) {
                            trackIdx = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        } else if (outIdx >= 0) {
                            val data = encoder.getOutputBuffer(outIdx)
                            if (data != null && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0 && muxerStarted) {
                                data.position(encInfo.offset)
                                data.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(trackIdx, data, encInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                        } else break
                    }

                    frames++
                    val cost = (System.currentTimeMillis() - frameStart).coerceAtLeast(1L).toFloat()
                    emaMs = if (emaMs == 0f) cost else emaMs * 0.85f + cost * 0.15f
                    val preview = Bitmap.createScaledBitmap(encBmp, min(420, encW), max(1, (min(420, encW).toFloat() * encH / encW).roundToInt()), false)
                    encBmp.recycle()

                    onProgress(
                        ProcessingProgress(
                            stageTitleFa = "بازسازی فریم‌به‌فریم (${frames} از $totalEst)",
                            stageCode = "بازسازی فریم",
                            currentFrame = frames,
                            totalFrames = totalEst,
                            progressFraction = (frames.toFloat() / totalEst).coerceIn(0.05f, 0.96f),
                            processingFps = 1000f / emaMs,
                            estimatedRemainingMs = (max(0, totalEst - frames) * emaMs).toLong(),
                            elapsedMs = System.currentTimeMillis() - startWallMs,
                            livePreviewBitmap = preview
                        )
                    )
                }
                timeUs += stepUs
            }

            val endIn = encoder.dequeueInputBuffer(10_000)
            if (endIn >= 0) encoder.queueInputBuffer(endIn, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            while (true) {
                val outIdx = encoder.dequeueOutputBuffer(encInfo, 10_000)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && !muxerStarted) {
                    trackIdx = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    muxerStarted = true
                } else if (outIdx >= 0) {
                    val data = encoder.getOutputBuffer(outIdx)
                    if (data != null && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0 && muxerStarted) {
                        data.position(encInfo.offset)
                        data.limit(encInfo.offset + encInfo.size)
                        muxer.writeSampleData(trackIdx, data, encInfo)
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                    if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break
            }
        } finally {
            runCatching { retriever.release() }
            runCatching { encoder.stop(); encoder.release() }
            runCatching { if (muxerStarted) muxer.stop(); muxer.release() }
        }

        return VideoEnhancementResult(
            outputFile = outputFile,
            outputWidth = encW,
            outputHeight = encH,
            framesProcessed = frames,
            elapsedMs = System.currentTimeMillis() - startWallMs,
            firstOriginalFrame = firstOrig,
            firstEnhancedFrame = firstEnh,
            detectedFaces = collectedFaces,
            detectedPlates = collectedPlates
        )
    }

    private fun resolveSafeEncoderDimensions(reqW: Int, reqH: Int): Triple<Int, Int, Int> {
        var maxW = 3840
        var maxH = 2160
        var chosenColor = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible

        try {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val codecInfo = list.codecInfos.firstOrNull { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) }
            }
            val caps = codecInfo?.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
            val vCaps = caps?.videoCapabilities
            if (vCaps != null) {
                maxW = vCaps.supportedWidths.upper
                maxH = vCaps.supportedHeights.upper
            }
            if (caps != null) {
                chosenColor = when {
                    caps.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible) ->
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
                    caps.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) ->
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                    else -> MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Codec capabilities check warning", e)
        }

        var w = reqW
        var h = reqH
        if (w > maxW || h > maxH) {
            val scale = min(maxW.toFloat() / w, maxH.toFloat() / h)
            w = (w * scale).roundToInt()
            h = (h * scale).roundToInt()
        }
        val alignedW = max(16, (w / 16) * 16)
        val alignedH = max(16, (h / 16) * 16)
        return Triple(alignedW, alignedH, chosenColor)
    }

    private fun rotateBitmapIfNeeded(bmp: Bitmap, rotation: Int): Bitmap {
        if (rotation == 0) return bmp
        val m = Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    private fun yuvImageToBitmap(image: Image): Bitmap {
        val w = image.width
        val h = image.height
        val planes = image.planes
        val yBuf = planes[0].buffer
        val uBuf = planes[1].buffer
        val vBuf = planes[2].buffer

        val yRowStride = planes[0].rowStride
        val yPixStride = planes[0].pixelStride
        val uRowStride = planes[1].rowStride
        val uPixStride = planes[1].pixelStride
        val vRowStride = planes[2].rowStride
        val vPixStride = planes[2].pixelStride

        val argb = IntArray(w * h)
        for (y in 0 until h) {
            val yRow = y * yRowStride
            val uvRowU = (y ushr 1) * uRowStride
            val uvRowV = (y ushr 1) * vRowStride
            val outRow = y * w
            for (x in 0 until w) {
                val yVal = (yBuf.get(yRow + x * yPixStride).toInt() and 0xFF) - 16
                val uVal = (uBuf.get(uvRowU + (x ushr 1) * uPixStride).toInt() and 0xFF) - 128
                val vVal = (vBuf.get(uvRowV + (x ushr 1) * vPixStride).toInt() and 0xFF) - 128

                val y1192 = 1192 * max(0, yVal)
                var r = y1192 + 1634 * vVal
                var g = y1192 - 833 * vVal - 400 * uVal
                var b = y1192 + 2066 * uVal

                r = (r shr 10).coerceIn(0, 255)
                g = (g shr 10).coerceIn(0, 255)
                b = (b shr 10).coerceIn(0, 255)
                argb[outRow + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun writeBitmapToYuvImage(bmp: Bitmap, image: Image) {
        val w = min(bmp.width, image.width)
        val h = min(bmp.height, image.height)
        val argb = IntArray(w * h)
        bmp.getPixels(argb, 0, w, 0, 0, w, h)

        val planes = image.planes
        val yBuf = planes[0].buffer
        val uBuf = planes[1].buffer
        val vBuf = planes[2].buffer

        val yRowStride = planes[0].rowStride
        val yPixStride = planes[0].pixelStride
        val uRowStride = planes[1].rowStride
        val uPixStride = planes[1].pixelStride
        val vRowStride = planes[2].rowStride
        val vPixStride = planes[2].pixelStride

        for (y in 0 until h) {
            val rowOff = y * w
            val yOff = y * yRowStride
            val uOff = (y ushr 1) * uRowStride
            val vOff = (y ushr 1) * vRowStride
            for (x in 0 until w) {
                val c = argb[rowOff + x]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF

                val yVal = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
                yBuf.put(yOff + x * yPixStride, yVal.toByte())

                if ((y and 1) == 0 && (x and 1) == 0) {
                    val uVal = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val vVal = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val uvX = x ushr 1
                    uBuf.put(uOff + uvX * uPixStride, uVal.toByte())
                    vBuf.put(vOff + uvX * vPixStride, vVal.toByte())
                }
            }
        }
    }

    private fun writeBitmapToYuvBuffer(bmp: Bitmap, buffer: ByteBuffer, colorFormat: Int): Int {
        val w = bmp.width
        val h = bmp.height
        val argb = IntArray(w * h)
        bmp.getPixels(argb, 0, w, 0, 0, w, h)
        val frameSize = w * h
        val totalSize = frameSize * 3 / 2
        buffer.clear()
        val semiPlanar = colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
        var uvIdx = frameSize
        var uIdx = frameSize
        var vIdx = frameSize + frameSize / 4

        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = argb[y * w + x]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                val yVal = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
                buffer.put(y * w + x, yVal.toByte())
                if ((y and 1) == 0 && (x and 1) == 0) {
                    val uVal = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val vVal = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    if (semiPlanar) {
                        buffer.put(uvIdx++, uVal.toByte())
                        buffer.put(uvIdx++, vVal.toByte())
                    } else {
                        buffer.put(uIdx++, uVal.toByte())
                        buffer.put(vIdx++, vVal.toByte())
                    }
                }
            }
        }
        return totalSize
    }
}
