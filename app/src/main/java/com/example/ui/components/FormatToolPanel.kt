package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.EditorLayer
import com.example.model.TextAlignOption
import com.example.model.TextCaseMode
import com.example.model.TextLayer
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed

@Composable
fun FormatToolPanel(
    selectedLayer: EditorLayer?,
    onUpdateTextLayer: ((TextLayer) -> TextLayer) -> Unit,
    onApplyTextCase: (TextCaseMode) -> Unit,
    onFlipHorizontal: (String) -> Unit,
    onFlipVertical: (String) -> Unit,
    onFitToCanvas: () -> Unit,
    onFillCanvas: () -> Unit
) {
    if (selectedLayer == null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Select a layer to use Format options.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val textLayer = selectedLayer as? TextLayer
    val layerLocked = selectedLayer.locked
    val styleColors = StudioStyleTheme.colors
    val activeSegmentBg = styleColors.minimalistPrimary.copy(alpha = if (styleColors.isDark) 0.28f else 0.16f)
    val activeTextTint = if (styleColors.isDark) Color.White else styleColors.minimalistPrimary
    val inactiveTextTint = MaterialTheme.colorScheme.onSurface
    val disabledAlpha = 0.35f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("format_tool_panel"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Row 1: B | I | U | S
        val textEnabled = textLayer != null && !layerLocked
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .neumorphicRecessed(cornerRadius = 14.dp)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FormatStyleToggleItem(
                label = "B",
                contentDesc = "Bold",
                selected = textLayer?.isBold == true,
                enabled = textEnabled,
                fontWeight = FontWeight.Bold,
                fontStyle = FontStyle.Normal,
                textDecoration = TextDecoration.None,
                activeBg = activeSegmentBg,
                tint = (if (textLayer?.isBold == true) activeTextTint else inactiveTextTint).let {
                    if (textEnabled) it else it.copy(alpha = disabledAlpha)
                },
                tag = "format_bold_button",
                modifier = Modifier.weight(1f),
                onClick = {
                    onUpdateTextLayer { it.copy(isBold = !it.isBold) }
                }
            )
            FormatStyleToggleItem(
                label = "I",
                contentDesc = "Italic",
                selected = textLayer?.isItalic == true,
                enabled = textEnabled,
                fontWeight = FontWeight.Medium,
                fontStyle = FontStyle.Italic,
                textDecoration = TextDecoration.None,
                activeBg = activeSegmentBg,
                tint = (if (textLayer?.isItalic == true) activeTextTint else inactiveTextTint).let {
                    if (textEnabled) it else it.copy(alpha = disabledAlpha)
                },
                tag = "format_italic_button",
                modifier = Modifier.weight(1f),
                onClick = {
                    onUpdateTextLayer { it.copy(isItalic = !it.isItalic) }
                }
            )
            FormatStyleToggleItem(
                label = "U",
                contentDesc = "Underline",
                selected = textLayer?.isUnderline == true,
                enabled = textEnabled,
                fontWeight = FontWeight.Medium,
                fontStyle = FontStyle.Normal,
                textDecoration = TextDecoration.Underline,
                activeBg = activeSegmentBg,
                tint = (if (textLayer?.isUnderline == true) activeTextTint else inactiveTextTint).let {
                    if (textEnabled) it else it.copy(alpha = disabledAlpha)
                },
                tag = "format_underline_button",
                modifier = Modifier.weight(1f),
                onClick = {
                    onUpdateTextLayer { it.copy(isUnderline = !it.isUnderline) }
                }
            )
            FormatStyleToggleItem(
                label = "S",
                contentDesc = "Strikethrough",
                selected = textLayer?.isStrikethrough == true,
                enabled = textEnabled,
                fontWeight = FontWeight.Medium,
                fontStyle = FontStyle.Normal,
                textDecoration = TextDecoration.LineThrough,
                activeBg = activeSegmentBg,
                tint = (if (textLayer?.isStrikethrough == true) activeTextTint else inactiveTextTint).let {
                    if (textEnabled) it else it.copy(alpha = disabledAlpha)
                },
                tag = "format_strikethrough_button",
                modifier = Modifier.weight(1f),
                onClick = {
                    onUpdateTextLayer { it.copy(isStrikethrough = !it.isStrikethrough) }
                }
            )
        }

        // Row 2: [AA | Aa | aa]  +  [Left | Center | Right]
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left capsule: Text Case
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .neumorphicRecessed(cornerRadius = 14.dp)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val caseItems = listOf(
                    Triple(TextCaseMode.UPPERCASE, "AA", "Uppercase"),
                    Triple(TextCaseMode.TITLE_CASE, "Aa", "Title Case"),
                    Triple(TextCaseMode.LOWERCASE, "aa", "Lowercase")
                )
                caseItems.forEach { (mode, textLabel, desc) ->
                    val isCaseSelected = textLayer?.textCaseMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(
                                if (isCaseSelected) {
                                    Modifier.neumorphicRaised(
                                        cornerRadius = 10.dp,
                                        surfaceOverride = activeSegmentBg,
                                        selectedBorderColor = styleColors.minimalistPrimary.copy(alpha = 0.65f)
                                    )
                                } else {
                                    Modifier.clip(RoundedCornerShape(10.dp))
                                }
                            )
                            .clickable(enabled = textEnabled) { onApplyTextCase(mode) }
                            .semantics { contentDescription = desc }
                            .testTag("format_case_${mode.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = textLabel,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (textEnabled) {
                                if (isCaseSelected) activeTextTint else inactiveTextTint
                            } else {
                                inactiveTextTint.copy(alpha = disabledAlpha)
                            },
                            maxLines = 1
                        )
                    }
                }
            }

            // Right capsule: Text Alignment
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .neumorphicRecessed(cornerRadius = 14.dp)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val alignItems = listOf(
                    TextAlignOption.LEFT to "Align Left",
                    TextAlignOption.CENTER to "Align Center",
                    TextAlignOption.RIGHT to "Align Right"
                )
                alignItems.forEach { (alignOpt, desc) ->
                    val isAlignSelected = textLayer?.explicitAlign == alignOpt
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(
                                if (isAlignSelected) {
                                    Modifier.neumorphicRaised(
                                        cornerRadius = 10.dp,
                                        surfaceOverride = activeSegmentBg,
                                        selectedBorderColor = styleColors.minimalistPrimary.copy(alpha = 0.65f)
                                    )
                                } else {
                                    Modifier.clip(RoundedCornerShape(10.dp))
                                }
                            )
                            .clickable(enabled = textEnabled) {
                                onUpdateTextLayer { current ->
                                    if (current.explicitAlign == alignOpt) {
                                        current.copy(align = TextAlignOption.LEFT, explicitAlign = null)
                                    } else {
                                        current.copy(align = alignOpt, explicitAlign = alignOpt)
                                    }
                                }
                            }
                            .semantics { contentDescription = desc }
                            .testTag("format_align_${alignOpt.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        val iconTint = if (textEnabled) {
                            if (isAlignSelected) activeTextTint else inactiveTextTint
                        } else {
                            inactiveTextTint.copy(alpha = disabledAlpha)
                        }
                        FormatAlignBarsIcon(align = alignOpt, tint = iconTint)
                    }
                }
            }
        }

        // Row 3: Flip H | Flip V | Fit | Fill
        val layerEnabled = !layerLocked
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FormatBottomActionItem(
                label = "Flip H",
                selected = selectedLayer.flipHorizontal,
                enabled = layerEnabled,
                tag = "format_flip_h_button",
                modifier = Modifier.weight(1f),
                onClick = { onFlipHorizontal(selectedLayer.id) },
                iconContent = { tint -> FormatFlipHorizontalIcon(tint = tint) }
            )
            FormatBottomActionItem(
                label = "Flip V",
                selected = selectedLayer.flipVertical,
                enabled = layerEnabled,
                tag = "format_flip_v_button",
                modifier = Modifier.weight(1f),
                onClick = { onFlipVertical(selectedLayer.id) },
                iconContent = { tint -> FormatFlipVerticalIcon(tint = tint) }
            )
            FormatBottomActionItem(
                label = "Fit",
                selected = selectedLayer.fitSnapshot?.mode == "FIT",
                enabled = layerEnabled,
                tag = "format_fit_button",
                modifier = Modifier.weight(1f),
                onClick = onFitToCanvas,
                iconContent = { tint -> FormatFitBoxIcon(tint = tint) }
            )
            FormatBottomActionItem(
                label = "Fill",
                selected = selectedLayer.fitSnapshot?.mode == "FILL",
                enabled = layerEnabled,
                tag = "format_fill_button",
                modifier = Modifier.weight(1f),
                onClick = onFillCanvas,
                iconContent = { tint -> FormatFillBoxIcon(tint = tint) }
            )
        }
    }
}

