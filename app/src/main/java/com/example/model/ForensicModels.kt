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
    R360P("۳۶۰", "۳۶۰ (سریع)", 640, 360, "پیش‌نمایش تاکتیکی سریع"),
    R760P("۷۶۰", "۷۶۰ (استاندارد مداربسته)", 1352, 760, "بهینه‌شده برای خروجی دستگاه‌های ضبط تصویر"),
    R720P("۷۲۰", "۷۲۰ اچ‌دی", 1280, 720, "وضوح بالا با سرعت پردازش متعادل"),
    R1080P("۱۰۸۰", "۱۰۸۰ تمام‌اچ‌دی", 1920, 1080, "شفاف‌سازی کامل جزئیات چهره و پلاک"),
    R4K("۴کا", "۴کا فوق‌وضوح", 3840, 2160, "بزرگ‌نمایی و بازسازی فوق دقیق")
}

enum class DvrPreset(
    val code: String,
    val titleFa: String,
    val descriptionFa: String,
    val defaultParams: ProcessingParameters
) {
    BALANCED(
        code = "طبیعی",
        titleFa = "بازسازی واقعی و طبیعی",
        descriptionFa = "رفع تاری و افزایش شفافیت بدون تغییر رنگ و بدون اثر فیلتر",
        defaultParams = ProcessingParameters(
            sharpness = 0.38f,
            denoise = 0.30f,
            contrastBoost = 0.10f,
            gammaLift = 0.0f,
            deinterlace = false,
            glareSuppress = 0.0f,
            temporalBlend = 0.25f
        )
    ),
    DVR_DEINTERLACE(
        code = "مداربسته",
        titleFa = "حالت دوربین مداربسته",
        descriptionFa = "پاکسازی نویز فشرده‌سازی و خطوط شانه‌ای با حفظ رنگ واقعی",
        defaultParams = ProcessingParameters(
            sharpness = 0.42f,
            denoise = 0.48f,
            contrastBoost = 0.14f,
            gammaLift = 0.08f,
            deinterlace = true,
            glareSuppress = 0.08f,
            temporalBlend = 0.35f
        )
    ),
    NIGHT_IR(
        code = "دید شب",
        titleFa = "نورپردازی دید در شب",
        descriptionFa = "روشن‌سازی ملایم سایه‌های تاریک بدون سفیدشدگی و کاهش برفک شب",
        defaultParams = ProcessingParameters(
            sharpness = 0.36f,
            denoise = 0.62f,
            contrastBoost = 0.18f,
            gammaLift = 0.42f,
            deinterlace = false,
            glareSuppress = 0.22f,
            temporalBlend = 0.40f
        )
    ),
    MOTION_DEBLUR(
        code = "ضدحرکت",
        titleFa = "رفع تاری حرکتی",
        descriptionFa = "ترمیم لبه‌های کشیده‌شده خودروها و افراد در حال حرکت",
        defaultParams = ProcessingParameters(
            sharpness = 0.58f,
            denoise = 0.22f,
            contrastBoost = 0.12f,
            gammaLift = 0.0f,
            deinterlace = false,
            glareSuppress = 0.0f,
            temporalBlend = 0.15f
        )
    ),
    PLATE_GLARE(
        code = "پلاک‌خوان",
        titleFa = "شکار پلاک و مهار نور",
        descriptionFa = "کاهش خیرگی نور چراغ خودرو و وضوح بیشتر حروف و ارقام پلاک",
        defaultParams = ProcessingParameters(
            sharpness = 0.56f,
            denoise = 0.28f,
            contrastBoost = 0.22f,
            gammaLift = 0.05f,
            deinterlace = false,
            glareSuppress = 0.52f,
            temporalBlend = 0.25f
        )
    )
}

data class ProcessingParameters(
    val sharpness: Float = 0.38f,
    val denoise: Float = 0.30f,
    val contrastBoost: Float = 0.10f,
    val gammaLift: Float = 0.0f,
    val deinterlace: Boolean = false,
    val glareSuppress: Float = 0.0f,
    val temporalBlend: Float = 0.25f
)

enum class MediaInputMode(val titleFa: String, val code: String) {
    IMAGE_SINGLE("تصویر تکی", "تک‌فریم"),
    IMAGE_MULTI_FUSION("ترکیب چند تصویر", "تلفیقی"),
    VIDEO_FRAME_BY_FRAME("فیلم فریم‌به‌فریم", "جریانی")
}

enum class AiEnhancementMode(val titleFa: String, val code: String, val subtitleFa: String) {
    GEMINI_DEEP_RESTORE(
        titleFa = "بازسازی واقعی و عمیق (پیشنهادی)",
        code = "بازسازی اصلی",
        subtitleFa = "رفع واقعی تاری، ترمیم چهره و خواناکردن پلاک بدون فیلتر"
    ),
    LOCAL_PLUS_GEMINI_INTEL(
        titleFa = "پاکسازی سریع + تحلیل صحنه",
        code = "ترکیبی",
        subtitleFa = "کاهش نویز و شفاف‌سازی طبیعی به همراه گزارش چهره و پلاک"
    ),
    OFFLINE_DSP_ONLY(
        titleFa = "پاکسازی آفلاین سریع",
        code = "آفلاین",
        subtitleFa = "اجرای کاملاً محلی بدون اینترنت؛ مناسب فیلم‌های طولانی"
    )
}

data class DetectedFaceCrop(
    val id: String,
    val normalizedBox: RectF,
    val confidence: Float,
    val cropBitmap: Bitmap,
    val frameIndex: Int = 0,
    val label: String = "نفر"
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
