package com.example.model

import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import kotlinx.serialization.Serializable

enum class OutputResolution(
    val code: String,
    val labelFa: String,
    val width: Int,
    val height: Int,
    val subtitleFa: String
) {
    R360P("360p", "۳۶۰p (سریع)", 640, 360, "پیش‌نمایش تاکتیکی سریع"),
    R760P("760p", "۷۶۰p (استاندارد DVR)", 1352, 760, "بهینه‌شده برای دوربین‌های مداربسته"),
    R720P("720p", "۷۲۰p HD", 1280, 720, "وضوح بالا با سرعت پردازش متعادل"),
    R1080P("1080p", "۱۰۸۰p Full HD", 1920, 1080, "شفاف‌سازی کامل جزئیات چهره و پلاک"),
    R4K("4K", "۴K Ultra HD", 3840, 2160, "بزرگ‌نمایی و بازسازی فوق دقیق")
}

enum class DvrPreset(
    val code: String,
    val titleFa: String,
    val descriptionFa: String,
    val defaultParams: ProcessingParameters
) {
    BALANCED(
        code = "STD-ENHANCE",
        titleFa = "شفاف‌سازی هوشمند",
        descriptionFa = "رفع تاری عمومی، افزایش وضوح و بازیابی جزئیات",
        defaultParams = ProcessingParameters(
            sharpness = 0.72f,
            denoise = 0.45f,
            contrastBoost = 0.50f,
            gammaLift = 0.15f,
            deinterlace = false,
            glareSuppress = 0.25f,
            temporalBlend = 0.35f
        )
    ),
    DVR_DEINTERLACE(
        code = "DVR-CCTV",
        titleFa = "حالت تخصصی DVR",
        descriptionFa = "حذف خطوط شطرنجی آنالوگ، فشرده‌سازی و نویز CCTV",
        defaultParams = ProcessingParameters(
            sharpness = 0.80f,
            denoise = 0.68f,
            contrastBoost = 0.62f,
            gammaLift = 0.25f,
            deinterlace = true,
            glareSuppress = 0.30f,
            temporalBlend = 0.50f
        )
    ),
    NIGHT_IR(
        code = "NIGHT-IR",
        titleFa = "دید در شب و نور کم",
        descriptionFa = "روشن‌سازی سایه‌های تاریک بدون سفیدشدگی و کاهش برفک",
        defaultParams = ProcessingParameters(
            sharpness = 0.65f,
            denoise = 0.78f,
            contrastBoost = 0.70f,
            gammaLift = 0.65f,
            deinterlace = true,
            glareSuppress = 0.40f,
            temporalBlend = 0.55f
        )
    ),
    MOTION_DEBLUR(
        code = "DEBLUR-X",
        titleFa = "رفع تاری حرکتی",
        descriptionFa = "تیزسازی لبه‌ها برای خودروها و سوژه‌های در حال حرکت",
        defaultParams = ProcessingParameters(
            sharpness = 0.95f,
            denoise = 0.35f,
            contrastBoost = 0.58f,
            gammaLift = 0.15f,
            deinterlace = true,
            glareSuppress = 0.20f,
            temporalBlend = 0.20f
        )
    ),
    PLATE_GLARE(
        code = "PLATE-LOCK",
        titleFa = "شکار پلاک و نور چراغ",
        descriptionFa = "مهار نور شدید چراغ خودرو و استخراج حداکثری حروف پلاک",
        defaultParams = ProcessingParameters(
            sharpness = 0.92f,
            denoise = 0.42f,
            contrastBoost = 0.75f,
            gammaLift = 0.10f,
            deinterlace = true,
            glareSuppress = 0.82f,
            temporalBlend = 0.35f
        )
    )
}

data class ProcessingParameters(
    val sharpness: Float = 0.72f,       // 0f..1f
    val denoise: Float = 0.45f,         // 0f..1f
    val contrastBoost: Float = 0.50f,   // 0f..1f
    val gammaLift: Float = 0.15f,       // 0f..1f
    val deinterlace: Boolean = false,
    val glareSuppress: Float = 0.25f,   // 0f..1f
    val temporalBlend: Float = 0.35f    // 0f..1f
)

