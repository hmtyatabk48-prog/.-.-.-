package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.MediaExporter
import com.example.model.DetectedFaceCrop
import com.example.model.DetectedPlateCrop
import com.example.model.ForensicAiReport
import com.example.ui.ForensicPipelineState
import com.example.ui.ForensicUiState
import com.example.ui.ForensicViewModel
import com.example.ui.components.HudBadge
import com.example.ui.components.TacticalPanelCard
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun TargetsInspectorScreen(
    state: ForensicUiState,
    viewModel: ForensicViewModel,
    onBackToWorkstation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val completed = state.pipelineState as? ForensicPipelineState.Completed
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    if (completed == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            TacticalPanelCard(accentColor = MaterialTheme.colorScheme.secondary) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Radar,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "هنوز پردازشی تکمیل نشده است",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "ابتدا یک تصویر یا ویدیو را در ایستگاه پردازش شفاف‌سازی کنید تا چهره‌ها، پلاک‌ها و گزارش هوشمند در این بخش تفکیک شوند.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onBackToWorkstation,
                        modifier = Modifier.testTag("go_to_workstation_button")
                    ) {
                        Text("بازگشت به ایستگاه پردازش")
                    }
                }
            }
        }
        return
    }

    val bundle = completed.result

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Detected Faces Section
        item {
            TacticalPanelCard(accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Face, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = stringResource(R.string.label_detected_faces),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        HudBadge(text = "${bundle.faces.size} SUBJECTS", color = MaterialTheme.colorScheme.primary)
                    }

                    if (bundle.faces.isEmpty()) {
                        Text(
                            text = "چهره‌ای با وضوح کافی در کادر شناسایی نشد. می‌توانید حالت «رفع تاری حرکتی» یا کیفیت ۱۰۸۰p/4K را امتحان کنید.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(bundle.faces, key = { it.id }) { face ->
                                FaceCropCard(
                                    face = face,
                                    onSaveCrop = {
                                        scope.launch {
                                            val res = MediaExporter.saveBitmapToGallery(
                                                context,
                                                face.cropBitmap,
                                                "Sentinel_Face_${face.id}"
                                            )
                                            val msg = if (res.isSuccess) "تصویر چهره ذخیره شد" else "خطا در ذخیره"
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Detected License Plates Section
        item {
            TacticalPanelCard(accentColor = MaterialTheme.colorScheme.tertiary) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.DirectionsCar, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Text(
                                text = stringResource(R.string.label_detected_plates),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.tertiary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        HudBadge(text = "${bundle.plates.size} PLATES", color = MaterialTheme.colorScheme.tertiary)
                    }

                    if (bundle.plates.isEmpty()) {
                        Text(
                            text = "پلاک مستقیمی توسط موتور OCR محلی جدا نشد. اگر پلاک خیلی تار است، گزارش جمنای زیر یا حالت «شکار پلاک و نور چراغ» را اجرا کنید.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            bundle.plates.forEach { plate ->
                                PlateCropRow(
                                    plate = plate,
                                    onCopy = {
                                        clipboard.setText(AnnotatedString(plate.formattedText))
                                        Toast.makeText(context, "پلاک کپی شد: ${plate.formattedText}", Toast.LENGTH_SHORT).show()
                                    },
                                    onSave = {
                                        scope.launch {
                                            val res = MediaExporter.saveBitmapToGallery(
                                                context,
                                                plate.cropBitmap,
                                                "Sentinel_Plate_${plate.id}"
                                            )
                                            val msg = if (res.isSuccess) "تصویر پلاک ذخیره شد" else "خطا در ذخیره"
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Gemini Forensic Intelligence Report
        item {
            TacticalPanelCard(accentColor = MaterialTheme.colorScheme.secondary) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Text(
                                text = stringResource(R.string.label_ai_forensic),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        HudBadge(text = "GEMINI-4", color = MaterialTheme.colorScheme.secondary)
                    }

                    if (state.isRunningExtraAi) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("در حال تحلیل جزئیات صحنه و پلاک‌ها با هوش مصنوعی...", style = MaterialTheme.typography.bodyMedium)
                        }
                    } else if (bundle.aiReport != null) {
                        ForensicReportBody(bundle.aiReport)
                    } else {
                        Text(
                            text = "برای استخراج تحلیل متنی پلاک‌های نیمه‌خوانا، نوع خودرو و جزئیات امنیتی، تحلیل هوشمند را اجرا کنید.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = { viewModel.runExtraAiAnalysis() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("run_ai_report_button")
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("اجرای تحلیل هوشمند جمنای روی خروجی")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FaceCropCard(
    face: DetectedFaceCrop,
    onSaveCrop: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(142.dp)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), MaterialTheme.shapes.small)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Image(
            bitmap = face.cropBitmap.asImageBitmap(),
            contentDescription = face.label,
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp)
                .clip(MaterialTheme.shapes.extraSmall),
            contentScale = ContentScale.Crop
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = face.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "فریم #${face.frameIndex + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onSaveCrop) {
                Icon(
                    imageVector = Icons.Filled.Download,
                    contentDescription = "ذخیره تصویر چهره",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun PlateCropRow(
    plate: DetectedPlateCrop,
    onCopy: () -> Unit,
    onSave: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f), MaterialTheme.shapes.small)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Image(
            bitmap = plate.cropBitmap.asImageBitmap(),
            contentDescription = "برش پلاک ${plate.formattedText}",
            modifier = Modifier
                .width(120.dp)
                .height(54.dp)
                .clip(MaterialTheme.shapes.extraSmall)
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.extraSmall),
            contentScale = ContentScale.Fit
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = plate.formattedText,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.tertiary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "اطمینان ${(plate.confidence * 100).roundToInt()}% • فریم #${plate.frameIndex + 1}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onCopy) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = "کپی پلاک",
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(20.dp)
            )
        }
        IconButton(onClick = onSave) {
            Icon(
                imageVector = Icons.Filled.Download,
                contentDescription = "ذخیره تصویر پلاک",
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ForensicReportBody(report: ForensicAiReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (report.sceneAssessment.isNotBlank()) {
            ReportBlock("ارزیابی کلی صحنه", report.sceneAssessment)
        }
        if (report.lightingAndArtifacts.isNotBlank()) {
            ReportBlock("وضعیت نور و نویز DVR", report.lightingAndArtifacts)
        }
        if (report.plateCandidates.isNotEmpty()) {
            ReportBlock("پلاک‌های احتمالی شناسایی‌شده", report.plateCandidates.joinToString("  •  "))
        }
        if (report.vehicleDescriptions.isNotEmpty()) {
            ReportBlock("مشخصات خودروها", report.vehicleDescriptions.joinToString("\n• ", prefix = "• "))
        }
        if (report.subjectDescriptions.isNotEmpty()) {
            ReportBlock("مشخصات افراد / سوژه‌ها", report.subjectDescriptions.joinToString("\n• ", prefix = "• "))
        }
        if (report.forensicRecommendations.isNotEmpty()) {
            ReportBlock("پیشنهادهای اپتیکی برای وضوح بیشتر", report.forensicRecommendations.joinToString("\n• ", prefix = "• "))
        }
    }
}

@Composable
private fun ReportBlock(title: String, body: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.secondary,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
