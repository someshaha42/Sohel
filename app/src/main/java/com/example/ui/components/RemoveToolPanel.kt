package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.bgremove.BgRemovalModel
import com.example.bgremove.SelectedRemoveMedia
import com.example.bgremove.SelectedRemoveMediaKind
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.glassSurface

@Composable
fun RemoveToolPanel(
    selectedMedia: SelectedRemoveMedia,
    previewBitmap: Bitmap?,
    selectedModel: BgRemovalModel,
    isProcessing: Boolean,
    errorMessage: String?,
    onPickAll: () -> Unit,
    onPickPhoto: () -> Unit,
    onPickVideo: () -> Unit,
    onImportFromFile: () -> Unit,
    onSelectModel: (BgRemovalModel) -> Unit,
    onRemoveBackgroundClick: () -> Unit,
    onClearSelection: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val styleColors = StudioStyleTheme.colors
    var showModelMenu by remember { mutableStateOf(false) }

    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .glassSurface(shape = RoundedCornerShape(22.dp), strong = true)
            .testTag("remove_tool_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI Background Removal",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "100% Offline ONNX Inference • Full Resolution",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioEmerald,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                IconButton(
                    onClick = onClose,
                    enabled = !isProcessing,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("remove_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close Remove Tool",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Three Media Selection Options: ALL, PHOTO, VIDEO
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RemoveMediaOptionChip(
                    icon = Icons.Rounded.PermMedia,
                    label = "ALL",
                    tag = "remove_pick_all_button",
                    enabled = !isProcessing,
                    modifier = Modifier.weight(1f),
                    onClick = onPickAll
                )
                RemoveMediaOptionChip(
                    icon = Icons.Rounded.PhotoLibrary,
                    label = "PHOTO",
                    tag = "remove_pick_photo_button",
                    enabled = !isProcessing,
                    modifier = Modifier.weight(1f),
                    onClick = onPickPhoto
                )
                RemoveMediaOptionChip(
                    icon = Icons.Rounded.Videocam,
                    label = "VIDEO",
                    tag = "remove_pick_video_button",
                    enabled = !isProcessing,
                    modifier = Modifier.weight(1f),
                    onClick = onPickVideo
                )
            }

            // Below ALL / PHOTO / VIDEO: Import From File button
            OutlinedButton(
                onClick = onImportFromFile,
                enabled = !isProcessing,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("remove_import_file_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Import From File",
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Selected Media Area
            when (selectedMedia.kind) {
                SelectedRemoveMediaKind.NONE -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 160.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(styleColors.neuRecessed.copy(alpha = 0.45f))
                            .border(1.dp, styleColors.glassBorderSubtle, RoundedCornerShape(16.dp))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoFixHigh,
                                contentDescription = null,
                                tint = MinimalistRoyalBlue,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = "Select a photo to remove its background",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Processed locally on device using U²-NetP or MODNet without losing resolution.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                SelectedRemoveMediaKind.PHOTO -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(styleColors.neuRecessed.copy(alpha = 0.5f))
                            .border(1.dp, styleColors.glassBorderSubtle, RoundedCornerShape(16.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selectedMedia.displayName.ifBlank { "Selected Photo" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (selectedMedia.width > 0 && selectedMedia.height > 0) {
                                    Text(
                                        text = "Original resolution: ${selectedMedia.width} × ${selectedMedia.height} px",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            IconButton(
                                onClick = onClearSelection,
                                enabled = !isProcessing,
                                modifier = Modifier.testTag("remove_clear_selection_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear selected photo",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (previewBitmap != null && !previewBitmap.isRecycled) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 110.dp, max = 176.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF101524)),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    bitmap = previewBitmap.asImageBitmap(),
                                    contentDescription = "Selected photo preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 170.dp)
                                        .testTag("remove_photo_preview_image")
                                )
                            }
                        }

                        // REMOVE action button + AI Model Selector beside it
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = onRemoveBackgroundClick,
                                enabled = !isProcessing,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("remove_execute_button")
                            ) {
                                if (isProcessing) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Removing...", fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoFixHigh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("REMOVE", fontWeight = FontWeight.Bold)
                                }
                            }

                            Box {
                                OutlinedButton(
                                    onClick = { showModelMenu = true },
                                    enabled = !isProcessing,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("remove_model_selector_button")
                                ) {
                                    Text(
                                        text = selectedModel.displayName,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Select AI Model",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                DropdownMenu(
                                    expanded = showModelMenu,
                                    onDismissRequest = { showModelMenu = false },
                                    modifier = Modifier.testTag("remove_model_dropdown")
                                ) {
                                    BgRemovalModel.entries.forEach { model ->
                                        DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text(
                                                        text = model.displayName,
                                                        fontWeight = if (model == selectedModel) FontWeight.Bold else FontWeight.Medium
                                                    )
                                                    Text(
                                                        text = model.description,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            },
                                            modifier = Modifier.testTag("remove_model_option_${model.id}"),
                                            onClick = {
                                                showModelMenu = false
                                                onSelectModel(model)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                SelectedRemoveMediaKind.VIDEO -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(StudioCoral.copy(alpha = 0.14f))
                            .border(1.dp, StudioCoral.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                            .padding(14.dp)
                            .testTag("remove_video_unsupported_card"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = StudioCoral
                            )
                            Text(
                                text = "Video Not Supported by Current AI Models",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "Selected video: ${selectedMedia.displayName.ifBlank { "Video file" }}. The integrated offline AI models (U²-NetP and MODNet) are image-only segmentation models and do not support video background removal. Please choose a photo using PHOTO, ALL, or Import From File.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                SelectedRemoveMediaKind.UNSUPPORTED -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(StudioCoral.copy(alpha = 0.14f))
                            .border(1.dp, StudioCoral.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                            .padding(14.dp)
                            .testTag("remove_unsupported_file_card"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = StudioCoral
                            )
                            Text(
                                text = "Unsupported Media File",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "The selected file (${selectedMedia.displayName}) is not a supported photo format. Please select a PNG, JPG, WEBP, or other standard image file.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (errorMessage != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(StudioCoral.copy(alpha = 0.16f))
                        .border(1.dp, StudioCoral.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("remove_error_banner")
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoveMediaOptionChip(
    icon: ImageVector,
    label: String,
    tag: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val styleColors = StudioStyleTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(shape)
            .background(styleColors.glassFillElevated.copy(alpha = 0.72f))
            .border(1.dp, styleColors.glassBorderSubtle, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .minimumInteractiveComponentSize()
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MinimalistRoyalBlue,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}
