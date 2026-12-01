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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.EmbossPolarity
import com.example.model.EmbossStyleType
import com.example.model.LayerAccentMode
import com.example.model.LayerAccentStyle
import com.example.model.LayerEffectStyle
import com.example.model.ShadowColorMode
import com.example.model.ShadowStyleType
import com.example.model.TextLayer
import com.example.model.ThreeDColorMode
import com.example.model.ThreeDStyleType
import com.example.ui.EyedropperTarget
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import kotlin.math.abs
import kotlin.math.roundToInt

private const val DEFAULT_OUTLINE_BG_SIZE = 12f
private const val DEFAULT_OUTLINE_BG_CORNER = 14f
private const val MIN_OUTLINE_BG_SIZE = 0f
private const val MAX_OUTLINE_BG_SIZE = 120f

private val OUTLINE_TAB_MODES = listOf(
    LayerAccentMode.OUTLINE,
    LayerAccentMode.BACKGROUND,
    LayerAccentMode.THREE_D,
    LayerAccentMode.EMBOSS,
    LayerAccentMode.SHADOW
)

private val QUICK_3D_ANGLES = listOf(45f, 90f, 135f, 225f, 315f)

private enum class OutlinePaletteTarget {
    ACCENT,
    THREE_D_COLOR_1,
    THREE_D_COLOR_2,
    THREE_D_RIM,
    EMBOSS_HIGHLIGHT,
    EMBOSS_SHADOW,
    SHADOW_COLOR_1,
    SHADOW_COLOR_2,
    SHADOW_GLOW_COLOR_1,
    SHADOW_GLOW_COLOR_2
}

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
    var activePaletteTarget by remember(selectedTextLayer.id) { mutableStateOf<OutlinePaletteTarget?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .testTag("outline_tool_panel"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val isSupportedOutlineTabMode = activeUiMode == LayerAccentMode.OUTLINE ||
            activeUiMode == LayerAccentMode.BACKGROUND ||
            activeUiMode == LayerAccentMode.THREE_D ||
            activeUiMode == LayerAccentMode.EMBOSS ||
            activeUiMode == LayerAccentMode.SHADOW

        if (!isEditingDetail || !isSupportedOutlineTabMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OUTLINE_TAB_MODES.forEach { mode ->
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
                        modifier = Modifier.width(108.dp)
                    )
                }
            }
        } else {
            val modeTitle = when (activeUiMode) {
                LayerAccentMode.BACKGROUND -> "Background"
                LayerAccentMode.THREE_D -> "3D"
                LayerAccentMode.EMBOSS -> "Emboss"
                LayerAccentMode.SHADOW -> "Shadow & Glow"
                else -> "Outline"
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("outline_detail_controls"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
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
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val isCurrentModeEnabled = currentAccent.isActiveModeEnabled()
                        EffectTogglePill(
                            enabled = isCurrentModeEnabled,
                            tag = "outline_effect_toggle_switch",
                            onToggle = {
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(accent = prev.accent.withActiveModeEnabled(!isCurrentModeEnabled))
                                }
                                onEndTransaction()
                            }
                        )

                        IconButton(
                            onClick = {
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(accent = defaultOutlineTabAccent(activeUiMode))
                                }
                                onEndTransaction()
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("outline_effect_reset_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = "Reset $modeTitle"
                            )
                        }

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
                }

                when (activeUiMode) {
                    LayerAccentMode.OUTLINE -> {
                        SmoothHorizontalSliderRow(
                            label = "Thickness",
                            value = currentAccent.outlineWidth.coerceAtLeast(0f),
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

                        Text(
                            text = "Color",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlineColorSwatchesRow(
                            selectedArgb = currentAccent.accentColorArgb,
                            tagPrefix = "outline_color",
                            onOpenPalette = { activePaletteTarget = OutlinePaletteTarget.ACCENT },
                            onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.FILTER_ACCENT) },
                            onSelectColor = { c ->
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(accent = prev.accent.copy(accentColorArgb = c))
                                }
                                onEndTransaction()
                            }
                        )
                    }

                    LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> {
                        SmoothHorizontalSliderRow(
                            label = "Radius",
                            value = currentAccent.bgCornerRadius.coerceAtLeast(0f),
                            sliderTag = "outline_bg_radius_slider",
                            onValueChange = { r ->
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(
                                        accent = prev.accent.copy(
                                            mode = LayerAccentMode.BACKGROUND,
                                            bgCornerRadius = r.coerceAtLeast(0f),
                                            bgPadding = prev.accent.bgPadding.coerceAtLeast(0f),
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
                                            bgPadding = nextSize.coerceAtLeast(0f),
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

                        Text(
                            text = "Color",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlineColorSwatchesRow(
                            selectedArgb = currentAccent.accentColorArgb,
                            tagPrefix = "outline_color",
                            onOpenPalette = { activePaletteTarget = OutlinePaletteTarget.ACCENT },
                            onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.FILTER_ACCENT) },
                            onSelectColor = { c ->
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(accent = prev.accent.copy(accentColorArgb = c))
                                }
                                onEndTransaction()
                            }
                        )
                    }

                    LayerAccentMode.THREE_D -> {
                        ThreeDControlsSection(
                            accent = currentAccent,
                            onUpdateAccent = { updater ->
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(accent = updater(prev.accent).copy(mode = LayerAccentMode.THREE_D))
                                }
                            },
                            onCommit = onEndTransaction,
                            onOpenPalette = { target -> activePaletteTarget = target },
                            onLaunchEyedropper = onLaunchEyedropper
                        )
                    }

                    LayerAccentMode.EMBOSS -> {
                        EmbossControlsSection(
                            accent = currentAccent,
                            onUpdateAccent = { updater ->
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(accent = updater(prev.accent).copy(mode = LayerAccentMode.EMBOSS))
                                }
                            },
                            onCommit = onEndTransaction,
                            onOpenPalette = { target -> activePaletteTarget = target },
                            onLaunchEyedropper = onLaunchEyedropper
                        )
                    }

                    LayerAccentMode.SHADOW -> {
                        ShadowControlsSection(
                            accent = currentAccent,
                            onUpdateAccent = { updater ->
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(accent = updater(prev.accent).copy(mode = LayerAccentMode.SHADOW))
                                }
                            },
                            onCommit = onEndTransaction,
                            onOpenPalette = { target -> activePaletteTarget = target },
                            onLaunchEyedropper = onLaunchEyedropper
                        )
                    }

                    else -> Unit
                }
            }
        }
    }

    val paletteTarget = activePaletteTarget
    if (paletteTarget != null) {
        val initialSeed = when (paletteTarget) {
            OutlinePaletteTarget.ACCENT -> currentAccent.accentColorArgb
            OutlinePaletteTarget.THREE_D_COLOR_1 -> currentAccent.threeDColorArgb
            OutlinePaletteTarget.THREE_D_COLOR_2 -> currentAccent.threeDGradientEndArgb
            OutlinePaletteTarget.THREE_D_RIM -> currentAccent.threeDRimColorArgb
            OutlinePaletteTarget.EMBOSS_HIGHLIGHT -> currentAccent.embossHighlightColorArgb
            OutlinePaletteTarget.EMBOSS_SHADOW -> currentAccent.embossShadowColorArgb
            OutlinePaletteTarget.SHADOW_COLOR_1 -> currentAccent.shadowColorArgb
            OutlinePaletteTarget.SHADOW_COLOR_2 -> currentAccent.shadowGradientEndArgb
            OutlinePaletteTarget.SHADOW_GLOW_COLOR_1 -> currentAccent.shadowGlowColorArgb
            OutlinePaletteTarget.SHADOW_GLOW_COLOR_2 -> currentAccent.shadowGlowGradientEndArgb
        }
        ColorPalettePickerDialog(
            initialArgb = initialSeed,
            onColorSelected = { chosenArgb ->
                onUpdateEffectStyleTransient { prev ->
                    val nextAccent = when (paletteTarget) {
                        OutlinePaletteTarget.ACCENT -> prev.accent.copy(accentColorArgb = chosenArgb)
                        OutlinePaletteTarget.THREE_D_COLOR_1 -> prev.accent.copy(threeDColorArgb = chosenArgb)
                        OutlinePaletteTarget.THREE_D_COLOR_2 -> prev.accent.copy(threeDGradientEndArgb = chosenArgb)
                        OutlinePaletteTarget.THREE_D_RIM -> prev.accent.copy(threeDRimColorArgb = chosenArgb)
                        OutlinePaletteTarget.EMBOSS_HIGHLIGHT -> prev.accent.copy(embossHighlightColorArgb = chosenArgb)
                        OutlinePaletteTarget.EMBOSS_SHADOW -> prev.accent.copy(embossShadowColorArgb = chosenArgb)
                        OutlinePaletteTarget.SHADOW_COLOR_1 -> prev.accent.copy(shadowColorArgb = chosenArgb)
                        OutlinePaletteTarget.SHADOW_COLOR_2 -> prev.accent.copy(shadowGradientEndArgb = chosenArgb)
                        OutlinePaletteTarget.SHADOW_GLOW_COLOR_1 -> prev.accent.copy(shadowGlowColorArgb = chosenArgb)
                        OutlinePaletteTarget.SHADOW_GLOW_COLOR_2 -> prev.accent.copy(shadowGlowGradientEndArgb = chosenArgb)
                    }
                    prev.copy(accent = nextAccent)
                }
                onEndTransaction()
                activePaletteTarget = null
            },
            onDismiss = { activePaletteTarget = null }
        )
    }
}

