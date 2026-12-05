package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.AutoFixOff
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bgremove.BgModelRole
import com.example.bgremove.OnnxModelMetadata
import com.example.bgremove.SubjectDetectionResult
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import kotlin.math.roundToInt

@Composable
fun BgRemoveToolPanel(
    models: List<OnnxModelMetadata>,
    selectedModelId: String?,
    runningModelId: String?,
    appliedModelId: String?,
    isRemoving: Boolean,
    isImporting: Boolean,
    hasSelectedImage: Boolean,
    detectionResult: SubjectDetectionResult?,
    statusText: String?,
    qualityScore: Float?,
    onImportClick: () -> Unit,
    onProcessOrApplyClick: () -> Unit,
    onSelectModel: (String) -> Unit,
    onCycleNormalization: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onOpenEraserClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = StudioStyleTheme.colors
    val selectableModels = models.filter { it.role == BgModelRole.SEGMENTATION }
    val activeModel = selectableModels.firstOrNull { it.id == (runningModelId ?: selectedModelId ?: appliedModelId) }

    val hasSwitchedWhileRunning = isRemoving && selectedModelId != null && selectedModelId != runningModelId
    val hasSwitchedAfterApplied = !isRemoving && selectedModelId != null && appliedModelId != null && selectedModelId != appliedModelId
    val actionLabel = when {
        hasSwitchedWhileRunning || hasSwitchedAfterApplied -> "Apply"
        isRemoving -> "Processing..."
        else -> "Process"
    }
    val actionEnabled = hasSelectedImage && !isImporting && (
        !isRemoving || hasSwitchedWhileRunning
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("bg_remove_options_panel"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Top Action Bar: Import (ZIP/ONNX) + Process/Apply + Close
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onImportClick,
                enabled = !isImporting,
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("bg_remove_import_button")
            ) {
                if (isImporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MinimalistRoyalBlue
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.FolderZip,
                        contentDescription = "Import ZIP or ONNX",
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isImporting) "Importing..." else "Import",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Button(
                onClick = onProcessOrApplyClick,
                enabled = actionEnabled,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (hasSwitchedWhileRunning || hasSwitchedAfterApplied) StudioAmber else MinimalistRoyalBlue,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("bg_remove_process_button")
            ) {
                if (isRemoving && !hasSwitchedWhileRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = actionLabel,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = actionLabel,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onOpenEraserClick,
                enabled = hasSelectedImage && !isRemoving && !isImporting,
                modifier = Modifier
                    .size(48.dp)
                    .neumorphicRaised(cornerRadius = 14.dp)
                    .testTag("bg_remove_eraser_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoFixOff,
                    contentDescription = "Eraser",
                    tint = if (hasSelectedImage && !isRemoving && !isImporting) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    }
                )
            }
        }

        // Current Active Model & Smart Detection Readout
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .neumorphicRecessed(cornerRadius = 12.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when {
                        isRemoving && runningModelId != null ->
                            "Using: ${selectableModels.firstOrNull { it.id == runningModelId }?.displayName ?: "ONNX"}"
                        activeModel != null ->
                            "Current: ${activeModel.displayName}"
                        else -> "Current: No ONNX model selected"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isRemoving) StudioAmber else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("bg_remove_active_model_label")
                )

                if (qualityScore != null && !isRemoving) {
                    val pct = (qualityScore * 100f).roundToInt().coerceIn(0, 100)
                    Text(
                        text = "Matte $pct%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = StudioEmerald,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }

            val subLine = buildString {
                if (detectionResult != null) {
                    val confPct = (detectionResult.confidence * 100f).roundToInt()
                    append("Detected: ${detectionResult.label} ($confPct%)")
                } else if (!statusText.isNullOrBlank()) {
                    append(statusText)
                } else if (!hasSelectedImage) {
                    append("Select an image layer on canvas to remove its background.")
                } else {
                    append("Tap a model below to switch, or Import .zip / .onnx files.")
                }
            }
            Text(
                text = subLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Loaded ONNX Models List
        if (selectableModels.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .neumorphicRaised(cornerRadius = 14.dp)
                    .padding(14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No .onnx remover files loaded yet. Tap Import to load a .zip archive or .onnx models (e.g. u2net_human_seg.onnx, isnet-anime.onnx, birefnet.onnx).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("bg_remove_model_list"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 4.dp)
            ) {
                items(selectableModels, key = { it.id }) { model ->
                    val isSelected = model.id == selectedModelId
                    val isRunning = isRemoving && model.id == runningModelId
                    val isApplied = !isRemoving && model.id == appliedModelId
                    val borderColor = when {
                        isRunning -> StudioAmber
                        isSelected -> MinimalistRoyalBlue
                        isApplied -> StudioEmerald.copy(alpha = 0.7f)
                        else -> style.glassBorderSubtle
                    }
                    val cardBg = when {
                        isRunning -> StudioAmber.copy(alpha = if (style.isDark) 0.18f else 0.10f)
                        isSelected -> MinimalistRoyalBlue.copy(alpha = if (style.isDark) 0.20f else 0.11f)
                        else -> Color.Transparent
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .neumorphicRaised(
                                cornerRadius = 12.dp,
                                surfaceOverride = if (cardBg == Color.Transparent) null else cardBg,
                                selectedBorderColor = borderColor,
                                borderWidth = if (isSelected || isRunning) 1.5.dp else 1.dp
                            )
                            .clickable { onSelectModel(model.id) }
                            .minimumInteractiveComponentSize()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("bg_model_item_${model.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        model.role == BgModelRole.DETECTOR -> StudioAzure.copy(alpha = 0.18f)
                                        isRunning -> StudioAmber.copy(alpha = 0.22f)
                                        isSelected -> MinimalistRoyalBlue.copy(alpha = 0.20f)
                                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isRunning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = StudioAmber
                                )
                            } else {
                                Icon(
                                    imageVector = if (model.role == BgModelRole.DETECTOR) {
                                        Icons.Rounded.CenterFocusStrong
                                    } else {
                                        Icons.Rounded.AutoFixHigh
                                    },
                                    contentDescription = model.role.label,
                                    tint = when {
                                        model.role == BgModelRole.DETECTOR -> StudioAzure
                                        isSelected -> MinimalistRoyalBlue
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = model.displayName,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (isSelected || isRunning) FontWeight.Bold else FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = model.formattedSize,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (model.isBuiltIn) "• Default" else "• ${model.targetCategory.label}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = if (model.isBuiltIn) MinimalistRoyalBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "• ${model.inputSpecSummary}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (!model.isBuiltIn && model.role == BgModelRole.SEGMENTATION && isSelected) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MinimalistRoyalBlue.copy(alpha = 0.14f))
                                    .border(1.dp, MinimalistRoyalBlue.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                                    .clickable { onCycleNormalization(model.id) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                                    .testTag("bg_model_norm_${model.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = "Cycle Normalization",
                                    tint = MinimalistRoyalBlue,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = model.normalization.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MinimalistRoyalBlue
                                )
                            }
                        }

                        if (isSelected || isApplied) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = if (isSelected) "Selected" else "Applied",
                                tint = if (isSelected) MinimalistRoyalBlue else StudioEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        if (!model.isBuiltIn) {
                            IconButton(
                                onClick = { onDeleteModel(model.id) },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("bg_model_delete_${model.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete ${model.displayName}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
