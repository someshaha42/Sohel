package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.LayerAccentMode
import com.example.model.LayerAccentStyle
import com.example.model.LayerEffectStyle
import com.example.model.TextLayer
import com.example.ui.EyedropperTarget
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.neumorphicRaised
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val DEFAULT_OUTLINE_BG_SIZE = 14f
private const val MIN_OUTLINE_BG_SIZE = 14f
private const val MAX_OUTLINE_BG_SIZE = 154f
private const val MAX_OUTLINE_BG_EXTRA_SIZE = 140f

private val OUTLINE_TAB_MODES = listOf(
    LayerAccentMode.OUTLINE,
    LayerAccentMode.BACKGROUND
)

@Composable
fun OutlineToolPanel(
    selectedTextLayer: TextLayer?,
    onUpdateEffectStyleTransient: ((LayerEffectStyle) -> LayerEffectStyle) -> Unit,
    onEndTransaction: () -> Unit,
    onLaunchEyedropper: (EyedropperTarget) -> Unit
) {
    if (selectedTextLayer == null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Select a text layer to edit outline styles.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val currentAccent = selectedTextLayer.accent
    val activeUiMode = when (currentAccent.mode) {
        LayerAccentMode.REVERSE_OUTLINE -> LayerAccentMode.OUTLINE
        LayerAccentMode.REVERSE_BACKGROUND -> LayerAccentMode.BACKGROUND
        else -> currentAccent.mode
    }
    var isEditingDetail by remember(selectedTextLayer.id) { mutableStateOf(false) }
    var showColorPalette by remember(selectedTextLayer.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .testTag("outline_tool_panel"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val isSupportedOutlineTabMode = activeUiMode == LayerAccentMode.OUTLINE || activeUiMode == LayerAccentMode.BACKGROUND
        if (!isEditingDetail || !isSupportedOutlineTabMode) {
            val rows = remember { OUTLINE_TAB_MODES.chunked(2) }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rows.forEach { rowModes ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowModes.forEach { mode ->
                            val isSelected = activeUiMode == mode
                            OutlineModeCard(
                                mode = mode,
                                selected = isSelected,
                                onClick = {
                                    if (!isSelected) {
                                        onUpdateEffectStyleTransient { prev ->
                                            prev.copy(accent = defaultOutlineTabAccent(mode))
                                        }
                                        onEndTransaction()
                                    }
                                    isEditingDetail = true
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        } else {
            val modeTitle = if (activeUiMode == LayerAccentMode.BACKGROUND) "Background" else "Outline"

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("outline_detail_controls"),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { isEditingDetail = false },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("outline_detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = "Back to Outline Options"
                        )
                    }
                    Text(
                        text = modeTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    IconButton(
                        onClick = {
                            onEndTransaction()
                            isEditingDetail = false
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("outline_detail_done_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Done"
                        )
                    }
                }

                when (activeUiMode) {
                    LayerAccentMode.OUTLINE -> {
                        SmoothHorizontalSliderRow(
                            label = "Thickness",
                            value = currentAccent.outlineWidth.coerceAtLeast(0f),
                            defaultMaxRange = 60f,
                            sessionKey = "${selectedTextLayer.id}_outline",
                            sliderTag = "outline_thickness_slider",
                            onValueChange = { w ->
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(
                                        accent = prev.accent.copy(
                                            mode = LayerAccentMode.OUTLINE,
                                            outlineWidth = w.coerceAtLeast(0f)
                                        )
                                    )
                                }
                            },
                            onCommit = onEndTransaction
                        )
                    }

                    LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> {
                        SmoothHorizontalSliderRow(
                            label = "Radius",
                            value = currentAccent.bgCornerRadius.coerceAtLeast(0f),
                            defaultMaxRange = 80f,
                            sessionKey = "${selectedTextLayer.id}_background",
                            sliderTag = "outline_bg_radius_slider",
                            onValueChange = { r ->
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(
                                        accent = prev.accent.copy(
                                            mode = LayerAccentMode.BACKGROUND,
                                            bgCornerRadius = r.coerceAtLeast(0f),
                                            bgPadding = prev.accent.bgPadding.coerceIn(MIN_OUTLINE_BG_SIZE, MAX_OUTLINE_BG_SIZE),
                                            bgPaddingLeft = null,
                                            bgPaddingRight = null,
                                            bgPaddingTop = null,
                                            bgPaddingBottom = null
                                        )
                                    )
                                }
                            },
                            onCommit = onEndTransaction
                        )

                        BackgroundSizeSliderRow(
                            value = currentAccent.bgPadding,
                            onValueChange = { nextSize ->
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(
                                        accent = prev.accent.copy(
                                            mode = LayerAccentMode.BACKGROUND,
                                            bgPadding = nextSize.coerceIn(MIN_OUTLINE_BG_SIZE, MAX_OUTLINE_BG_SIZE),
                                            bgPaddingLeft = null,
                                            bgPaddingRight = null,
                                            bgPaddingTop = null,
                                            bgPaddingBottom = null
                                        )
                                    )
                                }
                            },
                            onReset = {
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(
                                        accent = prev.accent.copy(
                                            mode = LayerAccentMode.BACKGROUND,
                                            bgPadding = DEFAULT_OUTLINE_BG_SIZE,
                                            bgPaddingLeft = null,
                                            bgPaddingRight = null,
                                            bgPaddingTop = null,
                                            bgPaddingBottom = null
                                        )
                                    )
                                }
                                onEndTransaction()
                            },
                            onCommit = onEndTransaction
                        )
                    }
                }

                Text(
                    text = "Color",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                OutlineColorSwatchesRow(
                    selectedArgb = currentAccent.accentColorArgb,
                    onOpenPalette = { showColorPalette = true },
                    onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.FILTER_ACCENT) },
                    onSelectColor = { c ->
                        onUpdateEffectStyleTransient { prev ->
                            prev.copy(accent = prev.accent.copy(accentColorArgb = c))
                        }
                        onEndTransaction()
                    }
                )
            }
        }
    }

    if (showColorPalette) {
        ColorPalettePickerDialog(
            initialArgb = currentAccent.accentColorArgb,
            onColorSelected = { chosenArgb ->
                onUpdateEffectStyleTransient { prev ->
                    prev.copy(accent = prev.accent.copy(accentColorArgb = chosenArgb))
                }
                onEndTransaction()
                showColorPalette = false
            },
            onDismiss = { showColorPalette = false }
        )
    }
}

