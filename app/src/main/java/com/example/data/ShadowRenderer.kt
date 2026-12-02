package com.example.data

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.example.model.ShadowColorMode
import com.example.model.ShadowStyleType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Unified Shadow renderer supporting 5 distinct shadow types:
 * 1. Cast Shadow (perspective floor/ground projection)
 * 2. Flat Long Shadow (crisp geometric long poster shadow)
 * 3. Soft Long Shadow (gradually fading & blurred long shadow)
 * 4. 3D Extruded Shadow (thick raised 3D block depth + contact shadow)
 * 5. Classic Drop Shadow (soft offset drop shadow)
 *
 * All 5 styles share 6 controls: Direction, Distance, Blur, Opacity, Spread, Color.
 */
object ShadowRenderer {

    data class ShadowPadding(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        val maxSym: Float get() = maxOf(left, top, right, bottom)
    }

    fun computeDirectionalPadding(
        styleType: ShadowStyleType,
        distance: Float,
        blur: Float,
        spread: Float,
        directionDeg: Float,
        contentHeightPx: Float,
        effectScale: Float
    ): ShadowPadding {
        val distNorm = (distance.coerceIn(0f, 100f) / 100f)
        val blurPx = (blur.coerceIn(0f, 60f) * effectScale)
        val spreadPx = (spread.coerceIn(0f, 100f) / 100f) * 12f * effectScale
        val rad = Math.toRadians(directionDeg.toDouble())
        val dxUnit = cos(rad).toFloat()
        val dyUnit = sin(rad).toFloat()

        return when (styleType) {
            ShadowStyleType.CAST_SHADOW -> {
                val distPx = distNorm * 28f * effectScale
                val castReachX = abs(dxUnit) * (contentHeightPx * (0.35f + distNorm * 0.55f) + distPx)
                val castReachY = contentHeightPx * (0.35f + distNorm * 0.50f) + distPx * 0.55f
                val bPad = (blurPx * 1.25f + spreadPx + 8f * effectScale)
                val l = if (dxUnit < 0f) castReachX + bPad else bPad + contentHeightPx * 0.12f
                val r = if (dxUnit >= 0f) castReachX + bPad else bPad + contentHeightPx * 0.12f
                val t = if (dyUnit < -0.15f) castReachY + bPad else bPad
                val b = if (dyUnit >= -0.15f) castReachY + bPad else bPad
                ShadowPadding(l, t, r, b)
            }
            ShadowStyleType.FLAT_LONG_SHADOW -> {
                val longDist = distNorm * 62f * effectScale
                val dx = dxUnit * longDist
                val dy = dyUnit * longDist
                val bPad = blurPx * 1.2f + spreadPx + 8f * effectScale
                ShadowPadding(
                    left = (-dx).coerceAtLeast(0f) + bPad,
                    top = (-dy).coerceAtLeast(0f) + bPad,
                    right = dx.coerceAtLeast(0f) + bPad,
                    bottom = dy.coerceAtLeast(0f) + bPad
                )
            }
            ShadowStyleType.SOFT_LONG_SHADOW -> {
                val longDist = distNorm * 68f * effectScale
                val dx = dxUnit * longDist
                val dy = dyUnit * longDist
                val effBlur = (blurPx * 0.85f + 4f * effectScale) * 1.45f + spreadPx + 8f * effectScale
                ShadowPadding(
                    left = (-dx).coerceAtLeast(0f) + effBlur,
                    top = (-dy).coerceAtLeast(0f) + effBlur,
                    right = dx.coerceAtLeast(0f) + effBlur,
                    bottom = dy.coerceAtLeast(0f) + effBlur
                )
            }
            ShadowStyleType.EXTRUDED_3D_SHADOW -> {
                val extDist = distNorm * 34f * effectScale
                val dx = dxUnit * extDist
                val dy = dyUnit * extDist
                val effBlur = (blurPx * 0.8f + 3f * effectScale) * 1.45f + spreadPx + 8f * effectScale
                ShadowPadding(
                    left = (-dx).coerceAtLeast(0f) + effBlur,
                    top = (-dy).coerceAtLeast(0f) + effBlur,
                    right = dx.coerceAtLeast(0f) + effBlur,
                    bottom = dy.coerceAtLeast(0f) + effBlur
                )
            }
            ShadowStyleType.CLASSIC_DROP_SHADOW -> {
                val distPx = distNorm * 32f * effectScale
                val dx = dxUnit * distPx
                val dy = dyUnit * distPx
                val bPad = (blurPx.coerceAtLeast(1f * effectScale)) * 1.55f + spreadPx + 8f * effectScale
                ShadowPadding(
                    left = (-dx).coerceAtLeast(0f) + bPad,
                    top = (-dy).coerceAtLeast(0f) + bPad,
                    right = dx.coerceAtLeast(0f) + bPad,
                    bottom = dy.coerceAtLeast(0f) + bPad
                )
            }
        }
    }

