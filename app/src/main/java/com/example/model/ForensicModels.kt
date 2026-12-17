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
        code = "متعادل",
        titleFa = "شفاف‌سازی استاندارد",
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
        code = "مداربسته",
        titleFa = "حالت تخصصی دوربین مداربسته",
        descriptionFa = "حذف خطوط شانه‌ای آنالوگ، آثار فشرده‌سازی و نویز دوربین",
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
        code = "دید شب",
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
        code = "ضدحرکت",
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
        code = "پلاک‌خوان",
        titleFa = "شکار پلاک و مهار نور",
        descriptionFa = "کاهش خیرگی نور چراغ خودرو و استخراج حداکثری حروف پلاک",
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
    val sharpness: Float = 0.72f,
    val denoise: Float = 0.45f,
    val contrastBoost: Float = 0.50f,
    val gammaLift: Float = 0.15f,
    val deinterlace: Boolean = false,
    val glareSuppress: Float = 0.25f,
    val temporalBlend: Float = 0.35f
)

enum class MediaInputMode(val titleFa: String, val code: String) {
    IMAGE_SINGLE("تصویر تکی", "تک‌فریم"),
    IMAGE_MULTI_FUSION("ترکیب چند تصویر", "تلفیقی"),
    VIDEO_FRAME_BY_FRAME("فیلم فریم‌به‌فریم", "جریانی")
}

enum class AiEnhancementMode(val titleFa: String, val code: String, val subtitleFa: String) {
    LOCAL_PLUS_GEMINI_INTEL(
        titleFa = "پردازش اپتیکی + تحلیل صحنه",
        code = "ترکیبی",
        subtitleFa = "شفاف‌سازی دقیق محلی به همراه گزارش تفکیکی پلاک و سوژه‌ها"
    ),
    GEMINI_DEEP_RESTORE(
        titleFa = "بازسازی عمیق تصاویر بسیار تار",
        code = "بازسازی عمیق",
        subtitleFa = "ترمیم ساختار چهره و جزئیات از دست‌رفته در تصاویر به‌شدت مخدوش"
    ),
    OFFLINE_DSP_ONLY(
        titleFa = "پردازش آفلاین سریع",
        code = "آفلاین",
        subtitleFa = "اجرای کاملاً محلی بدون نیاز به اینترنت و مناسب فیلم‌های حجیم"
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