private fun defaultOutlineTabAccent(mode: LayerAccentMode): LayerAccentStyle {
    return when (mode) {
        LayerAccentMode.OUTLINE -> LayerAccentStyle(
            mode = LayerAccentMode.OUTLINE,
            outlineWidth = 0f,
            accentColorArgb = 0xFF000000L,
            accentOpacity = 1f
        )
        LayerAccentMode.BACKGROUND -> LayerAccentStyle(
            mode = LayerAccentMode.BACKGROUND,
            accentColorArgb = 0xFF000000L,
            accentOpacity = 1f,
            bgCornerRadius = 0f,
            bgPadding = DEFAULT_OUTLINE_BG_SIZE,
            bgPaddingLeft = null,
            bgPaddingRight = null,
            bgPaddingTop = null,
            bgPaddingBottom = null
        )
        else -> LayerAccentStyle(mode = LayerAccentMode.NONE)
    }
}

@Composable
private fun BackgroundSizeSliderRow(
    value: Float,
    onValueChange: (Float) -> Unit,
    onReset: () -> Unit,
    onCommit: () -> Unit
) {
    val clampedExtra = (value - DEFAULT_OUTLINE_BG_SIZE).coerceIn(0f, MAX_OUTLINE_BG_EXTRA_SIZE)
    val isAtDefault = clampedExtra < 0.5f

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Size",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${clampedExtra.roundToInt()}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onReset,
                    enabled = !isAtDefault,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("outline_bg_size_reset_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = "Reset Size",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Reset", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Slider(
            value = clampedExtra,
            onValueChange = { extra ->
                val clamped = extra.coerceIn(0f, MAX_OUTLINE_BG_EXTRA_SIZE)
                val targetPadding = if (clamped < 0.5f) DEFAULT_OUTLINE_BG_SIZE else DEFAULT_OUTLINE_BG_SIZE + clamped
                onValueChange(targetPadding)
            },
            onValueChangeFinished = onCommit,
            valueRange = 0f..MAX_OUTLINE_BG_EXTRA_SIZE,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("outline_bg_size_slider")
        )
    }
}

@Composable
private fun SmoothHorizontalSliderRow(
    label: String,
    value: Float,
    defaultMaxRange: Float,
    sessionKey: String,
    sliderTag: String,
    onValueChange: (Float) -> Unit,
    onCommit: () -> Unit
) {
    val safeVal = value.coerceAtLeast(0f)
    val fixedMax = remember(sessionKey, defaultMaxRange) {
        maxOf(defaultMaxRange, (ceil(safeVal / 20f) * 20f).coerceAtLeast(defaultMaxRange))
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "${safeVal.roundToInt()}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = safeVal.coerceIn(0f, fixedMax),
            onValueChange = { onValueChange(it.coerceIn(0f, fixedMax)) },
            onValueChangeFinished = onCommit,
            valueRange = 0f..fixedMax,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(sliderTag)
        )
    }
}

