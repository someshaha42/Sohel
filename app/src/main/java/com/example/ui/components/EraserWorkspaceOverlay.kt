package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.InvertColors
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.eraser.EraserEngine
import com.example.eraser.EraserMode
import com.example.eraser.EraserToolState
import kotlin.math.min
import kotlin.math.roundToInt

private val EraserDarkBg = Color(0xFF101114)
private val EraserCheckerDark = Color(0xFF1A1B1F)
private val EraserCheckerLight = Color(0xFF282A30)
private val EraserAccentPink = Color(0xFFE03FE8)
private val EraserCardSelected = Color(0xFF2E3038)

@Composable
fun EraserWorkspaceOverlay(
    state: EraserToolState,
    targetBitmap: Bitmap?,
    maskBitmap: Bitmap?,
    onSizeChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onHardnessChange: (Float) -> Unit,
    onSelectMode: (EraserMode) -> Unit,
    onInvert: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    onStrokeStart: (maskX: Float, maskY: Float, maskRadiusPx: Float) -> Unit,
    onStrokeMove: (maskX: Float, maskY: Float, maskRadiusPx: Float) -> Unit,
    onStrokeEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    var lastTouchCanvasPos by remember(state.layerId) { mutableStateOf<Offset?>(null) }
    var isAdjustingSlider by remember { mutableStateOf(false) }

    val liveState by rememberUpdatedState(state)
    val liveTargetBmp by rememberUpdatedState(targetBitmap)
    val liveMaskBmp by rememberUpdatedState(maskBitmap)
    val liveOnStart by rememberUpdatedState(onStrokeStart)
    val liveOnMove by rememberUpdatedState(onStrokeMove)
    val liveOnEnd by rememberUpdatedState(onStrokeEnd)

    // Reusable masked preview buffer updated whenever mask revision changes
    val maskedPreviewBuffer = remember(targetBitmap?.width, targetBitmap?.height) {
        val tw = targetBitmap?.width ?: 1
        val th = targetBitmap?.height ?: 1
        Bitmap.createBitmap(tw.coerceAtLeast(1), th.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    }

    val compositedReady = remember(targetBitmap, maskBitmap, state.previewRevision) {
        val tgt = targetBitmap
        val msk = maskBitmap
        if (tgt != null && !tgt.isRecycled && !maskedPreviewBuffer.isRecycled) {
            val c = AndroidCanvas(maskedPreviewBuffer)
            c.drawColor(android.graphics.Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            c.drawBitmap(tgt, 0f, 0f, null)
            if (msk != null && !msk.isRecycled) {
                val p = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                }
                c.drawBitmap(
                    msk,
                    null,
                    android.graphics.RectF(0f, 0f, maskedPreviewBuffer.width.toFloat(), maskedPreviewBuffer.height.toFloat()),
                    p
                )
            }
            true
        } else {
            false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(EraserDarkBg)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                }
            }
            .testTag("eraser_workspace_overlay")
    ) {
        // Top Action Bar: X | Undo Redo | Checkmark
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(EraserDarkBg)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onCancel,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("eraser_cancel_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cancel Eraser",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onUndo,
                    enabled = state.canUndo,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("eraser_undo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = "Undo Erase",
                        tint = if (state.canUndo) Color.White else Color.White.copy(alpha = 0.35f),
                        modifier = Modifier.size(24.dp)
                    )
                }
                IconButton(
                    onClick = onRedo,
                    enabled = state.canRedo,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("eraser_redo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Redo,
                        contentDescription = "Redo Erase",
                        tint = if (state.canRedo) Color.White else Color.White.copy(alpha = 0.35f),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            IconButton(
                onClick = onDone,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("eraser_done_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Apply Eraser",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        // Center Dark Checkerboard Canvas — completely unrestricted touch area (NO area/dimension lock)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .background(EraserCheckerDark)
                .testTag("eraser_canvas_area")
        ) {
            val canvasW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val canvasH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val canvasMinDim = min(canvasW, canvasH)

            val bmpW = (targetBitmap?.width ?: 400).coerceAtLeast(1).toFloat()
            val bmpH = (targetBitmap?.height ?: 400).coerceAtLeast(1).toFloat()
            val nomBmpW = bmpW / EraserEngine.MASK_PAD_RATIO
            val nomBmpH = bmpH / EraserEngine.MASK_PAD_RATIO
            // Fit nominal un-padded object cleanly (~72% of canvas), letting 2.4x padded edges reach across screen
            val displayScale = min(
                (canvasW * 0.72f) / nomBmpW.coerceAtLeast(1f),
                (canvasH * 0.72f) / nomBmpH.coerceAtLeast(1f)
            ).coerceAtLeast(0.05f)
            val dispW = bmpW * displayScale
            val dispH = bmpH * displayScale
            val dispLeft = (canvasW - dispW) * 0.5f
            val dispTop = (canvasH - dispH) * 0.5f

            fun mapScreenToMask(pos: Offset): Pair<Float, Float> {
                val msk = liveMaskBmp
                val mw = (msk?.width ?: bmpW.toInt()).toFloat()
                val mh = (msk?.height ?: bmpH.toInt()).toFloat()
                val centerX = canvasW * 0.5f
                val centerY = canvasH * 0.5f
                var dx = pos.x - centerX
                var dy = pos.y - centerY
                if (liveState.flipHorizontal) dx = -dx
                if (liveState.flipVertical) dy = -dy
                val mx = (dx / dispW + 0.5f) * mw
                val my = (dy / dispH + 0.5f) * mh
                return mx to my
            }

            fun maskRadiusPx(): Float {
                val msk = liveMaskBmp
                val mw = (msk?.width ?: bmpW.toInt()).toFloat()
                val screenDiameter = EraserEngine.computeScreenBrushDiameterPx(liveState.sizePx, canvasMinDim)
                return ((screenDiameter * 0.5f) / dispW.coerceAtLeast(1f)) * mw
            }

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(state.layerId, canvasW, canvasH, dispW, dispH) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            isAdjustingSlider = false
                            lastTouchCanvasPos = down.position
                            val radiusMask = maskRadiusPx()
                            val (mx0, my0) = mapScreenToMask(down.position)
                            liveOnStart(mx0, my0, radiusMask)
                            down.consume()

                            try {
                                while (true) {
                                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                    val active = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                    if (active == null || !active.pressed) {
                                        liveOnEnd()
                                        break
                                    }
                                    lastTouchCanvasPos = active.position
                                    val (mx, my) = mapScreenToMask(active.position)
                                    liveOnMove(mx, my, maskRadiusPx())
                                    active.consume()
                                }
                            } catch (t: Throwable) {
                                liveOnEnd()
                                throw t
                            }
                        }
                    }
            ) {
                // 1. Dark Transparency Checkerboard
                val tilePx = 15.dp.toPx()
                val cols = (size.width / tilePx).toInt() + 1
                val rows = (size.height / tilePx).toInt() + 1
                for (r in 0..rows) {
                    for (c in 0..cols) {
                        if ((r + c) % 2 == 1) {
                            drawRect(
                                color = EraserCheckerLight,
                                topLeft = Offset(c * tilePx, r * tilePx),
                                size = Size(tilePx, tilePx)
                            )
                        }
                    }
                }

                // 2. Masked Target Layer Snapshot (respecting horizontal/vertical flips)
                val rev = state.previewRevision
                if (rev >= 0 && compositedReady && !maskedPreviewBuffer.isRecycled) {
                    drawIntoCanvas { canvas ->
                        val nc = canvas.nativeCanvas
                        nc.save()
                        nc.translate(size.width * 0.5f, size.height * 0.5f)
                        nc.scale(
                            if (state.flipHorizontal) -1f else 1f,
                            if (state.flipVertical) -1f else 1f
                        )
                        val dst = android.graphics.RectF(
                            -dispW * 0.5f,
                            -dispH * 0.5f,
                            dispW * 0.5f,
                            dispH * 0.5f
                        )
                        nc.drawBitmap(maskedPreviewBuffer, null, dst, null)
                        nc.restore()
                    }
                }
            }

            // 3. Dynamic Brush Size/Opacity/Hardness Preview Circle:
            // Shown ONLY while adjusting sliders (never permanently visible during erasing)
            if (isAdjustingSlider) {
                val previewCenter = lastTouchCanvasPos ?: Offset(canvasW * 0.5f, canvasH * 0.5f)
                val previewDiameterPx = EraserEngine.computeScreenBrushDiameterPx(state.sizePx, canvasMinDim)
                val previewRadiusPx = (previewDiameterPx * 0.5f).coerceAtLeast(3f)
                val opacityNorm = (state.opacityPct.coerceIn(1f, 100f) / 100f)
                val hardnessNorm = (state.hardnessPct.coerceIn(0f, 100f) / 100f * 0.94f).coerceIn(0.02f, 0.94f)
                val fillTint = if (state.mode == EraserMode.RESTORE) {
                    Color(0xFF38BDF8)
                } else {
                    Color.White
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("eraser_brush_preview_circle")
                ) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to fillTint.copy(alpha = (opacityNorm * 0.55f).coerceIn(0.08f, 0.65f)),
                            hardnessNorm to fillTint.copy(alpha = (opacityNorm * 0.48f).coerceIn(0.06f, 0.58f)),
                            1.0f to Color.Transparent,
                            center = previewCenter,
                            radius = previewRadiusPx
                        ),
                        radius = previewRadiusPx,
                        center = previewCenter
                    )
                    // Outer dual-contrast circle ring so size is crisp on dark OR white pixels
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.55f),
                        radius = previewRadiusPx,
                        center = previewCenter,
                        style = Stroke(width = 3.dp.toPx())
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.95f),
                        radius = previewRadiusPx,
                        center = previewCenter,
                        style = Stroke(width = 1.6.dp.toPx())
                    )
                }
            }
        }

        // Bottom Controls Area: Size / Opacity / Hardness sliders + Restore / Erase / Invert bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(EraserDarkBg)
                .navigationBarsPadding()
                .padding(top = 10.dp, bottom = 8.dp)
        ) {
            EraserSliderRow(
                label = "Size",
                value = state.sizePx,
                valueRange = 1f..150f,
                sliderTag = "eraser_size_slider",
                valueTag = "eraser_size_value",
                onAdjustingChanged = { adjusting -> isAdjustingSlider = adjusting },
                onValueChange = onSizeChange
            )
            EraserSliderRow(
                label = "Opacity",
                value = state.opacityPct,
                valueRange = 1f..100f,
                sliderTag = "eraser_opacity_slider",
                valueTag = "eraser_opacity_value",
                onAdjustingChanged = { adjusting -> isAdjustingSlider = adjusting },
                onValueChange = onOpacityChange
            )
            EraserSliderRow(
                label = "Hardness",
                value = state.hardnessPct,
                valueRange = 0f..100f,
                sliderTag = "eraser_hardness_slider",
                valueTag = "eraser_hardness_value",
                onAdjustingChanged = { adjusting -> isAdjustingSlider = adjusting },
                onValueChange = onHardnessChange
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                EraserBottomActionItem(
                    label = "Restore",
                    selected = state.mode == EraserMode.RESTORE,
                    tag = "eraser_mode_restore",
                    onClick = {
                        isAdjustingSlider = false
                        onSelectMode(EraserMode.RESTORE)
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Brush,
                        contentDescription = "Restore Mode",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }

                EraserBottomActionItem(
                    label = "Erase",
                    selected = state.mode == EraserMode.ERASE,
                    tag = "eraser_mode_erase",
                    onClick = {
                        isAdjustingSlider = false
                        onSelectMode(EraserMode.ERASE)
                    }
                ) {
                    EraserCleanGlyph(
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }

                EraserBottomActionItem(
                    label = "Invert",
                    selected = false,
                    tag = "eraser_invert_button",
                    onClick = {
                        isAdjustingSlider = false
                        onInvert()
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.InvertColors,
                        contentDescription = "Invert Mask",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EraserSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    sliderTag: String,
    valueTag: String,
    onAdjustingChanged: (Boolean) -> Unit,
    onValueChange: (Float) -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isDragged by interactionSource.collectIsDraggedAsState()

    LaunchedEffect(isPressed, isDragged) {
        if (isPressed || isDragged) {
            onAdjustingChanged(true)
        } else {
            onAdjustingChanged(false)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Slider(
                value = value.coerceIn(valueRange.start, valueRange.endInclusive),
                onValueChange = { next ->
                    onAdjustingChanged(true)
                    onValueChange(next)
                },
                onValueChangeFinished = {
                    onAdjustingChanged(false)
                },
                valueRange = valueRange,
                interactionSource = interactionSource,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = EraserAccentPink,
                    inactiveTrackColor = Color(0xFF4A4B52)
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .testTag(sliderTag)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = value.roundToInt().toString(),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .width(34.dp)
                    .testTag(valueTag)
            )
        }
    }
}

@Composable
private fun EraserBottomActionItem(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) EraserCardSelected else Color.Transparent,
        modifier = Modifier
            .defaultMinSize(minWidth = 76.dp, minHeight = 52.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            icon()
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = label,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun EraserCleanGlyph(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val body = Path().apply {
            moveTo(w * 0.44f, h * 0.14f)
            lineTo(w * 0.86f, h * 0.44f)
            lineTo(w * 0.48f, h * 0.86f)
            lineTo(w * 0.14f, h * 0.60f)
            close()
        }
        drawPath(path = body, color = tint, style = Stroke(width = w * 0.08f))
        drawLine(
            color = tint,
            start = Offset(w * 0.28f, h * 0.44f),
            end = Offset(w * 0.65f, h * 0.68f),
            strokeWidth = w * 0.07f
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.48f, h * 0.86f),
            end = Offset(w * 0.88f, h * 0.86f),
            strokeWidth = w * 0.08f
        )
    }
}
