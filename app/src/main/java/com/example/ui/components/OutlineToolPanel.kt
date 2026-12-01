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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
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
import com.example.model.EmbossStyleType
import com.example.model.GlowStyleType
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
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val DEFAULT_OUTLINE_BG_SIZE = 12f
private const val DEFAULT_OUTLINE_BG_CORNER = 14f

private val OUTLINE_TOP_ROW_MODES = listOf(
    LayerAccentMode.OUTLINE,
    LayerAccentMode.BACKGROUND,
    LayerAccentMode.THREE_D
)

private val QUICK_ANGLE_PRESETS = listOf(45f, 90f, 135f, 225f, 315f)

private enum class OutlinePaletteTarget {
    ACCENT,
    THREE_D_COLOR_1,
    THREE_D_COLOR_2,
    THREE_D_RIM,
    EMBOSS_HIGHLIGHT,
    EMBOSS_SHADOW,
    SHADOW_COLOR_1,
    SHADOW_COLOR_2,
    GLOW_COLOR_1,
    GLOW_COLOR_2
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
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val isSupportedOutlineTabMode = activeUiMode == LayerAccentMode.OUTLINE ||
            activeUiMode == LayerAccentMode.BACKGROUND ||
            activeUiMode == LayerAccentMode.THREE_D ||
            activeUiMode == LayerAccentMode.EMBOSS ||
            activeUiMode == LayerAccentMode.SHADOW ||
            activeUiMode == LayerAccentMode.GLOW

