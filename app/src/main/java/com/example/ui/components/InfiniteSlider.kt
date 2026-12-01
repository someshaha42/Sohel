package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.neumorphicRecessed
import kotlin.math.abs
import kotlin.math.tanh

/**
 * Pure Kotlin + Jetpack Compose Infinite Slider Controller (Glassmorphism + Neumorphic + Minimalist).
 *
 * Behavior:
 * - Thumb rests at the exact horizontal center by default.
 * - No dead stops: the internal conveyor scale & thumb deflection flow seamlessly in both directions.
 * - Dragging left smoothly lowers the value down to [minValue] (represented as OFF when [showOffAtMin] is true),
 *   while the conveyor motion continues fluidly past zero without feeling jammed.
 * - Dragging right continuously increases the value with NO upper limit when [maxValue] is null,
 *   or wraps seamlessly when [wrapPeriod] is provided (e.g. 360f for angles).
 * - Releasing springs the thumb smoothly back to the middle resting position.
 */
@Composable
fun InfiniteSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit = {},
    minValue: Float = 0f,
    maxValue: Float? = null,
    wrapPeriod: Float? = null,
    sensitivityPerFullSwipe: Float = 100f,
    showOffAtMin: Boolean = true,
    enabled: Boolean = true,
    accessibilityLabel: String = "Infinite slider",
    label: String = "",
    sliderTag: String? = null,
    formattedValue: String = "",
    modifier: Modifier = Modifier
) {
    val resolvedAccessibilityLabel = if (accessibilityLabel != "Infinite slider") {
        accessibilityLabel
    } else {
        label.ifBlank { "Infinite slider" }
    }
    val style = StudioStyleTheme.colors
    val density = LocalDensity.current
    val swipeRefPx = with(density) { 240.dp.toPx().coerceAtLeast(120f) }

    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestSensitivity by rememberUpdatedState(sensitivityPerFullSwipe)
    val latestMin by rememberUpdatedState(minValue)
    val latestMax by rememberUpdatedState(maxValue)
    val latestWrap by rememberUpdatedState(wrapPeriod)

    var isDragging by remember { mutableStateOf(false) }
    var conveyorPhasePx by remember { mutableFloatStateOf(0f) }
    var targetThumbDeflectionPx by remember { mutableFloatStateOf(0f) }

    val animatedDeflectionPx by animateFloatAsState(
        targetValue = if (isDragging) targetThumbDeflectionPx else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "infinite_slider_thumb_return"
    )

    val isOff = showOffAtMin && value <= minValue + 0.0005f
    val normalizedFill = when {
        wrapPeriod != null && wrapPeriod > 0f -> ((value - minValue) % wrapPeriod + wrapPeriod) % wrapPeriod / wrapPeriod
        maxValue != null && maxValue > minValue -> ((value - minValue) / (maxValue - minValue)).coerceIn(0f, 1f)
        else -> (1f - kotlin.math.exp(-abs(value - minValue) / sensitivityPerFullSwipe.coerceAtLeast(1f))).coerceIn(0f, 1f)
    }

    val trackBg = if (style.isDark) {
        Color(0xFF141B34).copy(alpha = 0.85f)
    } else {
        Color(0xFFE7EEF9).copy(alpha = 0.92f)
    }
    val accentBlue = MinimalistRoyalBlue
    val accentCyan = StudioTeal
    val thumbFill = if (style.isDark) Color(0xFF283562) else Color.White

    Box(
        modifier = modifier
            .let { if (sliderTag != null) it.testTag(sliderTag) else it }
            .fillMaxWidth()
            .height(40.dp)
            .minimumInteractiveComponentSize()
            .semantics {
                contentDescription = resolvedAccessibilityLabel
                stateDescription = when {
                    formattedValue.isNotEmpty() -> formattedValue
                    isOff -> "OFF"
                    else -> String.format(java.util.Locale.US, "%.2f", value)
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                var runningVal = latestValue
                var rawCumulativeDx = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        runningVal = latestValue
                        rawCumulativeDx = 0f
                    },
                    onDragEnd = {
                        isDragging = false
                        targetThumbDeflectionPx = 0f
                        latestOnFinished()
                    },
                    onDragCancel = {
                        isDragging = false
                        targetThumbDeflectionPx = 0f
                        latestOnFinished()
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        conveyorPhasePx += dragAmount
                        rawCumulativeDx += dragAmount
                        val maxTravel = (size.width * 0.35f).coerceAtLeast(24f)
                        targetThumbDeflectionPx = maxTravel * tanh(rawCumulativeDx / (maxTravel * 1.15f))

                        val deltaVal = (dragAmount / swipeRefPx) * latestSensitivity
                        val wrap = latestWrap
                        val nextVal = when {
                            wrap != null && wrap > 0f -> {
                                val raw = runningVal + deltaVal
                                val shifted = ((raw - latestMin) % wrap + wrap) % wrap
                                latestMin + shifted
                            }
                            latestMax != null -> {
                                (runningVal + deltaVal).coerceIn(latestMin, latestMax!!)
                            }
                            else -> {
                                (runningVal + deltaVal).coerceAtLeast(latestMin)
                            }
                        }
                        runningVal = nextVal
                        latestOnValueChange(nextVal)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        // Glassmorphic + Neumorphic recessed capsule groove with infinite conveyor ticks
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .neumorphicRecessed(cornerRadius = 999.dp, surfaceOverride = trackBg)
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            style.glassBorderHighlight,
                            style.glassBorderSubtle
                        )
                    ),
                    shape = RoundedCornerShape(999.dp)
                )
                .clip(RoundedCornerShape(999.dp))
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(24.dp)) {
                val w = size.width
                val h = size.height
                val cy = h * 0.5f
                val midX = w * 0.5f

                // Left ("OFF" zone) to Center-Right subtle glassmorphic glow fill
                val glowWidth = (midX + (w * 0.44f) * normalizedFill).coerceIn(midX * 0.25f, w)
                val activeBrush = if (isOff) {
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Gray.copy(alpha = 0.20f),
                            Color.Gray.copy(alpha = 0.08f)
                        ),
                        startX = 0f,
                        endX = midX
                    )
                } else {
                    Brush.horizontalGradient(
                        colors = listOf(
                            accentBlue.copy(alpha = 0.24f),
                            accentCyan.copy(alpha = 0.52f),
                            accentBlue.copy(alpha = 0.72f)
                        ),
                        startX = midX * 0.25f,
                        endX = glowWidth
                    )
                }
                drawRoundRect(
                    brush = activeBrush,
                    topLeft = Offset(0f, 1.dp.toPx()),
                    size = Size(glowWidth, h - 2.dp.toPx()),
                    cornerRadius = CornerRadius(h * 0.5f, h * 0.5f)
                )

                // Infinite conveyor micro-ticks (scroll infinitely in drag direction without endpoints)
                val spacing = 14.dp.toPx().coerceAtLeast(8f)
                val phase = ((conveyorPhasePx % spacing) + spacing) % spacing
                var x = phase
                while (x < w) {
                    val edgeFade = (1f - abs(x - midX) / (w * 0.52f)).coerceIn(0.15f, 1f)
                    val tickAlpha = (if (isOff) 0.16f else 0.34f) * edgeFade
                    val tickH = 4.dp.toPx()
                    drawLine(
                        color = if (style.isDark) Color.White.copy(alpha = tickAlpha) else accentBlue.copy(alpha = tickAlpha),
                        start = Offset(x, cy - tickH),
                        end = Offset(x, cy + tickH),
                        strokeWidth = 1.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    x += spacing
                }

                // Default Middle resting marker notch
                drawLine(
                    color = style.glassBorderHighlight,
                    start = Offset(midX, 3.dp.toPx()),
                    end = Offset(midX, h - 3.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // Soft Neumorphic + Glassmorphic Thumb (default center + elastic infinite deflection)
                val thumbX = (midX + animatedDeflectionPx).coerceIn(14.dp.toPx(), w - 14.dp.toPx())
                val thumbR = 10.5.dp.toPx()

                // Neumorphic soft drop shadow
                drawCircle(
                    color = style.neuShadow.copy(alpha = 0.55f),
                    radius = thumbR + 1.5.dp.toPx(),
                    center = Offset(thumbX + 1.5.dp.toPx(), cy + 2.dp.toPx())
                )
                // Top-left neumorphic highlight halo
                drawCircle(
                    color = style.neuHighlight.copy(alpha = 0.55f),
                    radius = thumbR + 1.dp.toPx(),
                    center = Offset(thumbX - 1.dp.toPx(), cy - 1.dp.toPx())
                )
                // Thumb body
                drawCircle(
                    color = thumbFill,
                    radius = thumbR,
                    center = Offset(thumbX, cy)
                )
                // Glowing core ring (dimmer left/OFF, radiant blue/cyan right/active)
                drawCircle(
                    color = if (isOff) Color.Gray.copy(alpha = 0.65f) else accentBlue,
                    radius = thumbR * 0.48f,
                    center = Offset(thumbX, cy)
                )
                // Glass specular rim
                drawCircle(
                    color = style.glassBorderHighlight,
                    radius = thumbR,
                    center = Offset(thumbX, cy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2.dp.toPx())
                )
            }

            // Left "OFF" indicator badge inside track when showOffAtMin
            if (showOffAtMin) {
                Text(
                    text = "OFF",
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isOff) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 8.dp)
                )
            }

            // Right "∞" indicator badge when unlimited upper increase is enabled
            if (maxValue == null && wrapPeriod == null) {
                Text(
                    text = "∞",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (!isOff) accentCyan else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 8.dp)
                )
            }
        }
    }
}

/**
 * Convenience labeled row wrapper for [InfiniteSlider].
 */
@Composable
fun InfiniteSliderRow(
    label: String,
    valueText: String = "",
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit = {},
    minValue: Float = 0f,
    maxValue: Float? = null,
    wrapPeriod: Float? = null,
    sensitivityPerFullSwipe: Float = 100f,
    showOffAtMin: Boolean = true,
    enabled: Boolean = true,
    sliderTag: String,
    formatValue: ((Float) -> String)? = null,
    trailingHeaderContent: (@Composable () -> Unit)? = null
) {
    val resolvedValueText = formatValue?.invoke(value) ?: valueText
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (showOffAtMin && value <= minValue + 0.0005f) "OFF ($resolvedValueText)" else resolvedValueText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                trailingHeaderContent?.invoke()
            }
        }
        InfiniteSlider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            minValue = minValue,
            maxValue = maxValue,
            wrapPeriod = wrapPeriod,
            sensitivityPerFullSwipe = sensitivityPerFullSwipe,
            showOffAtMin = showOffAtMin,
            enabled = enabled,
            accessibilityLabel = label,
            formattedValue = resolvedValueText,
            modifier = Modifier.testTag(sliderTag)
        )
    }
}
