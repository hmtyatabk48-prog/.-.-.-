package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BurstMode
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AiEnhancementMode
import com.example.model.DvrPreset
import com.example.model.ForensicResultBundle
import com.example.model.MediaInputMode
import com.example.model.OutputResolution
import com.example.ui.ForensicPipelineState
import com.example.ui.ForensicUiState
import com.example.ui.ForensicViewModel
import com.example.ui.components.CleanForensicOutputViewer
import com.example.ui.components.ForensicVideoPlayer
import com.example.ui.components.HudBadge
import com.example.ui.components.ScanningProgressHud
import com.example.ui.components.TacticalPanelCard
import com.example.ui.components.TacticalStatusHeader
import com.example.ui.components.TelemetryMetricBox
import com.example.ui.components.formatDurationMs

@Composable
fun WorkstationScreen(
    state: ForensicUiState,
    viewModel: ForensicViewModel,
    onOpenTargetsTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> uri?.let { viewModel.onPrimaryImagePicked(it) } }
    )
    val multiRefPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 6),
        onResult = { uris -> if (uris.isNotEmpty()) viewModel.onReferenceImagesPicked(uris) }
    )
    val videoPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> uri?.let { viewModel.onVideoPicked(it) } }
    )
    val videoDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> uri?.let { viewModel.onVideoPicked(it) } }
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 860.dp

        if (isWideScreen) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1.15f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    TacticalStatusHeader(
                        activeResolutionCode = state.selectedResolution.code,
                        activePresetCode = state.selectedPreset.code
                    )
                    ViewportAndResultsSection(
                        state = state,
                        viewModel = viewModel,
                        onOpenTargetsTab = onOpenTargetsTab,
                        onPickPrimaryImage = {
                            primaryImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onPickVideo = {
                            videoPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        }
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(0.85f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ControlsAndPipelineSection(
                        state = state,
                        viewModel = viewModel,
                        onPickPrimaryImage = {
                            primaryImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onPickMultiRefs = {
                            multiRefPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onPickVideoGallery = {
                            videoPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                        onPickVideoFile = {
                            videoDocumentPicker.launch(arrayOf("video/*"))
                        }
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                TacticalStatusHeader(
                    activeResolutionCode = state.selectedResolution.code,
                    activePresetCode = state.selectedPreset.code
                )
                ViewportAndResultsSection(
                    state = state,
                    viewModel = viewModel,
                    onOpenTargetsTab = onOpenTargetsTab,
                    onPickPrimaryImage = {
                        primaryImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onPickVideo = {
                        videoPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    }
                )
                ControlsAndPipelineSection(
                    state = state,
                    viewModel = viewModel,
                    onPickPrimaryImage = {
                        primaryImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onPickMultiRefs = {
                        multiRefPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onPickVideoGallery = {
                        videoPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    onPickVideoFile = {
                        videoDocumentPicker.launch(arrayOf("video/*"))
                    }
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ViewportAndResultsSection(
    state: ForensicUiState,
    viewModel: ForensicViewModel,
    onOpenTargetsTab: () -> Unit,
    onPickPrimaryImage: () -> Unit,
    onPickVideo: () -> Unit
) {
    when (val pipeline = state.pipelineState) {
        is ForensicPipelineState.Processing -> {
            ScanningProgressHud(
                progress = pipeline.progress,
                onCancel = { viewModel.cancelProcessing() }
            )
        }

        is ForensicPipelineState.Completed -> {
            CompletedResultViewport(
                result = pipeline.result,
                showTargetBoxes = state.showTargetBoxes,
                onToggleBoxes = { viewModel.toggleTargetBoxes() },
                onSaveGallery = { viewModel.saveCurrentOutputToGallery() },
                onShare = { viewModel.shareCurrentOutput() },
                onOpenTargetsTab = onOpenTargetsTab
            )
        }

        is ForensicPipelineState.Error -> {
            TacticalPanelCard(accentColor = MaterialTheme.colorScheme.error) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HudBadge(text = "خطای پردازش", color = MaterialTheme.colorScheme.error)
                    Text(
                        text = pipeline.message,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        is ForensicPipelineState.Idle -> {
            IdlePreviewViewport(
                state = state,
                onPickPrimaryImage = onPickPrimaryImage,
                onPickVideo = onPickVideo
            )
        }
    }

    if (!state.statusBannerMessage.isNullOrBlank()) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = MaterialTheme.shapes.small,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = state.statusBannerMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { viewModel.clearStatusBanner() }) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "بستن پیام",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun IdlePreviewViewport(
    state: ForensicUiState,
    onPickPrimaryImage: () -> Unit,
    onPickVideo: () -> Unit
) {
    TacticalPanelCard(accentColor = MaterialTheme.colorScheme.secondary) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "پنجره دید اپتیکی",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.Bold
                )
                HudBadge(text = state.inputMode.code, color = MaterialTheme.colorScheme.primary)
            }

            if (state.inputMode == MediaInputMode.VIDEO_FRAME_BY_FRAME && state.selectedVideoUri != null) {
                val meta = state.videoMetadata
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .border(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    if (state.videoPreviewFrame != null) {
                        Image(
                            bitmap = state.videoPreviewFrame.asImageBitmap(),
                            contentDescription = "پیش‌نمایش فریم اول فیلم",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit
                        )
                    }
                    HudBadge(
                        text = if (meta != null) "${meta.width}×${meta.height} • ${meta.estimatedTotalFrames} فریم" else "فیلم بارگذاری شد",
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                    )
                }
                if (meta != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        TelemetryMetricBox(
                            label = "مدت فیلم",
                            value = formatDurationMs(meta.durationMs),
                            accent = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryMetricBox(
                            label = "تعداد کل فریم",
                            value = "${meta.estimatedTotalFrames}",
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryMetricBox(
                            label = "نرخ فریم",
                            value = "${meta.frameRate.toInt()} بر ثانیه",
                            accent = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else if (state.inputMode != MediaInputMode.VIDEO_FRAME_BY_FRAME && state.primaryPreviewBitmap != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .border(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Image(
                        bitmap = state.primaryPreviewBitmap.asImageBitmap(),
                        contentDescription = "تصویر خام انتخاب‌شده",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                    HudBadge(
                        text = "ابعاد خام: ${state.primaryPreviewBitmap.width}×${state.primaryPreviewBitmap.height}",
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(MaterialTheme.shapes.small)
                        .border(1.dp, MaterialTheme.colorScheme.outline)
                        .clickable {
                            if (state.inputMode == MediaInputMode.VIDEO_FRAME_BY_FRAME) onPickVideo() else onPickPrimaryImage()
                        }
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_tactical_optics_banner_1797543839569),
                        contentDescription = "صفحه آماده ایستگاه اپتیکی",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.2f),
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.9f)
                                    )
                                )
                            )
                            .padding(16.dp),
                        contentAlignment = Alignment.BottomStart
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "آماده دریافت تصویر تار یا فیلم دوربین مداربسته",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "برای انتخاب فایل ضربه بزنید؛ تصویر تکی، چند تصویر مرجع یا فیلم بدون محدودیت حجم پشتیبانی می‌شود.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompletedResultViewport(
    result: ForensicResultBundle,
    showTargetBoxes: Boolean,
    onToggleBoxes: () -> Unit,
    onSaveGallery: () -> Unit,
    onShare: () -> Unit,
    onOpenTargetsTab: () -> Unit
) {
    var showOriginal by remember(result.id) { mutableStateOf(false) }

    TacticalPanelCard(accentColor = MaterialTheme.colorScheme.primary) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (result.aiDeepRestoredBitmap != null) {
                            "نتیجه نهایی بازسازی عمیق"
                        } else {
                            "نتیجه نهایی شفاف‌سازی"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "وضوح خروجی: ${result.outputWidth}×${result.outputHeight} • مدت پردازش: ${formatDurationMs(result.durationProcessedMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (!result.isVideo) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (result.originalBitmap != null) {
                            FilterChip(
                                selected = showOriginal,
                                onClick = { showOriginal = !showOriginal },
                                label = {
                                    Text(
                                        text = if (showOriginal) "بازگشت به خروجی" else "نمایش خام",
                                        maxLines = 1
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.tertiary
                                ),
                                modifier = Modifier.testTag("toggle_original_button")
                            )
                        }
                        IconButton(
                            onClick = onToggleBoxes,
                            modifier = Modifier.testTag("toggle_boxes_button")
                        ) {
                            Icon(
                                imageVector = if (showTargetBoxes) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                contentDescription = "نمایش یا مخفی‌کردن کادر چهره و پلاک",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            if (result.isVideo && result.enhancedVideoPath != null) {
                ForensicVideoPlayer(videoFilePath = result.enhancedVideoPath)
            } else if (result.enhancedBitmap != null) {
                CleanForensicOutputViewer(
                    originalBitmap = result.originalBitmap,
                    enhancedBitmap = result.enhancedBitmap,
                    faces = result.faces,
                    plates = result.plates,
                    showTargetBoxes = showTargetBoxes,
                    showOriginal = showOriginal
                )
            }

            if (!result.aiNoticeMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = result.aiNoticeMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = onOpenTargetsTab,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_faces_summary")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Filled.Face, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "${result.faces.size} چهره استخراج‌شده",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Surface(
                    onClick = onOpenTargetsTab,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = MaterialTheme.shapes.small,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_plates_summary")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Filled.DirectionsCar, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "${result.plates.size} پلاک شناسایی‌شده",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.tertiary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onSaveGallery,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("save_gallery_button")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_save_gallery), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("share_output_button")
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_share), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ControlsAndPipelineSection(
    state: ForensicUiState,
    viewModel: ForensicViewModel,
    onPickPrimaryImage: () -> Unit,
    onPickMultiRefs: () -> Unit,
    onPickVideoGallery: () -> Unit,
    onPickVideoFile: () -> Unit
) {
    var showFineTuning by remember { mutableStateOf(false) }

    // Unified Console Control Panel
    TacticalPanelCard(accentColor = MaterialTheme.colorScheme.primary) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Source Input Section
            Text(
                text = "منبع ورودی رسانه",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MediaInputMode.entries.forEach { mode ->
                    val selected = state.inputMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.setInputMode(mode) },
                        label = { Text(mode.titleFa, maxLines = 1) },
                        leadingIcon = {
                            Icon(
                                imageVector = when (mode) {
                                    MediaInputMode.IMAGE_SINGLE -> Icons.Filled.Image
                                    MediaInputMode.IMAGE_MULTI_FUSION -> Icons.Filled.BurstMode
                                    MediaInputMode.VIDEO_FRAME_BY_FRAME -> Icons.Filled.VideoFile
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.testTag("mode_${mode.name.lowercase()}")
                    )
                }
            }

            if (state.inputMode == MediaInputMode.VIDEO_FRAME_BY_FRAME) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onPickVideoGallery,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pick_video_gallery_button")
                    ) {
                        Icon(Icons.Filled.VideoFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("انتخاب از گالری", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onPickVideoFile,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pick_video_file_button")
                    ) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("فایل ضبط دوربین", maxLines = 1)
                    }
                }
                Text(
                    text = "پردازش جریانی فریم‌به‌فریم بدون محدودیت حجم انجام می‌شود و زمان تقریبی پایان به‌صورت زنده نمایش داده خواهد شد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onPickPrimaryImage,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pick_primary_image_button")
                    ) {
                        Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_pick_image), maxLines = 1)
                    }
                    if (state.inputMode == MediaInputMode.IMAGE_MULTI_FUSION) {
                        OutlinedButton(
                            onClick = onPickMultiRefs,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pick_multi_ref_button")
                        ) {
                            Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تصاویر کمکی (${state.referenceImages.size}/۶)", maxLines = 1)
                        }
                    }
                }

                if (state.inputMode == MediaInputMode.IMAGE_MULTI_FUSION) {
                    Text(
                        text = "برای تصاویر بسیار تار، ۲ تا ۶ تصویر دیگر از همان صحنه اضافه کنید تا موتور هم‌ترازی از همه آن‌ها برای بازیابی جزئیات کمک بگیرد.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.referenceImages.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            items(state.referenceImages, key = { it.uri.toString() }) { refItem ->
                                Box(
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(MaterialTheme.shapes.small)
                                        .border(1.dp, MaterialTheme.colorScheme.secondary, MaterialTheme.shapes.small)
                                ) {
                                    if (refItem.thumbnail != null) {
                                        Image(
                                            bitmap = refItem.thumbnail.asImageBitmap(),
                                            contentDescription = refItem.label,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.removeReferenceImage(refItem.uri) },
                                        modifier = Modifier.align(Alignment.TopEnd)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.error),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = "حذف تصویر کمکی",
                                                tint = MaterialTheme.colorScheme.onError,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

            // Output Resolution Section
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.HighQuality, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                Text(
                    text = stringResource(R.string.label_output_quality),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.Bold
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutputResolution.entries.forEach { res ->
                    FilterChip(
                        selected = state.selectedResolution == res,
                        onClick = { viewModel.selectResolution(res) },
                        label = {
                            Text("${res.labelFa} (${res.width}×${res.height})", maxLines = 1)
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.secondary
                        ),
                        modifier = Modifier.testTag("res_${res.name.lowercase()}")
                    )
                }
            }
            Text(
                text = state.selectedResolution.subtitleFa,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    // DVR & Optical Calibration Card
    TacticalPanelCard(accentColor = MaterialTheme.colorScheme.tertiary) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.label_dvr_preset),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = { showFineTuning = !showFineTuning }) {
                    Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (showFineTuning) "بستن تنظیمات" else "تنظیم دستی")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DvrPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = state.selectedPreset == preset,
                        onClick = { viewModel.selectPreset(preset) },
                        label = { Text(preset.titleFa, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.tertiary
                        ),
                        modifier = Modifier.testTag("preset_${preset.name.lowercase()}")
                    )
                }
            }
            Text(
                text = state.selectedPreset.descriptionFa,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            AnimatedVisibility(visible = showFineTuning) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TacticalSliderRow("شدت شفاف‌سازی و رفع تاری", state.parameters.sharpness) { v ->
                        viewModel.updateParameters { it.copy(sharpness = v) }
                    }
                    TacticalSliderRow("حذف نویز و برفک دوربین مداربسته", state.parameters.denoise) { v ->
                        viewModel.updateParameters { it.copy(denoise = v) }
                    }
                    TacticalSliderRow("کنتراست موضعی صحنه", state.parameters.contrastBoost) { v ->
                        viewModel.updateParameters { it.copy(contrastBoost = v) }
                    }
                    TacticalSliderRow("تقویت نور در تاریکی و دید شب", state.parameters.gammaLift) { v ->
                        viewModel.updateParameters { it.copy(gammaLift = v) }
                    }
                    TacticalSliderRow("مهار نور شدید چراغ و پلاک", state.parameters.glareSuppress) { v ->
                        viewModel.updateParameters { it.copy(glareSuppress = v) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("رفع خطوط شانه‌ای تصاویر آنالوگ", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = state.parameters.deinterlace,
                            onCheckedChange = { checked ->
                                viewModel.updateParameters { it.copy(deinterlace = checked) }
                            }
                        )
                    }
                }
            }
        }
    }

    // Engine Mode + Launch Button + Pre-Estimated Time
    TacticalPanelCard(accentColor = MaterialTheme.colorScheme.primary) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text(
                    text = "حالت موتور بازسازی و تحلیل",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }

            AiEnhancementMode.entries.forEach { mode ->
                val selected = state.aiMode == mode
                Surface(
                    onClick = { viewModel.selectAiMode(mode) },
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    ),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = mode.titleFa,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = mode.subtitleFa,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        HudBadge(
                            text = mode.code,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (state.preEstimatedMs > 0L) {
                val extraAiMs = when (state.aiMode) {
                    AiEnhancementMode.GEMINI_DEEP_RESTORE -> 30_000L
                    AiEnhancementMode.LOCAL_PLUS_GEMINI_INTEL -> 4_000L
                    AiEnhancementMode.OFFLINE_DSP_ONLY -> 0L
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "مدت زمان تقریبی پردازش:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "حدود ${formatDurationMs(state.preEstimatedMs + extraAiMs)}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            val canStart = when (state.inputMode) {
                MediaInputMode.VIDEO_FRAME_BY_FRAME -> state.selectedVideoUri != null
                else -> state.primaryImageUri != null
            } && state.pipelineState !is ForensicPipelineState.Processing

            Button(
                onClick = { viewModel.startEnhancement() },
                enabled = canStart,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("start_enhancement_button")
            ) {
                Icon(
                    imageVector = if (state.inputMode == MediaInputMode.VIDEO_FRAME_BY_FRAME) Icons.Filled.PlayArrow else Icons.Filled.AutoFixHigh,
                    contentDescription = null
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.action_start_enhance),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun TacticalSliderRow(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "${(value * 100).toInt()}٪",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary
            )
        )
    }
}
