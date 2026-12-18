package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ForensicAiRepository
import com.example.data.ForensicArchiveStore
import com.example.data.MediaExporter
import com.example.engine.ForensicImageProcessor
import com.example.engine.ForensicVideoProcessor
import com.example.engine.TargetDetector
import com.example.engine.VideoMetadataInfo
import com.example.model.AiEnhancementMode
import com.example.model.DvrPreset
import com.example.model.ForensicCaseRecord
import com.example.model.ForensicResultBundle
import com.example.model.MediaInputMode
import com.example.model.OutputResolution
import com.example.model.ProcessingParameters
import com.example.model.ProcessingProgress
import com.example.model.ReferenceImageItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private const val TAG = "ForensicViewModel"

sealed interface ForensicPipelineState {
    data object Idle : ForensicPipelineState
    data class Processing(val progress: ProcessingProgress) : ForensicPipelineState
    data class Completed(val result: ForensicResultBundle) : ForensicPipelineState
    data class Error(val message: String) : ForensicPipelineState
}

data class ForensicUiState(
    val inputMode: MediaInputMode = MediaInputMode.IMAGE_SINGLE,
    val primaryImageUri: Uri? = null,
    val primaryPreviewBitmap: Bitmap? = null,
    val referenceImages: List<ReferenceImageItem> = emptyList(),
    val selectedVideoUri: Uri? = null,
    val videoMetadata: VideoMetadataInfo? = null,
    val videoPreviewFrame: Bitmap? = null,
    val selectedResolution: OutputResolution = OutputResolution.R1080P,
    val selectedPreset: DvrPreset = DvrPreset.BALANCED,
    val parameters: ProcessingParameters = DvrPreset.BALANCED.defaultParams,
    val aiMode: AiEnhancementMode = AiEnhancementMode.GEMINI_DEEP_RESTORE,
    val showTargetBoxes: Boolean = false,
    val preEstimatedMs: Long = 0L,
    val pipelineState: ForensicPipelineState = ForensicPipelineState.Idle,
    val archiveRecords: List<ForensicCaseRecord> = emptyList(),
    val statusBannerMessage: String? = null,
    val isRunningExtraAi: Boolean = false
)

class ForensicViewModel(application: Application) : AndroidViewModel(application) {

    private val aiRepository = ForensicAiRepository()
    private val archiveStore = ForensicArchiveStore(application)
    private var activeJob: Job? = null

    private val _uiState = MutableStateFlow(ForensicUiState())
    val uiState: StateFlow<ForensicUiState> = _uiState.asStateFlow()

    init {
        refreshArchive()
    }

    fun refreshArchive() {
        viewModelScope.launch {
            val records = archiveStore.loadRecords()
            _uiState.update { it.copy(archiveRecords = records) }
        }
    }

    fun setInputMode(mode: MediaInputMode) {
        _uiState.update {
            it.copy(
                inputMode = mode,
                pipelineState = ForensicPipelineState.Idle,
                statusBannerMessage = null
            )
        }
        recomputePreEstimate()
    }

    fun selectResolution(resolution: OutputResolution) {
        _uiState.update { it.copy(selectedResolution = resolution) }
        recomputePreEstimate()
    }

    fun selectPreset(preset: DvrPreset) {
        _uiState.update {
            it.copy(
                selectedPreset = preset,
                parameters = preset.defaultParams
            )
        }
        recomputePreEstimate()
    }

    fun updateParameters(transform: (ProcessingParameters) -> ProcessingParameters) {
        _uiState.update { it.copy(parameters = transform(it.parameters)) }
        recomputePreEstimate()
    }

    fun selectAiMode(mode: AiEnhancementMode) {
        _uiState.update { it.copy(aiMode = mode) }
    }

    fun toggleTargetBoxes() {
        _uiState.update { it.copy(showTargetBoxes = !it.showTargetBoxes) }
    }