@Composable
private fun OutlineColorSwatchesRow(
    selectedArgb: Long,
    onOpenPalette: () -> Unit,
    onLaunchEyedropper: () -> Unit,
    onSelectColor: (Long) -> Unit
) {
    val swatches = remember {
        (listOf(0xFF000000L, 0xFFFFFFFFL) + LAYER_COLORS).distinct()
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.5.dp, StudioAzure, CircleShape)
                .clickable(onClick = onLaunchEyedropper)
                .testTag("outline_color_eyedropper"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Colorize,
                contentDescription = "Pick Color with Pen Tool",
                tint = StudioAzure,
                modifier = Modifier.size(16.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(
                    Brush.sweepGradient(
                        listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
                    )
                )
                .border(1.5.dp, Color.White, CircleShape)
                .clickable(onClick = onOpenPalette)
                .testTag("outline_color_palette"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Palette,
                contentDescription = "Open Color Palette",
                tint = Color.White,
                modifier = Modifier.size(15.dp)
            )
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            swatches.forEachIndexed { idx, argb ->
                val selected = selectedArgb == argb
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(argb.toInt()))
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) StudioEmerald else MaterialTheme.colorScheme.outline,
                            shape = CircleShape
                        )
                        .clickable { onSelectColor(argb) }
                        .testTag("outline_color_swatch_$idx")
                )
            }
        }
    }
}

@Composable
private fun OutlineModeCard(
    mode: LayerAccentMode,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = StudioStyleTheme.colors
    val cardBg = if (style.isDark) Color(0xFF1A2240) else Color(0xFF222A44)
    val selectedBorder = if (selected) style.minimalistPrimary else null

    Box(
        modifier = modifier
            .height(74.dp)
            .neumorphicRaised(
                cornerRadius = 16.dp,
                surfaceOverride = cardBg,
                selectedBorderColor = selectedBorder,
                borderWidth = if (selected) 1.75.dp else 1.dp
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .semantics { contentDescription = mode.label }
            .testTag("outline_mode_card_${mode.name.lowercase()}"),
        contentAlignment = Alignment.Center
    ) {
        when (mode) {
            LayerAccentMode.OUTLINE -> {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "Outline",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black,
                        style = MaterialTheme.typography.titleMedium.copy(
                            drawStyle = Stroke(width = 6f, join = StrokeJoin.Round)
                        )
                    )
                    Text(
                        text = "Outline",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
            LayerAccentMode.BACKGROUND -> {
                val textMeasurer = rememberTextMeasurer()
                val labelStyle = TextStyle(
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF14161A),
                    textAlign = TextAlign.Center
                )
                val topMeasured = remember(textMeasurer) {
                    textMeasurer.measure("Text", style = labelStyle)
                }
                val botMeasured = remember(textMeasurer) {
                    textMeasurer.measure("Background", style = labelStyle)
                }
                Box(contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f
                        val padX = 9.dp.toPx()
                        val padY = 4.dp.toPx()
                        val topW = topMeasured.size.width.toFloat()
                        val topH = topMeasured.size.height.toFloat()
                        val botW = botMeasured.size.width.toFloat()
                        val botH = botMeasured.size.height.toFloat()
                        val totalH = topH + botH
                        val topY = cy - totalH * 0.5f
                        val botY = topY + topH
                        val r1 = android.graphics.RectF(
                            cx - topW * 0.5f - padX,
                            topY - padY,
                            cx + topW * 0.5f + padX,
                            botY + 2f
                        )
                        val r2 = android.graphics.RectF(
                            cx - botW * 0.5f - padX,
                            botY - 2f,
                            cx + botW * 0.5f + padX,
                            botY + botH + padY
                        )
                        val unionPath = android.graphics.Path().apply {
                            addRect(r1, android.graphics.Path.Direction.CW)
                            op(
                                android.graphics.Path().apply {
                                    addRect(r2, android.graphics.Path.Direction.CW)
                                },
                                android.graphics.Path.Op.UNION
                            )
                        }
                        val pillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = android.graphics.Color.WHITE
                            pathEffect = android.graphics.CornerPathEffect(6.dp.toPx())
                        }
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawPath(unionPath, pillPaint)
                        }
                    }
                    Text(
                        text = "Text\nBackground",
                        style = labelStyle,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            else -> Unit
        }

        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Adjust ${mode.label}",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}