        if (!isEditingDetail || !isSupportedOutlineTabMode) {
            // Top Row: Outline, Background, 3D
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OUTLINE_TOP_ROW_MODES.forEach { mode ->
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

            // Vertically stacked 3 rows below: Emboss, Shadow, Glow (matching reference design)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. Emboss Stacked Row
                val embossSelected = activeUiMode == LayerAccentMode.EMBOSS
                val embossActive = embossSelected && currentAccent.embossEnabled
                StackedEffectTabCard(
                    title = "Emboss",
                    subtitle = "Raised 3D effect",
                    selected = embossSelected,
                    enabled = embossActive,
                    cardTag = "outline_stacked_tab_emboss",
                    toggleTag = "outline_stacked_emboss_toggle",
                    onToggle = {
                        onUpdateEffectStyleTransient { prev ->
                            val nextAccent = if (prev.accent.mode == LayerAccentMode.EMBOSS) {
                                prev.accent.copy(embossEnabled = !prev.accent.embossEnabled)
                            } else {
                                defaultOutlineTabAccent(LayerAccentMode.EMBOSS).copy(embossEnabled = true)
                            }
                            prev.copy(accent = nextAccent)
                        }
                        onEndTransaction()
                    },
                    onOpenDetail = {
                        if (!embossSelected) {
                            onUpdateEffectStyleTransient { prev ->
                                prev.copy(accent = defaultOutlineTabAccent(LayerAccentMode.EMBOSS))
                            }
                            onEndTransaction()
                        }
                        isEditingDetail = true
                    },
                    presetsContent = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            EmbossStyleType.entries.forEach { styleType ->
                                val presetSelected = embossSelected && currentAccent.embossStyleType == styleType
                                VisualAaPresetCard(
                                    label = styleType.label,
                                    selected = presetSelected,
                                    tag = "outline_landing_emboss_${styleType.name.lowercase()}",
                                    previewType = PresetAaKind.Emboss(styleType),
                                    onClick = {
                                        onUpdateEffectStyleTransient { prev ->
                                            val base = if (prev.accent.mode == LayerAccentMode.EMBOSS) {
                                                prev.accent
                                            } else {
                                                defaultOutlineTabAccent(LayerAccentMode.EMBOSS)
                                            }
                                            prev.copy(
                                                accent = base.copy(
                                                    mode = LayerAccentMode.EMBOSS,
                                                    embossEnabled = true,
                                                    embossStyleType = styleType
                                                )
                                            )
                                        }
                                        onEndTransaction()
                                        isEditingDetail = true
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    },
                    footerContent = {
                        StackedCardMetricsRow(
                            metrics = listOf(
                                MetricItem("Depth", "${currentAccent.embossDepth.roundToInt()}%"),
                                MetricItem("Angle", "${currentAccent.embossAngleDeg.roundToInt()}°", angleDeg = currentAccent.embossAngleDeg)
                            ),
                            colorLabel = "Light Color",
                            colorArgb = currentAccent.embossHighlightColorArgb,
                            gradientEndArgb = if (currentAccent.embossColorMode == ShadowColorMode.GRADIENT) currentAccent.embossShadowColorArgb else null
                        )
                    }
                )

                // 2. Shadow Stacked Row
                val shadowSelected = activeUiMode == LayerAccentMode.SHADOW
                val shadowActive = shadowSelected && currentAccent.shadowEnabled
                StackedEffectTabCard(
                    title = "Shadow",
                    subtitle = "Add realistic shadow",
                    selected = shadowSelected,
                    enabled = shadowActive,
                    cardTag = "outline_stacked_tab_shadow",
                    toggleTag = "outline_stacked_shadow_toggle",
                    onToggle = {
                        onUpdateEffectStyleTransient { prev ->
                            val nextAccent = if (prev.accent.mode == LayerAccentMode.SHADOW) {
                                prev.accent.copy(shadowEnabled = !prev.accent.shadowEnabled)
                            } else {
                                defaultOutlineTabAccent(LayerAccentMode.SHADOW).copy(shadowEnabled = true)
                            }
                            prev.copy(accent = nextAccent)
                        }
                        onEndTransaction()
                    },
                    onOpenDetail = {
                        if (!shadowSelected) {
                            onUpdateEffectStyleTransient { prev ->
                                prev.copy(accent = defaultOutlineTabAccent(LayerAccentMode.SHADOW))
                            }
                            onEndTransaction()
                        }
                        isEditingDetail = true
                    },
                    presetsContent = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ShadowStyleType.entries.forEach { styleType ->
                                val presetSelected = shadowSelected && currentAccent.shadowStyleType == styleType
                                VisualAaPresetCard(
                                    label = styleType.label,
                                    selected = presetSelected,
                                    tag = "outline_landing_shadow_${styleType.name.lowercase()}",
                                    previewType = PresetAaKind.Shadow(styleType),
                                    onClick = {
                                        onUpdateEffectStyleTransient { prev ->
                                            val base = if (prev.accent.mode == LayerAccentMode.SHADOW) {
                                                prev.accent
                                            } else {
                                                defaultOutlineTabAccent(LayerAccentMode.SHADOW)
                                            }
                                            prev.copy(
                                                accent = base.copy(
                                                    mode = LayerAccentMode.SHADOW,
                                                    shadowEnabled = true,
                                                    shadowStyleType = styleType
                                                )
                                            )
                                        }
                                        onEndTransaction()
                                        isEditingDetail = true
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    },
                    footerContent = {
                        StackedCardMetricsRow(
                            metrics = listOf(
                                MetricItem("Depth", "${currentAccent.shadowDistance.roundToInt()}%"),
                                MetricItem("Angle", "${currentAccent.shadowAngleDeg.roundToInt()}°", angleDeg = currentAccent.shadowAngleDeg),
                                MetricItem("Blur", "${currentAccent.shadowBlur.roundToInt()}")
                            ),
                            colorLabel = "Color",
                            colorArgb = currentAccent.shadowColorArgb,
                            gradientEndArgb = if (currentAccent.shadowColorMode == ShadowColorMode.GRADIENT) currentAccent.shadowGradientEndArgb else null
                        )
                    }
                )

                // 3. Glow Stacked Row
                val glowSelected = activeUiMode == LayerAccentMode.GLOW
                val glowActive = glowSelected && currentAccent.glowTabEnabled
                StackedEffectTabCard(
                    title = "Glow",
                    subtitle = "Add glowing effect",
                    selected = glowSelected,
                    enabled = glowActive,
                    cardTag = "outline_stacked_tab_glow",
                    toggleTag = "outline_stacked_glow_toggle",
                    onToggle = {
                        onUpdateEffectStyleTransient { prev ->
                            val nextAccent = if (prev.accent.mode == LayerAccentMode.GLOW) {
                                prev.accent.copy(glowTabEnabled = !prev.accent.glowTabEnabled)
                            } else {
                                defaultOutlineTabAccent(LayerAccentMode.GLOW).copy(glowTabEnabled = true)
                            }
                            prev.copy(accent = nextAccent)
                        }
                        onEndTransaction()
                    },
                    onOpenDetail = {
                        if (!glowSelected) {
                            onUpdateEffectStyleTransient { prev ->
                                prev.copy(accent = defaultOutlineTabAccent(LayerAccentMode.GLOW))
                            }
                            onEndTransaction()
                        }
                        isEditingDetail = true
                    },
                    presetsContent = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            GlowStyleType.entries.forEach { styleType ->
                                val presetSelected = glowSelected && currentAccent.glowStyleType == styleType
                                VisualAaPresetCard(
                                    label = styleType.label,
                                    selected = presetSelected,
                                    tag = "outline_landing_glow_${styleType.name.lowercase()}",
                                    previewType = PresetAaKind.Glow(styleType),
                                    onClick = {
                                        onUpdateEffectStyleTransient { prev ->
                                            val base = if (prev.accent.mode == LayerAccentMode.GLOW) {
                                                prev.accent
                                            } else {
                                                defaultOutlineTabAccent(LayerAccentMode.GLOW)
                                            }
                                            prev.copy(
                                                accent = base.copy(
                                                    mode = LayerAccentMode.GLOW,
                                                    glowTabEnabled = true,
                                                    glowStyleType = styleType
                                                )
                                            )
                                        }
                                        onEndTransaction()
                                        isEditingDetail = true
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    },
                    footerContent = {
                        StackedCardMetricsRow(
                            metrics = listOf(
                                MetricItem("Intensity", "${currentAccent.glowTabIntensity.roundToInt()}%"),
                                MetricItem("Blur", "${currentAccent.glowTabBlur.roundToInt()}")
                            ),
                            colorLabel = "Color",
                            colorArgb = currentAccent.glowTabColorArgb,
                            gradientEndArgb = if (currentAccent.glowTabColorMode == ShadowColorMode.GRADIENT) currentAccent.glowTabGradientEndArgb else null,
                            rainbowWhenAuto = currentAccent.glowTabColorMode == ShadowColorMode.AUTO
                        )
                    }
                )
            }
        } else {
            val modeTitle = when (activeUiMode) {
                LayerAccentMode.BACKGROUND -> "Background"
                LayerAccentMode.THREE_D -> "3D"
                LayerAccentMode.EMBOSS -> "Emboss"
                LayerAccentMode.SHADOW -> "Shadow"
                LayerAccentMode.GLOW -> "Glow"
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

                    LayerAccentMode.GLOW -> {
                        GlowControlsSection(
                            accent = currentAccent,
                            onUpdateAccent = { updater ->
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(accent = updater(prev.accent).copy(mode = LayerAccentMode.GLOW))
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
            OutlinePaletteTarget.GLOW_COLOR_1 -> currentAccent.glowTabColorArgb
            OutlinePaletteTarget.GLOW_COLOR_2 -> currentAccent.glowTabGradientEndArgb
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
                        OutlinePaletteTarget.GLOW_COLOR_1 -> prev.accent.copy(glowTabColorArgb = chosenArgb)
                        OutlinePaletteTarget.GLOW_COLOR_2 -> prev.accent.copy(glowTabGradientEndArgb = chosenArgb)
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

private sealed class PresetAaKind {
    data class Emboss(val style: EmbossStyleType) : PresetAaKind()
    data class Shadow(val style: ShadowStyleType) : PresetAaKind()
    data class Glow(val style: GlowStyleType) : PresetAaKind()
}

private data class MetricItem(
    val label: String,
    val value: String,
    val angleDeg: Float? = null
)

@Composable
private fun StackedEffectTabCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    cardTag: String,
    toggleTag: String,
    onToggle: () -> Unit,
    onOpenDetail: () -> Unit,
    presetsContent: @Composable () -> Unit,
    footerContent: @Composable () -> Unit
) {
    val style = StudioStyleTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicRaised(
                cornerRadius = 18.dp,
                surfaceOverride = style.neuSurface,
                selectedBorderColor = if (selected) MinimalistRoyalBlue else null,
                borderWidth = if (selected) 1.75.dp else 1.dp
            )
            .clickable(onClick = onOpenDetail)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(cardTag),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(
                            if (enabled) MinimalistRoyalBlue else style.neuRecessed
                        )
                        .border(
                            width = 1.2.dp,
                            color = if (enabled) MinimalistRoyalBlue else style.glassBorderSubtle,
                            shape = CircleShape
                        )
                        .clickable(onClick = onToggle)
                        .semantics { contentDescription = "Toggle $title" }
                        .testTag(toggleTag),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = if (enabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.size(16.dp)
                    )
                }

                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Customize $title",
                    tint = if (selected) MinimalistRoyalBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        presetsContent()

        footerContent()
    }
}

@Composable
private fun StackedCardMetricsRow(
    metrics: List<MetricItem>,
    colorLabel: String,
    colorArgb: Long,
    gradientEndArgb: Long? = null,
    rainbowWhenAuto: Boolean = false
) {
    val style = StudioStyleTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicRecessed(cornerRadius = 12.dp, surfaceOverride = style.neuRecessed)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        metrics.forEach { metric ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = metric.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                if (metric.angleDeg != null) {
                    val angleRad = Math.toRadians(metric.angleDeg.toDouble())
                    Canvas(modifier = Modifier.size(14.dp)) {
                        drawCircle(
                            color = MinimalistRoyalBlue.copy(alpha = 0.25f),
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                        val r = size.minDimension * 0.36f
                        val c = Offset(size.width * 0.5f, size.height * 0.5f)
                        drawLine(
                            color = MinimalistRoyalBlue,
                            start = c,
                            end = Offset(
                                c.x + (cos(angleRad) * r).toFloat(),
                                c.y + (sin(angleRad) * r).toFloat()
                            ),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
                Text(
                    text = metric.value,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = colorLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .then(
                        when {
                            rainbowWhenAuto -> Modifier.background(
                                Brush.sweepGradient(
                                    listOf(Color(0xFF1E6BFF), Color(0xFF00E5FF), Color(0xFF7C4DFF), Color(0xFF1E6BFF))
                                )
                            )
                            gradientEndArgb != null -> Modifier.background(
                                Brush.horizontalGradient(
                                    listOf(Color(colorArgb.toInt()), Color(gradientEndArgb.toInt()))
                                )
                            )
                            else -> Modifier.background(Color(colorArgb.toInt()))
                        }
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.8f), CircleShape)
            )
        }
    }
}

@Composable
private fun VisualAaPresetCard(
    label: String,
    selected: Boolean,
    tag: String,
    previewType: PresetAaKind,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = StudioStyleTheme.colors
    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .neumorphicRaised(
                cornerRadius = 12.dp,
                surfaceOverride = if (style.isDark) Color(0xFF1B2340) else Color(0xFFF3F6FC),
                selectedBorderColor = if (selected) MinimalistRoyalBlue else null,
                borderWidth = if (selected) 1.75.dp else 1.dp
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .semantics { contentDescription = label }
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier.height(34.dp),
            contentAlignment = Alignment.Center
        ) {
            when (previewType) {
                is PresetAaKind.Emboss -> EmbossAaPreview(previewType.style, style.isDark)
                is PresetAaKind.Shadow -> ShadowAaPreview(previewType.style, style.isDark)
                is PresetAaKind.Glow -> GlowAaPreview(previewType.style)
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) MinimalistRoyalBlue else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun EmbossAaPreview(styleType: EmbossStyleType, isDark: Boolean) {
    val faceColor = if (isDark) Color(0xFFD5DDF0) else Color(0xFFE6ECF7)
    val highColor = Color.White.copy(alpha = 0.92f)
    val darkColor = Color(0xFF1C2338).copy(alpha = 0.72f)
    Box(contentAlignment = Alignment.Center) {
        when (styleType) {
            EmbossStyleType.OUTER_EMBOSS -> {
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = darkColor, modifier = Modifier.offset(1.5.dp, 1.5.dp))
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = highColor, modifier = Modifier.offset((-1.2).dp, (-1.2).dp))
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = faceColor)
            }
            EmbossStyleType.INNER_EMBOSS -> {
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = highColor, modifier = Modifier.offset(0.9.dp, 0.9.dp))
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = darkColor, modifier = Modifier.offset((-0.8).dp, (-0.8).dp))
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = faceColor.copy(alpha = 0.9f))
            }
            EmbossStyleType.OUTER_DEBOSS -> {
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = highColor, modifier = Modifier.offset(1.5.dp, 1.5.dp))
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = darkColor, modifier = Modifier.offset((-1.3).dp, (-1.3).dp))
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = if (isDark) Color(0xFF8C97B5) else Color(0xFFB3BED6))
            }
            EmbossStyleType.INNER_DEBOSS -> {
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = darkColor, modifier = Modifier.offset((-1.1).dp, (-1.1).dp))
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = highColor, modifier = Modifier.offset(1.dp, 1.dp))
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = if (isDark) Color(0xFF7D88A6) else Color(0xFFA7B3CC))
            }
        }
    }
}

@Composable
private fun ShadowAaPreview(styleType: ShadowStyleType, isDark: Boolean) {
    val faceColor = if (isDark) Color.White else Color(0xFF21293E)
    val shadowCol = Color(0xFF0A1020)
    Box(contentAlignment = Alignment.Center) {
        when (styleType) {
            ShadowStyleType.DROP_SHADOW -> {
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = shadowCol.copy(alpha = 0.55f), modifier = Modifier.offset(2.2.dp, 2.2.dp))
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = faceColor)
            }
            ShadowStyleType.LONG_SHADOW -> {
                for (i in 5 downTo 1) {
                    Text(
                        text = "Aa",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = shadowCol.copy(alpha = 0.24f - i * 0.03f),
                        modifier = Modifier.offset((i * 1.1f).dp, (i * 1.1f).dp)
                    )
                }
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = faceColor)
            }
            ShadowStyleType.PERSPECTIVE -> {
                Text(
                    text = "Aa",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = shadowCol.copy(alpha = 0.48f),
                    modifier = Modifier.offset(3.dp, 4.dp)
                )
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = faceColor)
            }
            ShadowStyleType.SOFT_SHADOW -> {
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = shadowCol.copy(alpha = 0.28f), modifier = Modifier.offset(1.5.dp, 2.5.dp))
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = shadowCol.copy(alpha = 0.16f), modifier = Modifier.offset(2.5.dp, 3.5.dp))
                Text("Aa", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = faceColor)
            }
        }
    }
}