    fun clearStatusBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    fun onPrimaryImagePicked(uri: Uri) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val bmp = withContext(Dispatchers.IO) {
                ForensicImageProcessor.loadNormalizedBitmap(context, uri, maxInitialDim = 1600)
            }
            if (bmp == null) {
                _uiState.update { it.copy(statusBannerMessage = "خطا در بارگذاری تصویر انتخاب‌شده.") }
                return@launch
            }
            _uiState.update { state ->
                val newMode = if (state.inputMode == MediaInputMode.VIDEO_FRAME_BY_FRAME) {
                    MediaInputMode.IMAGE_SINGLE
                } else state.inputMode
                state.copy(
                    inputMode = newMode,
                    primaryImageUri = uri,
                    primaryPreviewBitmap = bmp,
                    pipelineState = ForensicPipelineState.Idle,
                    statusBannerMessage = null
                )
            }
            recomputePreEstimate()
        }
    }

    fun onReferenceImagesPicked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val context = getApplication<Application>()
            val items = withContext(Dispatchers.IO) {
                uris.take(6).mapIndexed { index, uri ->
                    val thumb = ForensicImageProcessor.loadNormalizedBitmap(context, uri, maxInitialDim = 640)
                    ReferenceImageItem(uri = uri, thumbnail = thumb, label = "مرجع ${index + 1}")
                }
            }
            _uiState.update { state ->
                val combined = (state.referenceImages + items).take(6)
                state.copy(
                    inputMode = MediaInputMode.IMAGE_MULTI_FUSION,
                    referenceImages = combined,
                    pipelineState = ForensicPipelineState.Idle
                )
            }
            recomputePreEstimate()
        }
    }

    fun removeReferenceImage(uri: Uri) {
        _uiState.update { state ->
            state.copy(referenceImages = state.referenceImages.filterNot { it.uri == uri })
        }
        recomputePreEstimate()
    }

    fun onVideoPicked(uri: Uri) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val (meta, preview) = withContext(Dispatchers.IO) {
                val info = ForensicVideoProcessor.inspectVideo(context, uri)
                val thumb = runCatching {
                    val ret = MediaMetadataRetriever()
                    ret.setDataSource(context, uri)
                    val frame = ret.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ret.release()
                    frame
                }.getOrNull()
                info to thumb
            }
            _uiState.update {
                it.copy(
                    inputMode = MediaInputMode.VIDEO_FRAME_BY_FRAME,
                    selectedVideoUri = uri,
                    videoMetadata = meta,
                    videoPreviewFrame = preview,
                    pipelineState = ForensicPipelineState.Idle,
                    statusBannerMessage = null
                )
            }
            recomputePreEstimate()
        }
    }

    private fun recomputePreEstimate() {
        val state = _uiState.value
        val estMs = when (state.inputMode) {
            MediaInputMode.VIDEO_FRAME_BY_FRAME -> {
                val meta = state.videoMetadata ?: return
                ForensicVideoProcessor.estimateInitialTotalTimeMs(meta, state.selectedResolution)
            }
            MediaInputMode.IMAGE_SINGLE, MediaInputMode.IMAGE_MULTI_FUSION -> {
                val bmp = state.primaryPreviewBitmap ?: return
                val (tw, th) = ForensicImageProcessor.computeTargetDimensions(
                    bmp.width,
                    bmp.height,
                    state.selectedResolution
                )
                val refCount = if (state.inputMode == MediaInputMode.IMAGE_MULTI_FUSION) {
                    1 + state.referenceImages.size
                } else 1
                ForensicImageProcessor.estimateImageDurationMs(tw, th, refCount, state.parameters)
            }
        }
        _uiState.update { it.copy(preEstimatedMs = estMs) }
    }

    fun startEnhancement() {
        val state = _uiState.value
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            when (state.inputMode) {
                MediaInputMode.VIDEO_FRAME_BY_FRAME -> runVideoEnhancement(state)
                MediaInputMode.IMAGE_SINGLE, MediaInputMode.IMAGE_MULTI_FUSION -> runImageEnhancement(state)
            }
        }
    }

    fun cancelProcessing() {
        activeJob?.cancel()
        activeJob = null
        _uiState.update {
            it.copy(
                pipelineState = ForensicPipelineState.Idle,
                statusBannerMessage = "عملیات توسط کاربر متوقف شد."
            )
        }
    }

    private suspend fun runImageEnhancement(state: ForensicUiState) {
        val context = getApplication<Application>()
        val primaryUri = state.primaryImageUri
        if (primaryUri == null) {
            _uiState.update { it.copy(pipelineState = ForensicPipelineState.Error("ابتدا یک تصویر اصلی انتخاب کنید.")) }
            return
        }

        val startMs = System.currentTimeMillis()
        val caseId = UUID.randomUUID().toString().take(8).uppercase()

        try {
            val origBmp = withContext(Dispatchers.IO) {
                ForensicImageProcessor.loadNormalizedBitmap(context, primaryUri, maxInitialDim = 2048)
            } ?: throw IllegalStateException("خطا در خواندن فایل تصویر.")

            val (tw, th) = ForensicImageProcessor.computeTargetDimensions(
                origBmp.width,
                origBmp.height,
                state.selectedResolution
            )
            val totalEstMs = ForensicImageProcessor.estimateImageDurationMs(
                tw, th,
                if (state.inputMode == MediaInputMode.IMAGE_MULTI_FUSION) 1 + state.referenceImages.size else 1,
                state.parameters
            )

            _uiState.update {
                it.copy(
                    pipelineState = ForensicPipelineState.Processing(
                        ProcessingProgress(
                            stageTitleFa = "بارگذاری ماتریس پیکسل و تنظیم اپتیک...",
                            stageCode = "آماده‌سازی",
                            currentFrame = 1,
                            totalFrames = 1 + state.referenceImages.size,
                            progressFraction = 0.08f,
                            estimatedRemainingMs = totalEstMs
                        )
                    )
                )
            }

            // Load reference bitmaps for Multi-Image Fusion
            val refBitmaps = if (state.inputMode == MediaInputMode.IMAGE_MULTI_FUSION && state.referenceImages.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    state.referenceImages.mapNotNull { item ->
                        ForensicImageProcessor.loadNormalizedBitmap(context, item.uri, maxInitialDim = 1600)
                    }
                }
            } else {
                emptyList()
            }

            val fusedSource = if (refBitmaps.isNotEmpty()) {
                withContext(Dispatchers.Default) {
                    ForensicImageProcessor.fuseReferenceImages(origBmp, refBitmaps) { step ->
                        val elapsed = System.currentTimeMillis() - startMs
                        _uiState.update { s ->
                            s.copy(
                                pipelineState = ForensicPipelineState.Processing(
                                    ProcessingProgress(
                                        stageTitleFa = "تلفیق و هم‌ترازی ${refBitmaps.size + 1} تصویر مرجع...",
                                        stageCode = "تلفیق تصاویر",
                                        currentFrame = (step * refBitmaps.size).toInt().coerceAtLeast(1),
                                        totalFrames = refBitmaps.size + 1,
                                        progressFraction = 0.1f + step * 0.25f,
                                        estimatedRemainingMs = (totalEstMs - elapsed).coerceAtLeast(300L),
                                        elapsedMs = elapsed
                                    )
                                )
                            )
                        }
                    }
                }
            } else {
                origBmp
            }

            var deepRestored: Bitmap? = null
            var aiNotice: String? = null
            var finalBitmap: Bitmap

            if (state.aiMode == AiEnhancementMode.GEMINI_DEEP_RESTORE) {
                val elapsed = System.currentTimeMillis() - startMs
                _uiState.update { s ->
                    s.copy(
                        pipelineState = ForensicPipelineState.Processing(
                            ProcessingProgress(
                                stageTitleFa = "بازسازی واقعی و بازیابی جزئیات تصویر (ممکن است ۳۰ تا ۶۰ ثانیه زمان ببرد)...",
                                stageCode = "بازسازی عمیق",
                                progressFraction = 0.50f,
                                estimatedRemainingMs = 30_000L,
                                elapsedMs = elapsed,
                                livePreviewBitmap = fusedSource
                            )
                        )
                    )
                }
                val restoredAttempt = try {
                    val restoredRaw = aiRepository.deepRestoreImageWithGemini(
                        cleanPrimary = fusedSource,
                        referenceFrames = refBitmaps,
                        resolution = state.selectedResolution,
                        preset = state.selectedPreset
                    )
                    val (twFinal, thFinal) = ForensicImageProcessor.computeTargetDimensions(
                        restoredRaw.width,
                        restoredRaw.height,
                        state.selectedResolution
                    )
                    val scaledRestored = ForensicImageProcessor.progressiveScale(restoredRaw, twFinal, thFinal)
                    if (scaledRestored !== restoredRaw) restoredRaw.recycle()
                    deepRestored = scaledRestored
                    scaledRestored
                } catch (e: CancellationException) {
                    if (fusedSource !== origBmp) fusedSource.recycle()
                    throw e
                } catch (e: TimeoutCancellationException) {
                    Log.w(TAG, "Deep restore timed out; falling back to clean local DSP", e)
                    aiNotice = "زمان بازسازی عمیق به پایان رسید؛ خروجی با پردازش محلیِ طبیعی تولید شد. برای نتیجه عمیق‌تر دوباره تلاش کنید."
                    null
                } catch (e: Exception) {
                    Log.w(TAG, "Deep restore failed; falling back to clean local DSP", e)
                    val detail = e.localizedMessage?.take(120) ?: "خطای ارتباط با سرور"
                    aiNotice = "بازسازی عمیق انجام نشد ($detail)؛ خروجی با پردازش محلیِ طبیعی تولید شد."
                    null
                }

                if (restoredAttempt != null) {
                    finalBitmap = restoredAttempt
                } else {
                    val (localEnhanced, _) = withContext(Dispatchers.Default) {
                        ForensicImageProcessor.enhanceBitmap(
                            source = fusedSource,
                            resolution = state.selectedResolution,
                            params = state.parameters
                        ) { stageFrac ->
                            val innerElapsed = System.currentTimeMillis() - startMs
                            _uiState.update { s ->
                                s.copy(
                                    pipelineState = ForensicPipelineState.Processing(
                                        ProcessingProgress(
                                            stageTitleFa = "شفاف‌سازی طبیعی تصویر (${state.selectedResolution.code})...",
                                            stageCode = "شفاف‌سازی",
                                            currentFrame = 1,
                                            totalFrames = 1,
                                            progressFraction = 0.65f + stageFrac * 0.18f,
                                            estimatedRemainingMs = (totalEstMs - innerElapsed).coerceAtLeast(250L),
                                            elapsedMs = innerElapsed
                                        )
                                    )
                                )
                            }
                        }
                    }
                    finalBitmap = localEnhanced
                }
            } else {
                val (localEnhanced, _) = withContext(Dispatchers.Default) {
                    ForensicImageProcessor.enhanceBitmap(
                        source = fusedSource,
                        resolution = state.selectedResolution,
                        params = state.parameters
                    ) { stageFrac ->
                        val elapsed = System.currentTimeMillis() - startMs
                        _uiState.update { s ->
                            s.copy(
                                pipelineState = ForensicPipelineState.Processing(
                                    ProcessingProgress(
                                        stageTitleFa = "شفاف‌سازی و رفع تاری طبیعی (${state.selectedResolution.code})...",
                                        stageCode = "شفاف‌سازی",
                                        currentFrame = 1,
                                        totalFrames = 1,
                                        progressFraction = 0.35f + stageFrac * 0.45f,
                                        estimatedRemainingMs = (totalEstMs - elapsed).coerceAtLeast(250L),
                                        elapsedMs = elapsed
                                    )
                                )
                            )
                        }
                    }
                }
                finalBitmap = localEnhanced
            }
            if (fusedSource !== origBmp) fusedSource.recycle()

            // Face & License Plate Extraction
            _uiState.update { s ->
                s.copy(
                    pipelineState = ForensicPipelineState.Processing(
                        ProcessingProgress(
                            stageTitleFa = "استخراج و تفکیک خودکار چهره‌ها و پلاک خودروها...",
                            stageCode = "تفکیک سوژه",
                            progressFraction = 0.88f,
                            estimatedRemainingMs = 1_500L,
                            elapsedMs = System.currentTimeMillis() - startMs,
                            livePreviewBitmap = finalBitmap
                        )
                    )
                )
            }
            val (faces, plates) = TargetDetector.detectTargets(finalBitmap, frameIndex = 0)

            var aiReport = null as com.example.model.ForensicAiReport?
            if (state.aiMode != AiEnhancementMode.OFFLINE_DSP_ONLY) {
                _uiState.update { s ->
                    s.copy(
                        pipelineState = ForensicPipelineState.Processing(
                            ProcessingProgress(
                                stageTitleFa = "تحلیل جزئیات پلاک، خودرو و صحنه...",
                                stageCode = "گزارش صحنه",
                                progressFraction = 0.94f,
                                estimatedRemainingMs = 3_000L,
                                elapsedMs = System.currentTimeMillis() - startMs,
                                livePreviewBitmap = finalBitmap
                            )
                        )
                    )
                }
                try {
                    aiReport = aiRepository.analyzeForensicFrames(
                        enhancedPrimary = finalBitmap,
                        referenceFrames = refBitmaps,
                        presetCode = state.selectedPreset.code
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: TimeoutCancellationException) {
                    aiNotice = aiNotice ?: "تحلیل صحنه به پایان زمان رسید؛ خروجی شفاف‌شده و چهره/پلاک‌ها آماده است."
                } catch (e: Exception) {
                    Log.w(TAG, "Scene intel report failed", e)
                    aiNotice = aiNotice ?: "گزارش تحلیل صحنه دریافت نشد: ${e.localizedMessage ?: "خطای ارتباط"}"
                }
            }

            refBitmaps.forEach { it.recycle() }

            // Save to local forensic archive
            val savedFile = withContext(Dispatchers.IO) { archiveStore.saveEnhancedPng(caseId, finalBitmap) }
            val thumbFile = withContext(Dispatchers.IO) { archiveStore.saveThumbnail(caseId, finalBitmap) }
            val record = ForensicCaseRecord(
                id = caseId,
                timestampEpochMs = System.currentTimeMillis(),
                title = "پرونده تصویر #$caseId",
                isVideo = false,
                resolutionCode = state.selectedResolution.code,
                presetCode = state.selectedPreset.code,
                outputWidth = finalBitmap.width,
                outputHeight = finalBitmap.height,
                outputPath = savedFile.absolutePath,
                thumbnailPath = thumbFile.absolutePath,
                faceCount = faces.size,
                plateCount = plates.size,
                detectedPlates = plates.map { it.formattedText }.ifEmpty { aiReport?.plateCandidates.orEmpty() },
                aiSummary = aiReport?.sceneAssessment.orEmpty()
            )
            archiveStore.appendRecord(record)
            refreshArchive()

            val bundle = ForensicResultBundle(
                id = caseId,
                isVideo = false,
                originalBitmap = origBmp,
                enhancedBitmap = finalBitmap,
                originalVideoUri = null,
                enhancedVideoPath = null,
                enhancedImagePath = savedFile.absolutePath,
                outputResolution = state.selectedResolution,
                outputWidth = finalBitmap.width,
                outputHeight = finalBitmap.height,
                preset = state.selectedPreset,
                faces = faces,
                plates = plates,
                aiReport = aiReport,
                aiDeepRestoredBitmap = deepRestored,
                aiNoticeMessage = aiNotice,
                durationProcessedMs = System.currentTimeMillis() - startMs,
                totalFramesProcessed = 1 + state.referenceImages.size
            )
            _uiState.update { it.copy(pipelineState = ForensicPipelineState.Completed(bundle)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Image enhancement failed", e)
            _uiState.update {
                it.copy(
                    pipelineState = ForensicPipelineState.Error(
                        e.localizedMessage ?: "خطای غیرمنتظره در پردازش تصویر."
                    )
                )
            }
        }
    }

    private suspend fun runVideoEnhancement(state: ForensicUiState) {
        val context = getApplication<Application>()
        val videoUri = state.selectedVideoUri
        if (videoUri == null) {
            _uiState.update { it.copy(pipelineState = ForensicPipelineState.Error("ابتدا یک فایل ویدیو یا DVR انتخاب کنید.")) }
            return
        }

        val caseId = UUID.randomUUID().toString().take(8).uppercase()
        val outFile = archiveStore.createOutputFile(caseId, isVideo = true)

        try {
            val result = withContext(Dispatchers.Default) {
                ForensicVideoProcessor.enhanceVideoFrameByFrame(
                    context = context,
                    sourceUri = videoUri,
                    outputFile = outFile,
                    resolution = state.selectedResolution,
                    params = state.parameters,
                    onProgress = { prog ->
                        _uiState.update { s ->
                            s.copy(pipelineState = ForensicPipelineState.Processing(prog))
                        }
                    }
                )
            }

            var aiReport = null as com.example.model.ForensicAiReport?
            var aiNotice: String? = null
            if (state.aiMode != AiEnhancementMode.OFFLINE_DSP_ONLY && result.firstEnhancedFrame != null) {
                _uiState.update { s ->
                    s.copy(
                        pipelineState = ForensicPipelineState.Processing(
                            ProcessingProgress(
                                stageTitleFa = "تحلیل جزئیات فریم کلیدی فیلم...",
                                stageCode = "گزارش صحنه",
                                currentFrame = result.framesProcessed,
                                totalFrames = result.framesProcessed,
                                progressFraction = 0.99f,
                                estimatedRemainingMs = 2_000L,
                                elapsedMs = result.elapsedMs,
                                livePreviewBitmap = result.firstEnhancedFrame
                            )
                        )
                    )
                }
                try {
                    aiReport = aiRepository.analyzeForensicFrames(
                        enhancedPrimary = result.firstEnhancedFrame,
                        presetCode = state.selectedPreset.code
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Video AI report skipped", e)
                    aiNotice = "گزارش تحلیل صحنه دریافت نشد: ${e.localizedMessage ?: "خطای ارتباط"}"
                }
            }

            val thumbFile = result.firstEnhancedFrame?.let { bmp ->
                withContext(Dispatchers.IO) { archiveStore.saveThumbnail(caseId, bmp) }
            }
            val record = ForensicCaseRecord(
                id = caseId,
                timestampEpochMs = System.currentTimeMillis(),
                title = "پرونده ویدیو #$caseId",
                isVideo = true,
                resolutionCode = state.selectedResolution.code,
                presetCode = state.selectedPreset.code,
                outputWidth = result.outputWidth,
                outputHeight = result.outputHeight,
                outputPath = result.outputFile.absolutePath,
                thumbnailPath = thumbFile?.absolutePath.orEmpty(),
                faceCount = result.detectedFaces.size,
                plateCount = result.detectedPlates.size,
                detectedPlates = result.detectedPlates.map { it.formattedText }
                    .ifEmpty { aiReport?.plateCandidates.orEmpty() },
                aiSummary = aiReport?.sceneAssessment.orEmpty()
            )
            archiveStore.appendRecord(record)
            refreshArchive()

            val bundle = ForensicResultBundle(
                id = caseId,
                isVideo = true,
                originalBitmap = result.firstOriginalFrame,
                enhancedBitmap = result.firstEnhancedFrame,
                originalVideoUri = videoUri,
                enhancedVideoPath = result.outputFile.absolutePath,
                enhancedImagePath = null,
                outputResolution = state.selectedResolution,
                outputWidth = result.outputWidth,
                outputHeight = result.outputHeight,
                preset = state.selectedPreset,
                faces = result.detectedFaces,
                plates = result.detectedPlates,
                aiReport = aiReport,
                aiNoticeMessage = aiNotice,
                durationProcessedMs = result.elapsedMs,
                totalFramesProcessed = result.framesProcessed
            )
            _uiState.update { it.copy(pipelineState = ForensicPipelineState.Completed(bundle)) }
        } catch (e: CancellationException) {
            runCatching { outFile.delete() }
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Video enhancement failed", e)
            runCatching { outFile.delete() }
            _uiState.update {
                it.copy(
                    pipelineState = ForensicPipelineState.Error(
                        e.localizedMessage ?: "خطا در پردازش فریم‌به‌فریم ویدیو."
                    )
                )
            }
        }
    }

    fun runExtraAiAnalysis() {
        val completed = _uiState.value.pipelineState as? ForensicPipelineState.Completed ?: return
        val targetBitmap = completed.result.enhancedBitmap ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningExtraAi = true) }
            try {
                val report = aiRepository.analyzeForensicFrames(
                    enhancedPrimary = targetBitmap,
                    presetCode = completed.result.preset.code
                )
                val updatedBundle = completed.result.copy(aiReport = report, aiNoticeMessage = null)
                _uiState.update {
                    it.copy(
                        isRunningExtraAi = false,
                        pipelineState = ForensicPipelineState.Completed(updatedBundle)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isRunningExtraAi = false,
                        statusBannerMessage = "خطا در دریافت گزارش صحنه: ${e.localizedMessage ?: "خطای ناشناخته"}"
                    )
                }
            }
        }
    }

    fun saveCurrentOutputToGallery() {
        val completed = _uiState.value.pipelineState as? ForensicPipelineState.Completed ?: return
        val bundle = completed.result
        val context = getApplication<Application>()
        viewModelScope.launch {
            val res = if (bundle.isVideo && bundle.enhancedVideoPath != null) {
                MediaExporter.saveVideoToGallery(
                    context = context,
                    sourceFile = File(bundle.enhancedVideoPath),
                    displayName = "Sentinel_${bundle.id}_${bundle.outputResolution.code}"
                )
            } else if (bundle.enhancedBitmap != null) {
                MediaExporter.saveBitmapToGallery(
                    context = context,
                    bitmap = bundle.enhancedBitmap,
                    displayName = "Sentinel_${bundle.id}_${bundle.outputResolution.code}"
                )
            } else {
                Result.failure(IllegalStateException("فایل خروجی برای ذخیره یافت نشد."))
            }
            _uiState.update {
                it.copy(
                    statusBannerMessage = if (res.isSuccess) {
                        "خروجی با کیفیت ${bundle.outputWidth}×${bundle.outputHeight} در گالری ذخیره شد."
                    } else {
                        "خطا در ذخیره‌سازی: ${res.exceptionOrNull()?.localizedMessage}"
                    }
                )
            }
        }
    }

    fun shareCurrentOutput() {
        val completed = _uiState.value.pipelineState as? ForensicPipelineState.Completed ?: return
        val bundle = completed.result
        val context = getApplication<Application>()
        val file = when {
            bundle.isVideo && bundle.enhancedVideoPath != null -> File(bundle.enhancedVideoPath)
            bundle.enhancedImagePath != null -> File(bundle.enhancedImagePath)
            else -> null
        } ?: return
        val mime = if (bundle.isVideo) "video/mp4" else "image/png"
        runCatching {
            MediaExporter.shareFile(context, file, mime)
        }.onFailure { e ->
            _uiState.update { it.copy(statusBannerMessage = "امکان اشتراک‌گذاری نبود: ${e.localizedMessage}") }
        }
    }

    fun openArchivedRecord(record: ForensicCaseRecord) {
        viewModelScope.launch {
            val file = File(record.outputPath)
            if (!file.exists()) {
                _uiState.update { it.copy(statusBannerMessage = "فایل خروجی این پرونده دیگر روی دستگاه موجود نیست.") }
                return@launch
            }
            val previewBmp = withContext(Dispatchers.IO) {
                if (record.isVideo) {
                    runCatching { BitmapFactory.decodeFile(record.thumbnailPath) }.getOrNull()
                } else {
                    runCatching { BitmapFactory.decodeFile(record.outputPath) }.getOrNull()
                }
            }
            val resEnum = OutputResolution.entries.firstOrNull { it.code == record.resolutionCode } ?: OutputResolution.R1080P
            val presetEnum = DvrPreset.entries.firstOrNull { it.code == record.presetCode } ?: DvrPreset.BALANCED

            val (faces, plates) = if (previewBmp != null) {
                TargetDetector.detectTargets(previewBmp, 0)
            } else emptyList<com.example.model.DetectedFaceCrop>() to emptyList()

            val bundle = ForensicResultBundle(
                id = record.id,
                isVideo = record.isVideo,
                originalBitmap = null,
                enhancedBitmap = previewBmp,
                originalVideoUri = null,
                enhancedVideoPath = if (record.isVideo) record.outputPath else null,
                enhancedImagePath = if (!record.isVideo) record.outputPath else null,
                outputResolution = resEnum,
                outputWidth = record.outputWidth,
                outputHeight = record.outputHeight,
                preset = presetEnum,
                faces = faces,
                plates = plates
            )
            _uiState.update {
                it.copy(
                    pipelineState = ForensicPipelineState.Completed(bundle),
                    statusBannerMessage = "پرونده ${record.title} از بایگانی بازیابی شد."
                )
            }
        }
    }

    fun deleteArchivedRecord(id: String) {
        viewModelScope.launch {
            archiveStore.deleteRecord(id)
            refreshArchive()
        }
    }
}