@Composable
private fun FormatStyleToggleItem(
    label: String,
    contentDesc: String,
    selected: Boolean,
    enabled: Boolean,
    fontWeight: FontWeight,
    fontStyle: FontStyle,
    textDecoration: TextDecoration,
    activeBg: Color,
    tint: Color,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val styleColors = StudioStyleTheme.colors
    val itemModifier = if (selected) {
        modifier
            .fillMaxHeight()
            .neumorphicRaised(
                cornerRadius = 10.dp,
                surfaceOverride = activeBg,
                selectedBorderColor = styleColors.minimalistPrimary.copy(alpha = 0.65f)
            )
    } else {
        modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(10.dp))
    }
    Box(
        modifier = itemModifier
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = contentDesc }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 18.sp,
            fontFamily = FontFamily.Serif,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
            textDecoration = textDecoration,
            color = tint
        )
    }
}

@Composable
private fun FormatBottomActionItem(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    iconContent: @Composable (Color) -> Unit
) {
    val styleColors = StudioStyleTheme.colors
    val tint = if (!enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    } else if (selected) {
        styleColors.minimalistPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val tileMod = if (selected) {
        modifier.neumorphicRaised(
            cornerRadius = 12.dp,
            surfaceOverride = styleColors.minimalistPrimary.copy(alpha = if (styleColors.isDark) 0.22f else 0.14f),
            selectedBorderColor = styleColors.minimalistPrimary.copy(alpha = 0.70f)
        )
    } else {
        modifier.neumorphicRaised(cornerRadius = 12.dp)
    }
    Column(
        modifier = tileMod
            .clickable(enabled = enabled, onClick = onClick)
            .minimumInteractiveComponentSize()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .semantics { contentDescription = label }
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        iconContent(tint)
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun FormatAlignBarsIcon(align: TextAlignOption, tint: Color) {
    Canvas(modifier = Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val strokePx = 1.8.dp.toPx()
        val widths = listOf(0.88f, 0.56f, 0.88f, 0.44f)
        val ys = listOf(0.20f, 0.40f, 0.60f, 0.80f)
        widths.forEachIndexed { idx, wf ->
            val lineW = w * wf
            val startX = when (align) {
                TextAlignOption.LEFT -> 0f
                TextAlignOption.CENTER -> (w - lineW) * 0.5f
                TextAlignOption.RIGHT -> w - lineW
            }
            val y = h * ys[idx]
            drawLine(
                color = tint,
                start = Offset(startX, y),
                end = Offset(startX + lineW, y),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun FormatFlipHorizontalIcon(tint: Color) {
    Canvas(modifier = Modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val strokePx = 1.8.dp.toPx()
        // Center vertical divider
        drawLine(
            color = tint,
            start = Offset(w * 0.5f, h * 0.14f),
            end = Offset(w * 0.5f, h * 0.86f),
            strokeWidth = strokePx,
            cap = StrokeCap.Round
        )
        // Left triangle pointing right
        val leftTri = Path().apply {
            moveTo(w * 0.12f, h * 0.24f)
            lineTo(w * 0.38f, h * 0.5f)
            lineTo(w * 0.12f, h * 0.76f)
            close()
        }
        drawPath(
            path = leftTri,
            color = tint,
            style = Stroke(width = strokePx, join = StrokeJoin.Round)
        )
        // Right triangle pointing left
        val rightTri = Path().apply {
            moveTo(w * 0.88f, h * 0.24f)
            lineTo(w * 0.62f, h * 0.5f)
            lineTo(w * 0.88f, h * 0.76f)
            close()
        }
        drawPath(
            path = rightTri,
            color = tint,
            style = Stroke(width = strokePx, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun FormatFlipVerticalIcon(tint: Color) {
    Canvas(modifier = Modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val strokePx = 1.8.dp.toPx()
        // Center horizontal divider
        drawLine(
            color = tint,
            start = Offset(w * 0.14f, h * 0.5f),
            end = Offset(w * 0.86f, h * 0.5f),
            strokeWidth = strokePx,
            cap = StrokeCap.Round
        )
        // Top triangle pointing down
        val topTri = Path().apply {
            moveTo(w * 0.24f, h * 0.12f)
            lineTo(w * 0.76f, h * 0.12f)
            lineTo(w * 0.5f, h * 0.38f)
            close()
        }
        drawPath(
            path = topTri,
            color = tint,
            style = Stroke(width = strokePx, join = StrokeJoin.Round)
        )
        // Bottom triangle pointing up
        val botTri = Path().apply {
            moveTo(w * 0.24f, h * 0.88f)
            lineTo(w * 0.76f, h * 0.88f)
            lineTo(w * 0.5f, h * 0.62f)
            close()
        }
        drawPath(
            path = botTri,
            color = tint,
            style = Stroke(width = strokePx, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun FormatFitBoxIcon(tint: Color) {
    Canvas(modifier = Modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val strokePx = 1.8.dp.toPx()
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.12f, h * 0.20f),
            size = Size(w * 0.76f, h * 0.60f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = strokePx)
        )
        drawRect(
            color = tint.copy(alpha = 0.38f),
            topLeft = Offset(w * 0.28f, h * 0.23f),
            size = Size(w * 0.44f, h * 0.54f)
        )
    }
}

@Composable
private fun FormatFillBoxIcon(tint: Color) {
    Canvas(modifier = Modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val strokePx = 1.8.dp.toPx()
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.12f, h * 0.20f),
            size = Size(w * 0.76f, h * 0.60f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = strokePx)
        )
        drawRect(
            color = tint.copy(alpha = 0.42f),
            topLeft = Offset(w * 0.16f, h * 0.24f),
            size = Size(w * 0.68f, h * 0.52f)
        )
    }
}