    fun computeSymPadPx(
        styleType: ShadowStyleType,
        distance: Float,
        blur: Float,
        spread: Float,
        directionDeg: Float,
        contentHeightPx: Float,
        effectScale: Float
    ): Float = computeDirectionalPadding(
        styleType = styleType,
        distance = distance,
        blur = blur,
        spread = spread,
        directionDeg = directionDeg,
        contentHeightPx = contentHeightPx,
        effectScale = effectScale
    ).maxSym

    fun drawShadow(
        canvas: Canvas,
        alphaMask: Bitmap,
        contentW: Int,
        contentH: Int,
        styleType: ShadowStyleType,
        directionDeg: Float,
        distance: Float,
        blur: Float,
        opacity: Float,
        spread: Float,
        colorMode: ShadowColorMode,
        primaryColorArgb: Long,
        secondaryColorArgb: Long,
        foregroundSeedRgb: Int,
        effectScale: Float,
        drawLeft: Float,
        drawTop: Float
    ) {
        val baseAlpha = (opacity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        if (baseAlpha <= 0 || contentW <= 0 || contentH <= 0) return

        val spreadPx = (spread.coerceIn(0f, 100f) / 100f) * 14f * effectScale
        var ownedDilated: Bitmap? = null
        val maskPadInt: Int
        val activeMask: Bitmap
        if (spreadPx > 0.6f) {
            maskPadInt = ceil(spreadPx).toInt().coerceIn(1, 64)
            val dw = contentW + maskPadInt * 2
            val dh = contentH + maskPadInt * 2
            val dilated = Bitmap.createBitmap(dw, dh, Bitmap.Config.ALPHA_8)
            val dc = Canvas(dilated)
            val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val ringSteps = 16
            for (i in 0 until ringSteps) {
                val a = (2.0 * PI * i) / ringSteps
                dc.drawBitmap(
                    alphaMask,
                    maskPadInt + (cos(a) * spreadPx).toFloat(),
                    maskPadInt + (sin(a) * spreadPx).toFloat(),
                    stampPaint
                )
            }
            if (spreadPx > 4f) {
                val midR = spreadPx * 0.55f
                for (i in 0 until 8) {
                    val a = (2.0 * PI * i) / 8.0
                    dc.drawBitmap(
                        alphaMask,
                        maskPadInt + (cos(a) * midR).toFloat(),
                        maskPadInt + (sin(a) * midR).toFloat(),
                        stampPaint
                    )
                }
            }
            dc.drawBitmap(alphaMask, maskPadInt.toFloat(), maskPadInt.toFloat(), stampPaint)
            ownedDilated = dilated
            activeMask = dilated
        } else {
            maskPadInt = 0
            activeMask = alphaMask
        }

        val maskDrawLeft = drawLeft - maskPadInt
        val maskDrawTop = drawTop - maskPadInt
        val rad = Math.toRadians(directionDeg.toDouble())
        val dxUnit = cos(rad).toFloat()
        val dyUnit = sin(rad).toFloat()
        val distNorm = (distance.coerceIn(0f, 150f) / 100f)
        val blurPx = (blur.coerceIn(0f, 100f) * effectScale)

        val c1 = when (colorMode) {
            ShadowColorMode.AUTO -> ColorUtils.blendARGB(foregroundSeedRgb or (0xFF shl 24), Color.BLACK, 0.80f)
            ShadowColorMode.SOLID, ShadowColorMode.GRADIENT -> primaryColorArgb.toInt() or (0xFF shl 24)
        }
        val c2 = secondaryColorArgb.toInt() or (0xFF shl 24)

        try {
            when (styleType) {
                ShadowStyleType.CAST_SHADOW -> {
                    val distPx = distNorm * 28f * effectScale
                    val castScaleY = (0.36f + distNorm * 0.44f + abs(dyUnit) * 0.16f).coerceIn(0.28f, 1.05f)
                    val skewX = (-dxUnit * (0.55f + distNorm * 0.95f)).coerceIn(-2.0f, 2.0f)
                    val castBlur = (blurPx * 0.7f + 2.2f * effectScale).coerceIn(1f, 80f)
                    val centerX = drawLeft + contentW * 0.5f
                    val castUp = dyUnit < -0.15f
                    val groundY = if (castUp) drawTop + contentH * 0.08f else drawTop + contentH * 0.92f
                    val flipY = if (castUp) -castScaleY else -castScaleY

                    // Draw cast shadow inside an offscreen layer so opacity & gradient fade stay silky smooth
                    val sc = canvas.saveLayerAlpha(null, baseAlpha)
                    canvas.save()
                    canvas.translate(dxUnit * distPx * 0.22f, if (castUp) -distPx * 0.12f else distPx * 0.10f)
                    canvas.scale(1f, flipY, centerX, groundY)
                    canvas.skew(skewX, 0f)

                    val castPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        color = c1
                        maskFilter = BlurMaskFilter(castBlur, BlurMaskFilter.Blur.NORMAL)
                        if (colorMode == ShadowColorMode.GRADIENT) {
                            shader = LinearGradient(
                                drawLeft, drawTop + contentH,
                                drawLeft, drawTop,
                                c1, c2,
                                Shader.TileMode.CLAMP
                            )
                        } else {
                            // Subtle distance fade from grounded contact toward far tip
                            val tipColor = Color.argb(
                                (255 * 0.28f).roundToInt(),
                                Color.red(c1), Color.green(c1), Color.blue(c1)
                            )
                            shader = LinearGradient(
                                drawLeft, if (castUp) drawTop else drawTop + contentH,
                                drawLeft, if (castUp) drawTop + contentH else drawTop,
                                c1, tipColor,
                                Shader.TileMode.CLAMP
                            )
                        }
                    }
                    canvas.drawBitmap(activeMask, maskDrawLeft, maskDrawTop, castPaint)
                    canvas.restore()

                    // Crisp subtle floor contact shadow strip right along the baseline
                    val contactPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        color = c1
                        alpha = 185
                        maskFilter = BlurMaskFilter((1.6f * effectScale).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
                    }
                    canvas.save()
                    canvas.scale(1f, -0.14f, centerX, groundY)
                    canvas.skew(skewX * 0.25f, 0f)
                    canvas.drawBitmap(activeMask, maskDrawLeft, maskDrawTop, contactPaint)
                    canvas.restore()
                    canvas.restoreToCount(sc)
                }

                ShadowStyleType.FLAT_LONG_SHADOW -> {
                    val longDist = distNorm * 62f * effectScale
                    val steps = ceil(longDist / (0.85f * effectScale.coerceAtLeast(0.5f)))
                        .toInt()
                        .coerceIn(1, 140)
                    val sc = canvas.saveLayerAlpha(null, baseAlpha)
                    val stepPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        if (blurPx > 0.6f) {
                            maskFilter = BlurMaskFilter((blurPx * 0.45f).coerceIn(0.6f, 36f), BlurMaskFilter.Blur.NORMAL)
                        }
                    }
                    for (i in steps downTo 1) {
                        val t = i.toFloat() / steps.toFloat()
                        val col = if (colorMode == ShadowColorMode.GRADIENT) {
                            ColorUtils.blendARGB(c1, c2, t)
                        } else {
                            c1
                        }
                        stepPaint.colorFilter = PorterDuffColorFilter(col, PorterDuff.Mode.SRC_IN)
                        canvas.drawBitmap(
                            activeMask,
                            maskDrawLeft + dxUnit * longDist * t,
                            maskDrawTop + dyUnit * longDist * t,
                            stepPaint
                        )
                    }
                    canvas.restoreToCount(sc)
                }

                ShadowStyleType.SOFT_LONG_SHADOW -> {
                    val longDist = distNorm * 68f * effectScale
                    val steps = ceil(longDist / (1.8f * effectScale.coerceAtLeast(0.5f)))
                        .toInt()
                        .coerceIn(8, 64)
                    val softBlur = (blurPx * 0.85f + 4f * effectScale).coerceIn(1.5f, 90f)
                    val stepPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        maskFilter = BlurMaskFilter(softBlur, BlurMaskFilter.Blur.NORMAL)
                    }
                    for (i in steps downTo 1) {
                        val t = i.toFloat() / steps.toFloat()
                        val falloff = (1f - t).pow(1.45f)
                        val col = if (colorMode == ShadowColorMode.GRADIENT) {
                            ColorUtils.blendARGB(c1, c2, t)
                        } else {
                            c1
                        }
                        stepPaint.color = col
                        stepPaint.alpha = (baseAlpha * 0.42f * falloff + baseAlpha * 0.14f * (1f - t))
                            .roundToInt()
                            .coerceIn(0, 255)
                        canvas.drawBitmap(
                            activeMask,
                            maskDrawLeft + dxUnit * longDist * t,
                            maskDrawTop + dyUnit * longDist * t,
                            stepPaint
                        )
                    }
                }

                ShadowStyleType.EXTRUDED_3D_SHADOW -> {
                    val extDist = distNorm * 34f * effectScale
                    val steps = ceil(extDist / (0.95f * effectScale.coerceAtLeast(0.5f)))
                        .toInt()
                        .coerceIn(2, 96)

                    // Outer ambient drop shadow right behind the extruded block
                    val outerBlur = (blurPx * 0.7f + 3f * effectScale).coerceIn(1.2f, 70f)
                    val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        color = ColorUtils.blendARGB(c1, Color.BLACK, 0.5f)
                        alpha = (baseAlpha * 0.48f).roundToInt().coerceIn(0, 255)
                        maskFilter = BlurMaskFilter(outerBlur, BlurMaskFilter.Blur.NORMAL)
                    }
                    canvas.drawBitmap(
                        activeMask,
                        maskDrawLeft + dxUnit * (extDist + 3.5f * effectScale),
                        maskDrawTop + dyUnit * (extDist + 3.5f * effectScale),
                        dropPaint
                    )

                    // Solid 3D extruded wall
                    val sc = canvas.saveLayerAlpha(null, baseAlpha)
                    val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    for (i in steps downTo 1) {
                        val t = i.toFloat() / steps.toFloat()
                        val baseCol = if (colorMode == ShadowColorMode.GRADIENT) {
                            ColorUtils.blendARGB(c1, c2, t)
                        } else {
                            c1
                        }
                        val shade = (0.12f + 0.42f * t).coerceIn(0f, 0.75f)
                        val shaded = ColorUtils.blendARGB(baseCol, Color.BLACK, shade)
                        wallPaint.colorFilter = PorterDuffColorFilter(shaded, PorterDuff.Mode.SRC_IN)
                        canvas.drawBitmap(
                            activeMask,
                            maskDrawLeft + dxUnit * extDist * t,
                            maskDrawTop + dyUnit * extDist * t,
                            wallPaint
                        )
                    }
                    canvas.restoreToCount(sc)
                }

                ShadowStyleType.CLASSIC_DROP_SHADOW -> {
                    val distPx = distNorm * 32f * effectScale
                    val dropBlur = blurPx.coerceAtLeast(0.8f * effectScale).coerceIn(0.8f, 110f)
                    val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        color = c1
                        alpha = baseAlpha
                        maskFilter = BlurMaskFilter(dropBlur, BlurMaskFilter.Blur.NORMAL)
                        if (colorMode == ShadowColorMode.GRADIENT) {
                            shader = LinearGradient(
                                drawLeft, drawTop,
                                drawLeft + contentW, drawTop + contentH,
                                c1, c2,
                                Shader.TileMode.CLAMP
                            )
                        }
                    }
                    canvas.drawBitmap(
                        activeMask,
                        maskDrawLeft + dxUnit * distPx,
                        maskDrawTop + dyUnit * distPx,
                        dropPaint
                    )
                }
            }
        } finally {
            ownedDilated?.recycle()
        }
    }
}