@Composable
fun EffectTogglePill(
    enabled: Boolean,
    tag: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = StudioStyleTheme.colors
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (enabled) MinimalistRoyalBlue else if (style.isDark) Color(0xFF232A44) else Color(0xFFE2E8F0)
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (enabled) "ON" else "OFF",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = if (enabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun EmbossControlsSection(
    accent: LayerAccentStyle,
    onUpdateAccent: ((LayerAccentStyle) -> LayerAccentStyle) -> Unit,
    onCommit: () -> Unit,
    onOpenPalette: (OutlinePaletteTarget) -> Unit,
    onLaunchEyedropper: (EyedropperTarget) -> Unit
) {
    // 1. Polarity: Emboss (Raised) vs Deboss (Carved)
    Text(
        text = "Type (Raised / Carved)",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ThreeDPillChip(
            label = "Emboss (Raised)",
            selected = accent.embossPolarity == EmbossPolarity.EMBOSS,
            tag = "outline_emboss_polarity_emboss",
            onClick = {
                onUpdateAccent { it.copy(embossPolarity = EmbossPolarity.EMBOSS) }
                onCommit()
            },
            modifier = Modifier.weight(1f)
        )
        ThreeDPillChip(
            label = "Deboss (Carved)",
            selected = accent.embossPolarity == EmbossPolarity.DEBOSS,
            tag = "outline_emboss_polarity_deboss",
            onClick = {
                onUpdateAccent { it.copy(embossPolarity = EmbossPolarity.DEBOSS) }
                onCommit()
            },
            modifier = Modifier.weight(1f)
        )
    }

    // 2. 4 Emboss Styles
    Text(
        text = "Bevel Style (4 Types)",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        EmbossStyleType.entries.forEach { styleType ->
            val selected = accent.embossStyleType == styleType
            ThreeDPillChip(
                label = styleType.label,
                selected = selected,
                tag = "outline_emboss_style_${styleType.name.lowercase()}",
                onClick = {
                    onUpdateAccent { it.copy(embossStyleType = styleType) }
                    onCommit()
                }
            )
        }
    }

    // 3. Depth
    InfiniteSliderRow(
        label = "Depth",
        value = accent.embossDepth,
        onValueChange = { d -> onUpdateAccent { it.copy(embossDepth = d) } },
        onValueChangeFinished = onCommit,
        minValue = 1f,
        maxValue = null,
        sliderTag = "outline_emboss_depth_slider",
        sensitivityPerFullSwipe = 90f,
        formatValue = { "${it.roundToInt()}" }
    )

    // 4. Angle + quick presets
    InfiniteSliderRow(
        label = "Light Angle",
        value = accent.embossAngleDeg,
        onValueChange = { a -> onUpdateAccent { it.copy(embossAngleDeg = a) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 360f,
        wrapPeriod = 360f,
        sliderTag = "outline_emboss_angle_slider",
        sensitivityPerFullSwipe = 360f,
        formatValue = { "${it.roundToInt()}°" }
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        QUICK_3D_ANGLES.forEach { presetDeg ->
            val selected = abs(accent.embossAngleDeg - presetDeg) < 3f
            ThreeDPillChip(
                label = "${presetDeg.roundToInt()}°",
                selected = selected,
                tag = "outline_emboss_angle_preset_${presetDeg.roundToInt()}",
                onClick = {
                    onUpdateAccent { it.copy(embossAngleDeg = presetDeg) }
                    onCommit()
                }
            )
        }
    }

    // 5. Smoothness
    InfiniteSliderRow(
        label = "Smoothness",
        value = accent.embossSmoothness,
        onValueChange = { s -> onUpdateAccent { it.copy(embossSmoothness = s) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = null,
        sliderTag = "outline_emboss_smoothness_slider",
        sensitivityPerFullSwipe = 40f,
        formatValue = { "${it.roundToInt()}" }
    )

    // 6. Highlight Color & Intensity
    Text(
        text = "Highlight Color",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    OutlineColorSwatchesRow(
        selectedArgb = accent.embossHighlightColorArgb,
        tagPrefix = "outline_emboss_highlight_color",
        onOpenPalette = { onOpenPalette(OutlinePaletteTarget.EMBOSS_HIGHLIGHT) },
        onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.EMBOSS_HIGHLIGHT) },
        onSelectColor = { c ->
            onUpdateAccent { it.copy(embossHighlightColorArgb = c) }
            onCommit()
        }
    )
    InfiniteSliderRow(
        label = "Highlight Intensity",
        value = accent.embossHighlightIntensity,
        onValueChange = { i -> onUpdateAccent { it.copy(embossHighlightIntensity = i) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 1f,
        sliderTag = "outline_emboss_highlight_intensity_slider",
        sensitivityPerFullSwipe = 1f,
        formatValue = { "${(it * 100f).roundToInt()}%" }
    )

    // 7. Shadow Color & Intensity
    Text(
        text = "Shadow Color",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    OutlineColorSwatchesRow(
        selectedArgb = accent.embossShadowColorArgb,
        tagPrefix = "outline_emboss_shadow_color",
        onOpenPalette = { onOpenPalette(OutlinePaletteTarget.EMBOSS_SHADOW) },
        onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.EMBOSS_SHADOW) },
        onSelectColor = { c ->
            onUpdateAccent { it.copy(embossShadowColorArgb = c) }
            onCommit()
        }
    )
    InfiniteSliderRow(
        label = "Shadow Intensity",
        value = accent.embossShadowIntensity,
        onValueChange = { i -> onUpdateAccent { it.copy(embossShadowIntensity = i) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 1f,
        sliderTag = "outline_emboss_shadow_intensity_slider",
        sensitivityPerFullSwipe = 1f,
        formatValue = { "${(it * 100f).roundToInt()}%" }
    )

    // 8. Specular Gloss Sheen
    InfiniteSliderRow(
        label = "Gloss / Specular Sheen",
        value = accent.embossGloss,
        onValueChange = { g -> onUpdateAccent { it.copy(embossGloss = g) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 1f,
        sliderTag = "outline_emboss_gloss_slider",
        sensitivityPerFullSwipe = 1f,
        formatValue = { "${(it * 100f).roundToInt()}%" }
    )
}

@Composable
private fun ShadowControlsSection(
    accent: LayerAccentStyle,
    onUpdateAccent: ((LayerAccentStyle) -> LayerAccentStyle) -> Unit,
    onCommit: () -> Unit,
    onOpenPalette: (OutlinePaletteTarget) -> Unit,
    onLaunchEyedropper: (EyedropperTarget) -> Unit
) {
    val styleColors = StudioStyleTheme.colors

    // 1. 4 Shadow Styles
    Text(
        text = "Shadow Style (4 Types)",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ShadowStyleType.entries.forEach { styleType ->
            val selected = accent.shadowStyleType == styleType
            ThreeDPillChip(
                label = styleType.label,
                selected = selected,
                tag = "outline_shadow_style_${styleType.name.lowercase()}",
                onClick = {
                    onUpdateAccent { it.copy(shadowStyleType = styleType) }
                    onCommit()
                }
            )
        }
    }

    // 2. Depth / Distance
    InfiniteSliderRow(
        label = "Depth / Distance",
        value = accent.shadowDistance,
        onValueChange = { d -> onUpdateAccent { it.copy(shadowDistance = d) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = null,
        sliderTag = "outline_shadow_depth_slider",
        sensitivityPerFullSwipe = 100f,
        formatValue = { "${it.roundToInt()}" }
    )

    // 3. Angle + quick presets
    InfiniteSliderRow(
        label = "Angle",
        value = accent.shadowAngleDeg,
        onValueChange = { a -> onUpdateAccent { it.copy(shadowAngleDeg = a) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 360f,
        wrapPeriod = 360f,
        sliderTag = "outline_shadow_angle_slider",
        sensitivityPerFullSwipe = 360f,
        formatValue = { "${it.roundToInt()}°" }
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        QUICK_3D_ANGLES.forEach { presetDeg ->
            val selected = abs(accent.shadowAngleDeg - presetDeg) < 3f
            ThreeDPillChip(
                label = "${presetDeg.roundToInt()}°",
                selected = selected,
                tag = "outline_shadow_angle_preset_${presetDeg.roundToInt()}",
                onClick = {
                    onUpdateAccent { it.copy(shadowAngleDeg = presetDeg) }
                    onCommit()
                }
            )
        }
    }

    // 4. Blur / Softness
    InfiniteSliderRow(
        label = "Blur / Softness",
        value = accent.shadowBlur,
        onValueChange = { b -> onUpdateAccent { it.copy(shadowBlur = b) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = null,
        sliderTag = "outline_shadow_blur_slider",
        sensitivityPerFullSwipe = 50f,
        formatValue = { "${it.roundToInt()}" }
    )

    // 5. Opacity
    InfiniteSliderRow(
        label = "Opacity",
        value = accent.shadowOpacity,
        onValueChange = { op -> onUpdateAccent { it.copy(shadowOpacity = op) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 1f,
        sliderTag = "outline_shadow_opacity_slider",
        sensitivityPerFullSwipe = 1f,
        formatValue = { "${(it * 100f).roundToInt()}%" }
    )

    // 6. Perspective / Taper (when Long Shadow or Cast Reflection)
    if (accent.shadowStyleType == ShadowStyleType.LONG_SHADOW || accent.shadowStyleType == ShadowStyleType.CAST_REFLECTION) {
        InfiniteSliderRow(
            label = "Perspective Taper",
            value = accent.shadowPerspective,
            onValueChange = { p -> onUpdateAccent { it.copy(shadowPerspective = p) } },
            onValueChangeFinished = onCommit,
            minValue = 0f,
            maxValue = 1f,
            sliderTag = "outline_shadow_perspective_slider",
            sensitivityPerFullSwipe = 1f,
            formatValue = { "${(it * 100f).roundToInt()}%" }
        )
    }

    // 7. Shadow Color (Auto / Solid / 2-Color Gradient)
    Text(
        text = "Shadow Color",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ShadowColorMode.entries.forEach { mode ->
            val selected = accent.shadowColorMode == mode
            ThreeDPillChip(
                label = if (mode == ShadowColorMode.GRADIENT) "2-Color Mix" else mode.label,
                selected = selected,
                tag = "outline_shadow_colormode_${mode.name.lowercase()}",
                onClick = {
                    onUpdateAccent { it.copy(shadowColorMode = mode) }
                    onCommit()
                },
                modifier = Modifier.weight(1f)
            )
        }
    }

    when (accent.shadowColorMode) {
        ShadowColorMode.AUTO -> {
            Text(
                text = "Auto-harmonizes shadow color with your text color.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        ShadowColorMode.SOLID -> {
            OutlineColorSwatchesRow(
                selectedArgb = accent.shadowColorArgb,
                tagPrefix = "outline_shadow_color",
                onOpenPalette = { onOpenPalette(OutlinePaletteTarget.SHADOW_COLOR_1) },
                onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.SHADOW_COLOR_1) },
                onSelectColor = { c ->
                    onUpdateAccent { it.copy(shadowColorArgb = c) }
                    onCommit()
                }
            )
        }
        ShadowColorMode.GRADIENT -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color(accent.shadowColorArgb.toInt()),
                                Color(accent.shadowGradientEndArgb.toInt())
                            )
                        )
                    )
                    .border(1.dp, styleColors.glassBorderSubtle, RoundedCornerShape(999.dp))
                    .testTag("outline_shadow_gradient_preview")
            )
            Text(
                text = "Shadow Color 1",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlineColorSwatchesRow(
                selectedArgb = accent.shadowColorArgb,
                tagPrefix = "outline_shadow_color",
                onOpenPalette = { onOpenPalette(OutlinePaletteTarget.SHADOW_COLOR_1) },
                onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.SHADOW_COLOR_1) },
                onSelectColor = { c ->
                    onUpdateAccent { it.copy(shadowColorArgb = c) }
                    onCommit()
                }
            )
            Text(
                text = "Shadow Color 2 (End)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlineColorSwatchesRow(
                selectedArgb = accent.shadowGradientEndArgb,
                tagPrefix = "outline_shadow_mix_color",
                onOpenPalette = { onOpenPalette(OutlinePaletteTarget.SHADOW_COLOR_2) },
                onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.SHADOW_COLOR_2) },
                onSelectColor = { c ->
                    onUpdateAccent { it.copy(shadowGradientEndArgb = c) }
                    onCommit()
                }
            )
        }
    }

    // 8. Glow section
    Spacer(Modifier.height(4.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Neon Outer Glow",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        EffectTogglePill(
            enabled = accent.shadowGlowEnabled,
            tag = "outline_shadow_glow_toggle_switch",
            onToggle = {
                onUpdateAccent { it.copy(shadowGlowEnabled = !it.shadowGlowEnabled) }
                onCommit()
            }
        )
    }

    if (accent.shadowGlowEnabled) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ShadowColorMode.entries.forEach { mode ->
                val selected = accent.shadowGlowColorMode == mode
                ThreeDPillChip(
                    label = if (mode == ShadowColorMode.GRADIENT) "2-Color Mix" else mode.label,
                    selected = selected,
                    tag = "outline_shadow_glow_colormode_${mode.name.lowercase()}",
                    onClick = {
                        onUpdateAccent { it.copy(shadowGlowColorMode = mode) }
                        onCommit()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        when (accent.shadowGlowColorMode) {
            ShadowColorMode.AUTO -> {
                Text(
                    text = "Auto-harmonizes glow with text color.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ShadowColorMode.SOLID -> {
                OutlineColorSwatchesRow(
                    selectedArgb = accent.shadowGlowColorArgb,
                    tagPrefix = "outline_shadow_glow_color",
                    onOpenPalette = { onOpenPalette(OutlinePaletteTarget.SHADOW_GLOW_COLOR_1) },
                    onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.SHADOW_GLOW_COLOR_1) },
                    onSelectColor = { c ->
                        onUpdateAccent { it.copy(shadowGlowColorArgb = c) }
                        onCommit()
                    }
                )
            }
            ShadowColorMode.GRADIENT -> {
                Text(
                    text = "Glow Mix Color 1",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlineColorSwatchesRow(
                    selectedArgb = accent.shadowGlowColorArgb,
                    tagPrefix = "outline_shadow_glow_color",
                    onOpenPalette = { onOpenPalette(OutlinePaletteTarget.SHADOW_GLOW_COLOR_1) },
                    onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.SHADOW_GLOW_COLOR_1) },
                    onSelectColor = { c ->
                        onUpdateAccent { it.copy(shadowGlowColorArgb = c) }
                        onCommit()
                    }
                )
                Text(
                    text = "Glow Mix Color 2",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlineColorSwatchesRow(
                    selectedArgb = accent.shadowGlowGradientEndArgb,
                    tagPrefix = "outline_shadow_glow_mix_color",
                    onOpenPalette = { onOpenPalette(OutlinePaletteTarget.SHADOW_GLOW_COLOR_2) },
                    onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.SHADOW_GLOW_COLOR_2) },
                    onSelectColor = { c ->
                        onUpdateAccent { it.copy(shadowGlowGradientEndArgb = c) }
                        onCommit()
                    }
                )
            }
        }

        InfiniteSliderRow(
            label = "Glow Size",
            value = accent.shadowGlowSize,
            onValueChange = { sz -> onUpdateAccent { it.copy(shadowGlowSize = sz) } },
            onValueChangeFinished = onCommit,
            minValue = 0f,
            maxValue = null,
            sliderTag = "outline_shadow_glow_size_slider",
            sensitivityPerFullSwipe = 50f,
            formatValue = { "${it.roundToInt()}" }
        )

        InfiniteSliderRow(
            label = "Glow Spread",
            value = accent.shadowGlowSpread,
            onValueChange = { sp -> onUpdateAccent { it.copy(shadowGlowSpread = sp) } },
            onValueChangeFinished = onCommit,
            minValue = 0f,
            maxValue = 100f,
            sliderTag = "outline_shadow_glow_spread_slider",
            sensitivityPerFullSwipe = 100f,
            formatValue = { "${it.roundToInt()}%" }
        )
    }
}

@Composable
private fun ThreeDControlsSection(
    accent: LayerAccentStyle,
    onUpdateAccent: ((LayerAccentStyle) -> LayerAccentStyle) -> Unit,
    onCommit: () -> Unit,
    onOpenPalette: (OutlinePaletteTarget) -> Unit,
    onLaunchEyedropper: (EyedropperTarget) -> Unit
) {
    val styleColors = StudioStyleTheme.colors

    // 1. 3D Shadow Type selector pills
    Text(
        text = "3D Type",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ThreeDStyleType.entries.forEach { styleType ->
            val selected = accent.threeDType == styleType
            ThreeDPillChip(
                label = styleType.label,
                selected = selected,
                tag = "outline_3d_type_${styleType.name.lowercase()}",
                onClick = {
                    onUpdateAccent { it.copy(threeDType = styleType) }
                    onCommit()
                }
            )
        }
    }

    // 2. Depth slider
    InfiniteSliderRow(
        label = "Depth",
        value = accent.threeDDepth,
        onValueChange = { d -> onUpdateAccent { it.copy(threeDDepth = d) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = null,
        sliderTag = "outline_3d_depth_slider",
        sensitivityPerFullSwipe = 100f,
        formatValue = { "${it.roundToInt()}" }
    )

    // 3. Angle slider + quick-direction chips
    InfiniteSliderRow(
        label = "Angle",
        value = accent.threeDAngleDeg,
        onValueChange = { a -> onUpdateAccent { it.copy(threeDAngleDeg = a) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 360f,
        wrapPeriod = 360f,
        sliderTag = "outline_3d_angle_slider",
        sensitivityPerFullSwipe = 360f,
        formatValue = { "${it.roundToInt()}°" }
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        QUICK_3D_ANGLES.forEach { presetDeg ->
            val selected = abs(accent.threeDAngleDeg - presetDeg) < 2f
            ThreeDPillChip(
                label = "${presetDeg.roundToInt()}°",
                selected = selected,
                tag = "outline_3d_angle_preset_${presetDeg.roundToInt()}",
                onClick = {
                    onUpdateAccent { it.copy(threeDAngleDeg = presetDeg) }
                    onCommit()
                }
            )
        }
    }

    // 4. Darken slider
    InfiniteSliderRow(
        label = "Darken",
        value = accent.threeDDarken,
        onValueChange = { dk -> onUpdateAccent { it.copy(threeDDarken = dk) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 1f,
        sliderTag = "outline_3d_darken_slider",
        sensitivityPerFullSwipe = 1f,
        formatValue = { "${(it * 100f).roundToInt()}%" }
    )

    // 5. Color Mode selector (Auto / Solid Color / Gradient 2-Color Mixing)
    Text(
        text = "Shadow Color",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ThreeDColorMode.entries.forEach { mode ->
            val selected = accent.threeDColorMode == mode
            ThreeDPillChip(
                label = if (mode == ThreeDColorMode.GRADIENT) "2-Color Mix" else mode.label,
                selected = selected,
                tag = "outline_3d_color_mode_${mode.name.lowercase()}",
                onClick = {
                    onUpdateAccent { it.copy(threeDColorMode = mode) }
                    onCommit()
                },
                modifier = Modifier.weight(1f)
            )
        }
    }

    when (accent.threeDColorMode) {
        ThreeDColorMode.AUTO -> {
            Text(
                text = "Auto-darkens your text color smoothly across the 3D depth.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        ThreeDColorMode.SOLID -> {
            OutlineColorSwatchesRow(
                selectedArgb = accent.threeDColorArgb,
                tagPrefix = "outline_color",
                onOpenPalette = { onOpenPalette(OutlinePaletteTarget.THREE_D_COLOR_1) },
                onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.OUTLINE_3D_COLOR) },
                onSelectColor = { c ->
                    onUpdateAccent { it.copy(threeDColorArgb = c) }
                    onCommit()
                }
            )
        }
        ThreeDColorMode.GRADIENT -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color(accent.threeDColorArgb.toInt()),
                                Color(accent.threeDGradientEndArgb.toInt())
                            )
                        )
                    )
                    .border(1.dp, styleColors.glassBorderSubtle, RoundedCornerShape(999.dp))
                    .testTag("outline_3d_gradient_preview")
            )
            Text(
                text = "Mix Color 1 (Front)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlineColorSwatchesRow(
                selectedArgb = accent.threeDColorArgb,
                tagPrefix = "outline_color",
                onOpenPalette = { onOpenPalette(OutlinePaletteTarget.THREE_D_COLOR_1) },
                onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.OUTLINE_3D_COLOR) },
                onSelectColor = { c ->
                    onUpdateAccent { it.copy(threeDColorArgb = c) }
                    onCommit()
                }
            )
            Text(
                text = "Mix Color 2 (Back)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlineColorSwatchesRow(
                selectedArgb = accent.threeDGradientEndArgb,
                tagPrefix = "outline_3d_mix_color",
                onOpenPalette = { onOpenPalette(OutlinePaletteTarget.THREE_D_COLOR_2) },
                onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.OUTLINE_3D_GRADIENT_END) },
                onSelectColor = { c ->
                    onUpdateAccent { it.copy(threeDGradientEndArgb = c) }
                    onCommit()
                }
            )
        }
    }

    // 6. Perspective Taper, Opacity, Softness/Blur, Edge Rim Stroke
    if (accent.threeDType == ThreeDStyleType.PERSPECTIVE) {
        InfiniteSliderRow(
            label = "Perspective Taper",
            value = accent.threeDPerspective,
            onValueChange = { p -> onUpdateAccent { it.copy(threeDPerspective = p) } },
            onValueChangeFinished = onCommit,
            minValue = 0f,
            maxValue = 1f,
            sliderTag = "outline_3d_perspective_slider",
            sensitivityPerFullSwipe = 1f,
            formatValue = { "${(it * 100f).roundToInt()}%" }
        )
    }

    InfiniteSliderRow(
        label = "Opacity",
        value = accent.threeDOpacity,
        onValueChange = { op -> onUpdateAccent { it.copy(threeDOpacity = op) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 1f,
        sliderTag = "outline_3d_opacity_slider",
        sensitivityPerFullSwipe = 1f,
        formatValue = { "${(it * 100f).roundToInt()}%" }
    )

    InfiniteSliderRow(
        label = "Softness",
        value = accent.threeDBlur,
        onValueChange = { b -> onUpdateAccent { it.copy(threeDBlur = b) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = null,
        sliderTag = "outline_3d_blur_slider",
        sensitivityPerFullSwipe = 36f,
        formatValue = { "${it.roundToInt()}" }
    )

    InfiniteSliderRow(
        label = "Edge Rim",
        value = accent.threeDRimWidth,
        onValueChange = { rw -> onUpdateAccent { it.copy(threeDRimWidth = rw) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = null,
        sliderTag = "outline_3d_rim_slider",
        sensitivityPerFullSwipe = 15f,
        formatValue = { "${it.roundToInt()}" }
    )

    if (accent.threeDRimWidth > 0.2f) {
        Text(
            text = "Rim Color",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlineColorSwatchesRow(
            selectedArgb = accent.threeDRimColorArgb,
            tagPrefix = "outline_3d_rim_color",
            onOpenPalette = { onOpenPalette(OutlinePaletteTarget.THREE_D_RIM) },
            onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.OUTLINE_3D_RIM) },
            onSelectColor = { c ->
                onUpdateAccent { it.copy(threeDRimColorArgb = c) }
                onCommit()
            }
        )
    }

    OutlinedButton(
        onClick = {
            onUpdateAccent { defaultOutlineTabAccent(LayerAccentMode.THREE_D) }
            onCommit()
        },
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag("outline_3d_reset_button")
    ) {
        Icon(
            imageVector = Icons.Rounded.RestartAlt,
            contentDescription = "Reset 3D",
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text("Reset 3D", fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ThreeDPillChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = StudioStyleTheme.colors
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .then(
                if (selected) {
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(MinimalistRoyalBlue)
                } else {
                    Modifier.neumorphicRecessed(
                        cornerRadius = 999.dp,
                        surfaceOverride = style.neuRecessed
                    )
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun defaultOutlineTabAccent(mode: LayerAccentMode): LayerAccentStyle {
    return when (mode) {
        LayerAccentMode.OUTLINE -> LayerAccentStyle(
            mode = LayerAccentMode.OUTLINE,
            outlineWidth = 0f,
            accentColorArgb = 0xFF000000L,
            accentOpacity = 1f,
            outlineEnabled = true
        )
        LayerAccentMode.BACKGROUND -> LayerAccentStyle(
            mode = LayerAccentMode.BACKGROUND,
            accentColorArgb = 0xFF000000L,
            accentOpacity = 1f,
            bgCornerRadius = DEFAULT_OUTLINE_BG_CORNER,
            bgPadding = DEFAULT_OUTLINE_BG_SIZE,
            bgPaddingLeft = null,
            bgPaddingRight = null,
            bgPaddingTop = null,
            bgPaddingBottom = null,
            bgEnabled = true
        )
        LayerAccentMode.THREE_D -> LayerAccentStyle(
            mode = LayerAccentMode.THREE_D,
            threeDType = ThreeDStyleType.EXTRUDE,
            threeDColorMode = ThreeDColorMode.SOLID,
            threeDDepth = 20f,
            threeDAngleDeg = 52f,
            threeDDarken = 0.25f,
            threeDColorArgb = 0xFF1A1A1AL,
            threeDGradientEndArgb = 0xFF0A3D91L,
            threeDOpacity = 1f,
            threeDBlur = 0f,
            threeDPerspective = 0.40f,
            threeDRimWidth = 0f,
            threeDRimColorArgb = 0xFF000000L,
            threeDEnabled = true
        )
        LayerAccentMode.EMBOSS -> LayerAccentStyle(
            mode = LayerAccentMode.EMBOSS,
            embossStyleType = EmbossStyleType.SOFT_BEVEL,
            embossPolarity = EmbossPolarity.EMBOSS,
            embossAngleDeg = 135f,
            embossDepth = 24f,
            embossSmoothness = 4f,
            embossHighlightColorArgb = 0xFFFFFFFFL,
            embossHighlightIntensity = 0.85f,
            embossShadowColorArgb = 0xFF000000L,
            embossShadowIntensity = 0.85f,
            embossGloss = 0.5f,
            embossContrast = 0.75f,
            embossEnabled = true
        )
        LayerAccentMode.SHADOW -> LayerAccentStyle(
            mode = LayerAccentMode.SHADOW,
            shadowStyleType = ShadowStyleType.DROP_SHADOW,
            shadowColorMode = ShadowColorMode.AUTO,
            shadowDistance = 14f,
            shadowAngleDeg = 135f,
            shadowBlur = 10f,
            shadowOpacity = 0.85f,
            shadowColorArgb = 0xFF000000L,
            shadowGradientEndArgb = 0xFF00D4B4L,
            shadowGlowEnabled = false,
            shadowGlowColorMode = ShadowColorMode.AUTO,
            shadowGlowColorArgb = 0xFF00E5FFL,
            shadowGlowGradientEndArgb = 0xFF7C4DFFL,
            shadowGlowSize = 16f,
            shadowGlowSpread = 20f,
            shadowPerspective = 0.4f,
            shadowEnabled = true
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
    val clampedSize = value.coerceAtLeast(0f)
    val isAtDefault = abs(clampedSize - DEFAULT_OUTLINE_BG_SIZE) < 0.5f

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
                    text = "${clampedSize.roundToInt()}",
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
        InfiniteSlider(
            value = clampedSize,
            onValueChange = { next ->
                onValueChange(next.coerceAtLeast(0f))
            },
            onValueChangeFinished = onCommit,
            minValue = 0f,
            maxValue = null,
            sliderTag = "outline_bg_size_slider",
            sensitivityPerFullSwipe = 110f,
            showOffAtMin = true
        )
    }
}

@Composable
private fun SmoothHorizontalSliderRow(
    label: String,
    value: Float,
    defaultMaxRange: Float = 60f,
    sessionKey: String = "",
    sliderTag: String,
    onValueChange: (Float) -> Unit,
    onCommit: () -> Unit
) {
    val safeVal = value.coerceAtLeast(0f)
    InfiniteSliderRow(
        label = label,
        value = safeVal,
        onValueChange = { onValueChange(it.coerceAtLeast(0f)) },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = null,
        sliderTag = sliderTag,
        sensitivityPerFullSwipe = 100f,
        formatValue = { "${it.roundToInt()}" }
    )
}

@Composable
private fun OutlineColorSwatchesRow(
    selectedArgb: Long,
    tagPrefix: String,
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
                .testTag("${tagPrefix}_eyedropper"),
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
                .testTag("${tagPrefix}_palette"),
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
                        .testTag("${tagPrefix}_swatch_$idx")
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
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .semantics { contentDescription = mode.label }
            .testTag("outline_mode_card_${mode.name.lowercase()}"),
        contentAlignment = Alignment.Center
    ) {
        when (mode) {
            LayerAccentMode.OUTLINE -> {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "Outline",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black,
                        maxLines = 1,
                        style = MaterialTheme.typography.titleMedium.copy(
                            drawStyle = Stroke(width = 6f, join = StrokeJoin.Round)
                        )
                    )
                    Text(
                        text = "Outline",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }
            LayerAccentMode.BACKGROUND -> {
                val textMeasurer = rememberTextMeasurer()
                val labelStyle = TextStyle(
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF14161A),
                    textAlign = TextAlign.Center
                )
                val topMeasured = remember(textMeasurer) {
                    textMeasurer.measure("ok", style = labelStyle)
                }
                val botMeasured = remember(textMeasurer) {
                    textMeasurer.measure("sir please", style = labelStyle)
                }
                Box(contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f
                        val padX = 7.dp.toPx()
                        val padY = 3.5.dp.toPx()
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
                            pathEffect = android.graphics.CornerPathEffect(5.dp.toPx())
                        }
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawPath(unionPath, pillPaint)
                        }
                    }
                    Text(
                        text = "ok\nsir please",
                        style = labelStyle,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
            }
            LayerAccentMode.THREE_D -> {
                Box(contentAlignment = Alignment.Center) {
                    for (step in 5 downTo 1) {
                        Text(
                            text = "3D",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF0A0D14),
                            modifier = Modifier.offset(
                                x = (step * 0.8f).dp,
                                y = (step * 0.8f).dp
                            )
                        )
                    }
                    Text(
                        text = "3D",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFFFF6D1F)
                    )
                }
            }
            LayerAccentMode.EMBOSS -> {
                Box(contentAlignment = Alignment.Center) {
                    // Beveled shadow offset
                    Text(
                        text = "EMBOSS",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        color = Color(0xFF050812),
                        modifier = Modifier.offset(x = 1.dp, y = 1.dp)
                    )
                    // Beveled highlight offset
                    Text(
                        text = "EMBOSS",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.offset(x = (-1).dp, y = (-1).dp)
                    )
                    // Face
                    Text(
                        text = "EMBOSS",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        color = Color(0xFFD93829)
                    )
                }
            }
            LayerAccentMode.SHADOW -> {
                Box(contentAlignment = Alignment.Center) {
                    // Neon Cyan Glow Halo
                    Text(
                        text = "SHADOW",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        color = Color(0xFF00E5FF).copy(alpha = 0.65f),
                        style = MaterialTheme.typography.titleMedium.copy(
                            drawStyle = Stroke(width = 8f, join = StrokeJoin.Round)
                        )
                    )
                    // Core text
                    Text(
                        text = "SHADOW",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White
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