@Composable
private fun GlowAaPreview(styleType: GlowStyleType) {
    val glowColor = when (styleType) {
        GlowStyleType.OUTER_GLOW -> Color(0xFF1E6BFF)
        GlowStyleType.INNER_GLOW -> Color(0xFF00B0FF)
        GlowStyleType.SOFT_GLOW -> Color(0xFF53A7FF)
        GlowStyleType.NEON_GLOW -> Color(0xFF00E5FF)
    }
    val strokeW = when (styleType) {
        GlowStyleType.OUTER_GLOW -> 8f
        GlowStyleType.INNER_GLOW -> 4.5f
        GlowStyleType.SOFT_GLOW -> 10f
        GlowStyleType.NEON_GLOW -> 11f
    }
    Box(contentAlignment = Alignment.Center) {
        Text(
            text = "Aa",
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            color = glowColor.copy(alpha = if (styleType == GlowStyleType.SOFT_GLOW) 0.55f else 0.85f),
            style = MaterialTheme.typography.titleMedium.copy(
                drawStyle = Stroke(width = strokeW, join = StrokeJoin.Round)
            )
        )
        Text(
            text = "Aa",
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (styleType == GlowStyleType.INNER_GLOW) Color(0xFFBCE8FF) else Color.White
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

/**
 * Shared 3D-style 3-pill Color selector (`Auto` | `Color` | `2-Color Mix`) + swatches + gradient bar,
 * used across Emboss, Shadow, and Glow tabs.
 */
@Composable
private fun ThreeDStyleColorModeSection(
    title: String,
    colorMode: ShadowColorMode,
    primaryArgb: Long,
    secondaryArgb: Long,
    autoHint: String,
    color1Label: String,
    color2Label: String,
    tagPrefix: String,
    eyedropperTarget1: EyedropperTarget,
    eyedropperTarget2: EyedropperTarget,
    paletteTarget1: OutlinePaletteTarget,
    paletteTarget2: OutlinePaletteTarget,
    onSelectColorMode: (ShadowColorMode) -> Unit,
    onSelectPrimaryColor: (Long) -> Unit,
    onSelectSecondaryColor: (Long) -> Unit,
    onOpenPalette: (OutlinePaletteTarget) -> Unit,
    onLaunchEyedropper: (EyedropperTarget) -> Unit
) {
    val styleColors = StudioStyleTheme.colors
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ShadowColorMode.entries.forEach { mode ->
            val selected = colorMode == mode
            ThreeDPillChip(
                label = if (mode == ShadowColorMode.GRADIENT) "2-Color Mix" else mode.label,
                selected = selected,
                tag = "${tagPrefix}_colormode_${mode.name.lowercase()}",
                onClick = { onSelectColorMode(mode) },
                modifier = Modifier.weight(1f)
            )
        }
    }

    when (colorMode) {
        ShadowColorMode.AUTO -> {
            Text(
                text = autoHint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        ShadowColorMode.SOLID -> {
            OutlineColorSwatchesRow(
                selectedArgb = primaryArgb,
                tagPrefix = "${tagPrefix}_color",
                onOpenPalette = { onOpenPalette(paletteTarget1) },
                onLaunchEyedropper = { onLaunchEyedropper(eyedropperTarget1) },
                onSelectColor = onSelectPrimaryColor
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
                                Color(primaryArgb.toInt()),
                                Color(secondaryArgb.toInt())
                            )
                        )
                    )
                    .border(1.dp, styleColors.glassBorderSubtle, RoundedCornerShape(999.dp))
                    .testTag("${tagPrefix}_gradient_preview")
            )
            Text(
                text = color1Label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlineColorSwatchesRow(
                selectedArgb = primaryArgb,
                tagPrefix = "${tagPrefix}_color",
                onOpenPalette = { onOpenPalette(paletteTarget1) },
                onLaunchEyedropper = { onLaunchEyedropper(eyedropperTarget1) },
                onSelectColor = onSelectPrimaryColor
            )
            Text(
                text = color2Label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlineColorSwatchesRow(
                selectedArgb = secondaryArgb,
                tagPrefix = "${tagPrefix}_mix_color",
                onOpenPalette = { onOpenPalette(paletteTarget2) },
                onLaunchEyedropper = { onLaunchEyedropper(eyedropperTarget2) },
                onSelectColor = onSelectSecondaryColor
            )
        }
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
    // 1. 4 Visual Emboss / Deboss Presets
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        EmbossStyleType.entries.forEach { styleType ->
            val selected = accent.embossStyleType == styleType
            VisualAaPresetCard(
                label = styleType.label,
                selected = selected,
                tag = "outline_emboss_style_${styleType.name.lowercase()}",
                previewType = PresetAaKind.Emboss(styleType),
                onClick = {
                    onUpdateAccent { it.copy(embossStyleType = styleType) }
                    onCommit()
                },
                modifier = Modifier.weight(1f)
            )
        }
    }

    // 2. Depth (%)
    InfiniteSliderRow(
        label = "Depth",
        value = accent.embossDepth,
        onValueChange = { d -> onUpdateAccent { it.copy(embossDepth = d) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = null,
        sliderTag = "outline_emboss_depth_slider",
        sensitivityPerFullSwipe = 100f,
        formatValue = { "${it.roundToInt()}%" }
    )

    // 3. Angle + quick presets
    InfiniteSliderRow(
        label = "Angle",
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
        QUICK_ANGLE_PRESETS.forEach { presetDeg ->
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

    // 4. Smoothness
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

    // 5. Light Color (Auto / Color / 2-Color Mix)
    ThreeDStyleColorModeSection(
        title = "Light Color",
        colorMode = accent.embossColorMode,
        primaryArgb = accent.embossHighlightColorArgb,
        secondaryArgb = accent.embossShadowColorArgb,
        autoHint = "Auto-balances highlight and shadow bevel contrast.",
        color1Label = "Highlight Color",
        color2Label = "Shadow Color",
        tagPrefix = "outline_emboss",
        eyedropperTarget1 = EyedropperTarget.EMBOSS_HIGHLIGHT,
        eyedropperTarget2 = EyedropperTarget.EMBOSS_SHADOW,
        paletteTarget1 = OutlinePaletteTarget.EMBOSS_HIGHLIGHT,
        paletteTarget2 = OutlinePaletteTarget.EMBOSS_SHADOW,
        onSelectColorMode = { mode ->
            onUpdateAccent { it.copy(embossColorMode = mode) }
            onCommit()
        },
        onSelectPrimaryColor = { c ->
            onUpdateAccent { it.copy(embossHighlightColorArgb = c) }
            onCommit()
        },
        onSelectSecondaryColor = { c ->
            onUpdateAccent { it.copy(embossShadowColorArgb = c) }
            onCommit()
        },
        onOpenPalette = onOpenPalette,
        onLaunchEyedropper = onLaunchEyedropper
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
}

@Composable
private fun ShadowControlsSection(
    accent: LayerAccentStyle,
    onUpdateAccent: ((LayerAccentStyle) -> LayerAccentStyle) -> Unit,
    onCommit: () -> Unit,
    onOpenPalette: (OutlinePaletteTarget) -> Unit,
    onLaunchEyedropper: (EyedropperTarget) -> Unit
) {
    // 1. 4 Visual Shadow Presets
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ShadowStyleType.entries.forEach { styleType ->
            val selected = accent.shadowStyleType == styleType
            VisualAaPresetCard(
                label = styleType.label,
                selected = selected,
                tag = "outline_shadow_style_${styleType.name.lowercase()}",
                previewType = PresetAaKind.Shadow(styleType),
                onClick = {
                    onUpdateAccent { it.copy(shadowStyleType = styleType) }
                    onCommit()
                },
                modifier = Modifier.weight(1f)
            )
        }
    }

    // 2. Depth (%)
    InfiniteSliderRow(
        label = "Depth",
        value = accent.shadowDistance,
        onValueChange = { d -> onUpdateAccent { it.copy(shadowDistance = d) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = null,
        sliderTag = "outline_shadow_depth_slider",
        sensitivityPerFullSwipe = 120f,
        formatValue = { "${it.roundToInt()}%" }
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
        QUICK_ANGLE_PRESETS.forEach { presetDeg ->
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

    // 4. Blur
    InfiniteSliderRow(
        label = "Blur",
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

    // 6. Color (Auto / Color / 2-Color Mix)
    ThreeDStyleColorModeSection(
        title = "Color",
        colorMode = accent.shadowColorMode,
        primaryArgb = accent.shadowColorArgb,
        secondaryArgb = accent.shadowGradientEndArgb,
        autoHint = "Auto-harmonizes shadow color with your text color.",
        color1Label = "Color 1 (Start)",
        color2Label = "Color 2 (End)",
        tagPrefix = "outline_shadow",
        eyedropperTarget1 = EyedropperTarget.SHADOW_COLOR_1,
        eyedropperTarget2 = EyedropperTarget.SHADOW_COLOR_2,
        paletteTarget1 = OutlinePaletteTarget.SHADOW_COLOR_1,
        paletteTarget2 = OutlinePaletteTarget.SHADOW_COLOR_2,
        onSelectColorMode = { mode ->
            onUpdateAccent { it.copy(shadowColorMode = mode) }
            onCommit()
        },
        onSelectPrimaryColor = { c ->
            onUpdateAccent { it.copy(shadowColorArgb = c) }
            onCommit()
        },
        onSelectSecondaryColor = { c ->
            onUpdateAccent { it.copy(shadowGradientEndArgb = c) }
            onCommit()
        },
        onOpenPalette = onOpenPalette,
        onLaunchEyedropper = onLaunchEyedropper
    )
}

@Composable
private fun GlowControlsSection(
    accent: LayerAccentStyle,
    onUpdateAccent: ((LayerAccentStyle) -> LayerAccentStyle) -> Unit,
    onCommit: () -> Unit,
    onOpenPalette: (OutlinePaletteTarget) -> Unit,
    onLaunchEyedropper: (EyedropperTarget) -> Unit
) {
    // 1. 4 Visual Glow Presets
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        GlowStyleType.entries.forEach { styleType ->
            val selected = accent.glowStyleType == styleType
            VisualAaPresetCard(
                label = styleType.label,
                selected = selected,
                tag = "outline_glow_style_${styleType.name.lowercase()}",
                previewType = PresetAaKind.Glow(styleType),
                onClick = {
                    onUpdateAccent { it.copy(glowStyleType = styleType) }
                    onCommit()
                },
                modifier = Modifier.weight(1f)
            )
        }
    }

    // 2. Intensity (%)
    InfiniteSliderRow(
        label = "Intensity",
        value = accent.glowTabIntensity,
        onValueChange = { intensity -> onUpdateAccent { it.copy(glowTabIntensity = intensity) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = null,
        sliderTag = "outline_glow_intensity_slider",
        sensitivityPerFullSwipe = 120f,
        formatValue = { "${it.roundToInt()}%" }
    )

    // 3. Blur
    InfiniteSliderRow(
        label = "Blur",
        value = accent.glowTabBlur,
        onValueChange = { b -> onUpdateAccent { it.copy(glowTabBlur = b) } },
        onValueChangeFinished = onCommit,
        minValue = 1f,
        maxValue = null,
        sliderTag = "outline_glow_blur_slider",
        sensitivityPerFullSwipe = 60f,
        formatValue = { "${it.roundToInt()}" }
    )

    // 4. Color (Auto / Color / 2-Color Mix)
    ThreeDStyleColorModeSection(
        title = "Color",
        colorMode = accent.glowTabColorMode,
        primaryArgb = accent.glowTabColorArgb,
        secondaryArgb = accent.glowTabGradientEndArgb,
        autoHint = "Auto-harmonizes glow with your text color.",
        color1Label = "Glow Color 1",
        color2Label = "Glow Color 2",
        tagPrefix = "outline_glow",
        eyedropperTarget1 = EyedropperTarget.GLOW_COLOR_1,
        eyedropperTarget2 = EyedropperTarget.GLOW_COLOR_2,
        paletteTarget1 = OutlinePaletteTarget.GLOW_COLOR_1,
        paletteTarget2 = OutlinePaletteTarget.GLOW_COLOR_2,
        onSelectColorMode = { mode ->
            onUpdateAccent { it.copy(glowTabColorMode = mode) }
            onCommit()
        },
        onSelectPrimaryColor = { c ->
            onUpdateAccent { it.copy(glowTabColorArgb = c) }
            onCommit()
        },
        onSelectSecondaryColor = { c ->
            onUpdateAccent { it.copy(glowTabGradientEndArgb = c) }
            onCommit()
        },
        onOpenPalette = onOpenPalette,
        onLaunchEyedropper = onLaunchEyedropper
    )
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
        QUICK_ANGLE_PRESETS.forEach { presetDeg ->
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
            embossStyleType = EmbossStyleType.OUTER_EMBOSS,
            embossColorMode = ShadowColorMode.SOLID,
            embossAngleDeg = 135f,
            embossDepth = 60f,
            embossSmoothness = 4f,
            embossHighlightColorArgb = 0xFFFFFFFFL,
            embossHighlightIntensity = 0.85f,
            embossShadowColorArgb = 0xFF000000L,
            embossShadowIntensity = 0.78f,
            embossEnabled = true
        )
        LayerAccentMode.SHADOW -> LayerAccentStyle(
            mode = LayerAccentMode.SHADOW,
            shadowStyleType = ShadowStyleType.DROP_SHADOW,
            shadowColorMode = ShadowColorMode.SOLID,
            shadowDistance = 70f,
            shadowAngleDeg = 135f,
            shadowBlur = 12f,
            shadowOpacity = 0.85f,
            shadowColorArgb = 0xFF000000L,
            shadowGradientEndArgb = 0xFF00D4B4L,
            shadowEnabled = true
        )
        LayerAccentMode.GLOW -> LayerAccentStyle(
            mode = LayerAccentMode.GLOW,
            glowStyleType = GlowStyleType.OUTER_GLOW,
            glowTabColorMode = ShadowColorMode.SOLID,
            glowTabColorArgb = 0xFF1E6BFFL,
            glowTabGradientEndArgb = 0xFF00E5FFL,
            glowTabIntensity = 70f,
            glowTabBlur = 18f,
            glowTabEnabled = true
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