enum class MediaInputMode(val titleFa: String, val code: String) {
    IMAGE_SINGLE("تصویر تکی", "IMG-1X"),
    IMAGE_MULTI_FUSION("ترکیب چند تصویر (تصاویر سخت)", "FUSION-NX"),
    VIDEO_FRAME_BY_FRAME("ویدیو فریم‌به‌فریم (نامحدود)", "VID-STREAM")
}

enum class AiEnhancementMode(val titleFa: String, val code: String, val subtitleFa: String) {
    LOCAL_PLUS_GEMINI_INTEL(
        titleFa = "DSP + تحلیل هوشمند جمنای",
        code = "HYBRID-INTEL",
        subtitleFa = "شفاف‌سازی محلی + گزارش پلاک و چهره با جمنای"
    ),
    GEMINI_DEEP_RESTORE(
        titleFa = "بازسازی عمیق تصویری جمنای",
        code = "NANO-RESTORE",
        subtitleFa = "بازسازی AI برای بدترین تصاویر تار (نیازمند دسترسی تصویر)"
    ),
    OFFLINE_DSP_ONLY(
        titleFa = "پردازش آفلاین سریع",
        code = "LOCAL-DSP",
        subtitleFa = "بدون نیاز به اینترنت (بهینه برای ویدیو و حریم خصوصی)"
    )
}

data class DetectedFaceCrop(
    val id: String,
    val normalizedBox: RectF,
    val confidence: Float,
    val cropBitmap: Bitmap,
    val frameIndex: Int = 0,
    val label: String = "FACE"
)

data class DetectedPlateCrop(
    val id: String,
    val normalizedBox: RectF,
    val rawText: String,
    val formattedText: String,
    val confidence: Float,
    val cropBitmap: Bitmap,
    val frameIndex: Int = 0
)

data class ForensicAiReport(
    val sceneAssessment: String,
    val lightingAndArtifacts: String,
    val plateCandidates: List<String>,
    val vehicleDescriptions: List<String>,
    val subjectDescriptions: List<String>,
    val forensicRecommendations: List<String>
)

data class ProcessingProgress(
    val stageTitleFa: String,
    val stageCode: String,
    val currentFrame: Int = 0,
    val totalFrames: Int = 1,
    val progressFraction: Float = 0f,
    val processingFps: Float = 0f,
    val estimatedRemainingMs: Long = 0L,
    val elapsedMs: Long = 0L,
    val livePreviewBitmap: Bitmap? = null
)

data class ReferenceImageItem(
    val uri: Uri,
    val thumbnail: Bitmap?,
    val label: String
)

data class ForensicResultBundle(
    val id: String,
    val isVideo: Boolean,
    val originalBitmap: Bitmap?,
    val enhancedBitmap: Bitmap?,
    val originalVideoUri: Uri?,
    val enhancedVideoPath: String?,
    val enhancedImagePath: String?,
    val outputResolution: OutputResolution,
    val outputWidth: Int,
    val outputHeight: Int,
    val preset: DvrPreset,
    val faces: List<DetectedFaceCrop>,
    val plates: List<DetectedPlateCrop>,
    val aiReport: ForensicAiReport? = null,
    val aiDeepRestoredBitmap: Bitmap? = null,
    val aiNoticeMessage: String? = null,
    val durationProcessedMs: Long = 0L,
    val totalFramesProcessed: Int = 1
)

@Serializable
data class ForensicCaseRecord(
    val id: String,
    val timestampEpochMs: Long,
    val title: String,
    val isVideo: Boolean,
    val resolutionCode: String,
    val presetCode: String,
    val outputWidth: Int,
    val outputHeight: Int,
    val outputPath: String,
    val thumbnailPath: String,
    val faceCount: Int,
    val plateCount: Int,
    val detectedPlates: List<String>,
    val aiSummary: String = ""
)
