package com.example.ui.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.model.DetectedFaceCrop
import com.example.model.DetectedPlateCrop
import com.example.model.ProcessingProgress
import java.io.File
import kotlin.math.roundToInt

fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "کمتر از ۱ ثانیه"
    val totalSec = (ms / 1000L).coerceAtLeast(1L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return if (mins > 0) {
        "$mins دقیقه و $secs ثانیه"
    } else {
        "$secs ثانیه"
    }
}

fun formatMonoTimer(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "$mins:${secs.toString().padStart(2, '0')}"
}

@Composable
fun TacticalGridBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
    val glowColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.05f)
    val bgColor = MaterialTheme.colorScheme.background

    Box(
        modifier = modifier
            .background(bgColor)
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor, Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.14f),
                        radius = size.maxDimension * 0.72f
                    )
                )
                val step = 34.dp.toPx()
                var x = 0f
                while (x < size.width) {
                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.75f)
                    x += step
                }
                var y = 0f
                while (y < size.height) {
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.75f)
                    y += step
                }
            },
        content = content
    )
}

@Composable
fun TacticalPanelCard(
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    content: @Composable () -> Unit
) {
    val panelColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f)
    val borderColor = MaterialTheme.colorScheme.outline

    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(panelColor)
            .border(1.dp, borderColor, MaterialTheme.shapes.medium)
            .drawBehind {
                val bracketLen = 12.dp.toPx()
                val strokeW = 1.8.dp.toPx()
                val inset = 1.dp.toPx()
                drawLine(accentColor, Offset(inset, inset), Offset(inset + bracketLen, inset), strokeW)
                drawLine(accentColor, Offset(inset, inset), Offset(inset, inset + bracketLen), strokeW)
                drawLine(accentColor, Offset(size.width - inset, inset), Offset(size.width - inset - bracketLen, inset), strokeW)
                drawLine(accentColor, Offset(size.width - inset, inset), Offset(size.width - inset, inset + bracketLen), strokeW)
                drawLine(accentColor, Offset(inset, size.height - inset), Offset(inset + bracketLen, size.height - inset), strokeW)
                drawLine(accentColor, Offset(inset, size.height - inset), Offset(inset, size.height - inset - bracketLen), strokeW)
                drawLine(accentColor, Offset(size.width - inset, size.height - inset), Offset(size.width - inset - bracketLen, size.height - inset), strokeW)
                drawLine(accentColor, Offset(size.width - inset, size.height - inset), Offset(size.width - inset, size.height - inset - bracketLen), strokeW)
            }
            .padding(14.dp)
    ) {
        content()
    }
}

@Composable
fun TacticalStatusHeader(
    activeResolutionCode: String,
    activePresetCode: String,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "dotAlpha"
    )

    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = MaterialTheme.shapes.small,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = stringResource(R.string.app_name),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = alpha))
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.hud_status_online),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HudBadge(text = activeResolutionCode, color = MaterialTheme.colorScheme.secondary)
                HudBadge(text = activePresetCode, color = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

@Composable
fun HudBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.55f), MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = color,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
fun ScanningProgressHud(
    progress: ProcessingProgress,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "laser")
    val scanY by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse),
        label = "scanY"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary

    TacticalPanelCard(
        modifier = modifier.fillMaxWidth(),
        accentColor = primaryColor
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                HudBadge(text = progress.stageCode, color = primaryColor)
                Text(
                    text = "${(progress.progressFraction * 100).roundToInt()}٪",
                    style = MaterialTheme.typography.titleMedium,
                    color = primaryColor,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = progress.stageTitleFa,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium
            )

            if (progress.livePreviewBitmap != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .border(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Image(
                        bitmap = progress.livePreviewBitmap.asImageBitmap(),
                        contentDescription = "پیش‌نمایش زنده فریم در حال پردازش",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val lineY = size.height * scanY
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    primaryColor.copy(alpha = 0.25f),
                                    primaryColor
                                ),
                                startY = (lineY - 24f).coerceAtLeast(0f),
                                endY = lineY
                            ),
                            topLeft = Offset(0f, (lineY - 24f).coerceAtLeast(0f)),
                            size = Size(size.width, 24f)
                        )
                        drawLine(
                            color = primaryColor,
                            start = Offset(0f, lineY),
                            end = Offset(size.width, lineY),
                            strokeWidth = 3f
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { progress.progressFraction.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = primaryColor,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TelemetryMetricBox(
                    label = "زمان باقی‌مانده",
                    value = formatDurationMs(progress.estimatedRemainingMs),
                    accent = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricBox(
                    label = "شمارنده فریم",
                    value = "${progress.currentFrame} از ${progress.totalFrames}",
                    accent = secondaryColor,
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricBox(
                    label = if (progress.processingFps > 0f) "سرعت پردازش" else "زمان سپری‌شده",
                    value = if (progress.processingFps > 0f) {
                        "${progress.processingFps.roundToInt()} فریم/ث"
                    } else {
                        formatMonoTimer(progress.elapsedMs)
                    },
                    accent = primaryColor,
                    modifier = Modifier.weight(1f)
                )
            }

            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cancel_processing_button"),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error)
            ) {
                Icon(Icons.Filled.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.action_cancel))
            }
        }
    }
}

@Composable
fun TelemetryMetricBox(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            color = accent,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun BeforeAfterComparisonViewer(
    originalBitmap: Bitmap?,
    enhancedBitmap: Bitmap,
    faces: List<DetectedFaceCrop>,
    plates: List<DetectedPlateCrop>,
    showTargetBoxes: Boolean,
    modifier: Modifier = Modifier
) {
    var splitFraction by remember { mutableFloatStateOf(0.55f) }
    val faceColor = MaterialTheme.colorScheme.primary
    val plateColor = MaterialTheme.colorScheme.tertiary
    val aspect = (enhancedBitmap.width.toFloat() / enhancedBitmap.height.coerceAtLeast(1))
        .coerceIn(0.65f, 2.2f)

    Column(modifier = modifier.fillMaxWidth()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                .pointerInput(originalBitmap) {
                    if (originalBitmap != null) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            splitFraction = (change.position.x / size.width).coerceIn(0.05f, 0.95f)
                        }
                    }
                }
        ) {
            val totalWidthPx = constraints.maxWidth.toFloat()
            val dividerX = totalWidthPx * splitFraction

            Image(
                bitmap = enhancedBitmap.asImageBitmap(),
                contentDescription = "تصویر شفاف‌سازی‌شده نهایی",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )

            if (originalBitmap != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    clipRect(left = 0f, top = 0f, right = size.width * splitFraction, bottom = size.height) {
                        val imgRatio = originalBitmap.width.toFloat() / originalBitmap.height.coerceAtLeast(1)
                        val boxRatio = size.width / size.height
                        val drawW: Float
                        val drawH: Float
                        if (imgRatio > boxRatio) {
                            drawW = size.width
                            drawH = size.width / imgRatio
                        } else {
                            drawH = size.height
                            drawW = size.height * imgRatio
                        }
                        val offX = (size.width - drawW) / 2f
                        val offY = (size.height - drawH) / 2f
                        drawImage(
                            image = originalBitmap.asImageBitmap(),
                            dstOffset = IntOffset(offX.roundToInt(), offY.roundToInt()),
                            dstSize = androidx.compose.ui.unit.IntSize(drawW.roundToInt(), drawH.roundToInt())
                        )
                    }
                }
            }

            if (showTargetBoxes && (faces.isNotEmpty() || plates.isNotEmpty())) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val imgRatio = enhancedBitmap.width.toFloat() / enhancedBitmap.height.coerceAtLeast(1)
                    val boxRatio = size.width / size.height
                    val drawW: Float
                    val drawH: Float
                    if (imgRatio > boxRatio) {
                        drawW = size.width
                        drawH = size.width / imgRatio
                    } else {
                        drawH = size.height
                        drawW = size.height * imgRatio
                    }
                    val offX = (size.width - drawW) / 2f
                    val offY = (size.height - drawH) / 2f

                    faces.forEach { face ->
                        val l = offX + face.normalizedBox.left * drawW
                        val t = offY + face.normalizedBox.top * drawH
                        val r = offX + face.normalizedBox.right * drawW
                        val b = offY + face.normalizedBox.bottom * drawH
                        drawReticleBox(l, t, r, b, faceColor)
                    }
                    plates.forEach { plate ->
                        val l = offX + plate.normalizedBox.left * drawW
                        val t = offY + plate.normalizedBox.top * drawH
                        val r = offX + plate.normalizedBox.right * drawW
                        val b = offY + plate.normalizedBox.bottom * drawH
                        drawReticleBox(l, t, r, b, plateColor)
                    }
                }
            }

            if (originalBitmap != null) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .offset { IntOffset(dividerX.roundToInt() - 1, 0) }
                        .width(2.dp)
                        .background(MaterialTheme.colorScheme.primary)
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset { IntOffset((dividerX - 18.dp.toPx()).roundToInt(), 0) }
                        .size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Compare,
                            contentDescription = "اسلایدر مقایسه قبل و بعد",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                HudBadge(
                    text = "تصویر خام",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                )
                HudBadge(
                    text = "شفاف‌شده",
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                )
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawReticleBox(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    color: Color
) {
    val w = (right - left).coerceAtLeast(8f)
    val h = (bottom - top).coerceAtLeast(8f)
    drawRect(
        color = color.copy(alpha = 0.22f),
        topLeft = Offset(left, top),
        size = Size(w, h)
    )
    drawRect(
        color = color.copy(alpha = 0.7f),
        topLeft = Offset(left, top),
        size = Size(w, h),
        style = Stroke(width = 2f)
    )
    val corner = (minOf(w, h) * 0.28f).coerceIn(6f, 22f)
    val path = Path().apply {
        moveTo(left, top + corner); lineTo(left, top); lineTo(left + corner, top)
        moveTo(right - corner, top); lineTo(right, top); lineTo(right, top + corner)
        moveTo(left, bottom - corner); lineTo(left, bottom); lineTo(left + corner, bottom)
        moveTo(right - corner, bottom); lineTo(right, bottom); lineTo(right, bottom - corner)
    }
    drawPath(path, color = color, style = Stroke(width = 4f, cap = StrokeCap.Square))
}

@Composable
fun ForensicVideoPlayer(
    videoFilePath: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val player = remember(videoFilePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(File(videoFilePath))))
            prepare()
            playWhenReady = false
        }
    }

    DisposableEffect(player) {
        onDispose {
            player.release()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(260.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                }
            },
            update = { view ->
                view.player = player
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
