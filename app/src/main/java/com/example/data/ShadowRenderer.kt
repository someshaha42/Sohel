package com.example.data

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.example.model.ShadowStyleType
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Independent Shadow rendering engine for 4 distinct shadow styles:
 *  1. DROP_SHADOW        — Standard shadow around the object's outer edge
 *  2. LONG_SHADOW        — Extended directional shadow with adjustable length and 3D perspective taper
 *  3. PERSPECTIVE_SHADOW — Angled, distorted 3D projective shadow
 *  4. SOFT_SHADOW        — Smooth, naturally blurred outer shadow
 *
 * Each style implements its own independent calculations driven by:
 *  - intensity (0f..100f)
 *  - angleDeg  (0f..360f)
 *  - colorArgb (ARGB Long)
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
        intensity: Float,
        angleDeg: Float,
        contentHeightPx: Float,
        effectScale: Float
    ): ShadowPadding {
        val intNorm = (intensity.coerceIn(0f, 100f) / 100f)
        if (intNorm <= 0.001f) return ShadowPadding(0f, 0f, 0f, 0f)
        val rad = Math.toRadians(angleDeg.toDouble())
        val dxUnit = cos(rad).toFloat()
        val dyUnit = sin(rad).toFloat()

        return when (styleType) {
            ShadowStyleType.DROP_SHADOW -> {
                val distPx = (3.0f + intNorm * 13.0f) * effectScale
                val blurPx = (2.0f + intNorm * 7.5f) * effectScale
                val dx = dxUnit * distPx
                val dy = dyUnit * distPx
                val edgePad = blurPx * 1.5f + 6f * effectScale
                ShadowPadding(
                    left = (-dx).coerceAtLeast(0f) + edgePad,
                    top = (-dy).coerceAtLeast(0f) + edgePad,
                    right = dx.coerceAtLeast(0f) + edgePad,
                    bottom = dy.coerceAtLeast(0f) + edgePad
                )
            }
            ShadowStyleType.LONG_SHADOW -> {
                val longDist = (6.0f + intNorm * 64.0f) * effectScale
                val dx = dxUnit * longDist
                val dy = dyUnit * longDist
                val pad = (4.0f + intNorm * 6.0f) * effectScale + 8f * effectScale
                ShadowPadding(
                    left = (-dx).coerceAtLeast(0f) + pad,
                    top = (-dy).coerceAtLeast(0f) + pad,
                    right = dx.coerceAtLeast(0f) + pad,
                    bottom = dy.coerceAtLeast(0f) + pad
                )
            }
            ShadowStyleType.PERSPECTIVE_SHADOW -> {
                val reachX = abs(dxUnit) * (contentHeightPx * (0.38f + intNorm * 0.65f)) + intNorm * 18f * effectScale
                val reachY = contentHeightPx * (0.35f + intNorm * 0.55f) + intNorm * 14f * effectScale
                val bPad = (4.0f + intNorm * 10.0f) * effectScale + 10f * effectScale
                ShadowPadding(
                    left = if (dxUnit < 0f) reachX + bPad else bPad + contentHeightPx * 0.16f,
                    top = if (dyUnit < 0f) reachY + bPad else bPad + contentHeightPx * 0.10f,
                    right = if (dxUnit >= 0f) reachX + bPad else bPad + contentHeightPx * 0.16f,
                    bottom = if (dyUnit >= 0f) reachY + bPad else bPad + contentHeightPx * 0.10f
                )
            }
            ShadowStyleType.SOFT_SHADOW -> {
                val offsetPx = (2.0f + intNorm * 12.0f) * effectScale
                val dx = dxUnit * offsetPx
                val dy = dyUnit * offsetPx
                val outerBlur = (6.0f + intNorm * 28.0f) * effectScale
                val pad = outerBlur * 1.45f + 8f * effectScale
                ShadowPadding(
                    left = (-dx).coerceAtLeast(0f) + pad,
                    top = (-dy).coerceAtLeast(0f) + pad,
                    right = dx.coerceAtLeast(0f) + pad,
                    bottom = dy.coerceAtLeast(0f) + pad
                )
            }
        }
    }

    fun computeSymPadPx(
        styleType: ShadowStyleType,
        intensity: Float,
        angleDeg: Float,
        contentHeightPx: Float,
        effectScale: Float
    ): Float = computeDirectionalPadding(
        styleType = styleType,
        intensity = intensity,
        angleDeg = angleDeg,
        contentHeightPx = contentHeightPx,
        effectScale = effectScale
    ).maxSym

    fun drawShadow(
        canvas: Canvas,
        alphaMask: Bitmap,
        contentW: Int,
        contentH: Int,
        styleType: ShadowStyleType,
        intensity: Float,
        angleDeg: Float,
        colorArgb: Long,
        opacityMultiplier: Float = 1f,
        effectScale: Float,
        drawLeft: Float,
        drawTop: Float
    ) {
        val intNorm = (intensity.coerceIn(0f, 100f) / 100f)
        val masterAlpha = (intNorm * opacityMultiplier.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        if (masterAlpha <= 0 || contentW <= 0 || contentH <= 0 || alphaMask.isRecycled) return

        val shadowRgb = colorArgb.toInt() or (0xFF shl 24)
        val colorAlphaFrac = Color.alpha(colorArgb.toInt()) / 255f
        val effectiveMasterAlpha = (masterAlpha * colorAlphaFrac.coerceAtLeast(0.05f)).roundToInt().coerceIn(0, 255)

        when (styleType) {
            ShadowStyleType.DROP_SHADOW -> drawDropShadow(
                canvas = canvas,
                alphaMask = alphaMask,
                intNorm = intNorm,
                angleDeg = angleDeg,
                shadowRgb = shadowRgb,
                masterAlpha = effectiveMasterAlpha,
                effectScale = effectScale,
                drawLeft = drawLeft,
                drawTop = drawTop
            )
            ShadowStyleType.LONG_SHADOW -> drawLongShadow(
                canvas = canvas,
                alphaMask = alphaMask,
                contentW = contentW,
                contentH = contentH,
                intNorm = intNorm,
                angleDeg = angleDeg,
                shadowRgb = shadowRgb,
                masterAlpha = effectiveMasterAlpha,
                effectScale = effectScale,
                drawLeft = drawLeft,
                drawTop = drawTop
            )
            ShadowStyleType.PERSPECTIVE_SHADOW -> drawPerspectiveShadow(
                canvas = canvas,
                alphaMask = alphaMask,
                contentW = contentW,
                contentH = contentH,
                intNorm = intNorm,
                angleDeg = angleDeg,
                shadowRgb = shadowRgb,
                masterAlpha = effectiveMasterAlpha,
                effectScale = effectScale,
                drawLeft = drawLeft,
                drawTop = drawTop
            )
            ShadowStyleType.SOFT_SHADOW -> drawSoftShadow(
                canvas = canvas,
                alphaMask = alphaMask,
                intNorm = intNorm,
                angleDeg = angleDeg,
                shadowRgb = shadowRgb,
                masterAlpha = effectiveMasterAlpha,
                effectScale = effectScale,
                drawLeft = drawLeft,
                drawTop = drawTop
            )
        }
    }

    /**
     * 1. DROP SHADOW:
     * Standard shadow around the object's outer edge.
     * Intensity controls shadow strength & crisp edge contrast; Angle controls shadow direction.
     */
    private fun drawDropShadow(
        canvas: Canvas,
        alphaMask: Bitmap,
        intNorm: Float,
        angleDeg: Float,
        shadowRgb: Int,
        masterAlpha: Int,
        effectScale: Float,
        drawLeft: Float,
        drawTop: Float
    ) {
        val rad = Math.toRadians(angleDeg.toDouble())
        val dxUnit = cos(rad).toFloat()
        val dyUnit = sin(rad).toFloat()

        val distPx = (3.0f + intNorm * 13.0f) * effectScale
        val blurPx = ((2.0f + intNorm * 7.0f) * effectScale).coerceIn(1f, 72f)

        val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = shadowRgb
            alpha = (masterAlpha * (0.52f + 0.44f * intNorm)).roundToInt().coerceIn(0, 255)
            maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawBitmap(
            alphaMask,
            drawLeft + dxUnit * distPx,
            drawTop + dyUnit * distPx,
            dropPaint
        )

        // Tight contact rim around the outer edge for clean Drop Shadow definition
        val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = shadowRgb
            alpha = (masterAlpha * 0.35f * intNorm).roundToInt().coerceIn(0, 255)
            maskFilter = BlurMaskFilter((1.4f * effectScale).coerceAtLeast(0.8f), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawBitmap(
            alphaMask,
            drawLeft + dxUnit * (distPx * 0.35f),
            drawTop + dyUnit * (distPx * 0.35f),
            edgePaint
        )
    }

    /**
     * 2. LONG SHADOW:
     * Extended directional shadow with adjustable length and 3D perspective taper.
     * Intensity controls shadow strength and extension length; Angle controls direction and 3D perspective.
     */
    private fun drawLongShadow(
        canvas: Canvas,
        alphaMask: Bitmap,
        contentW: Int,
        contentH: Int,
        intNorm: Float,
        angleDeg: Float,
        shadowRgb: Int,
        masterAlpha: Int,
        effectScale: Float,
        drawLeft: Float,
        drawTop: Float
    ) {
        val rad = Math.toRadians(angleDeg.toDouble())
        val dxUnit = cos(rad).toFloat()
        val dyUnit = sin(rad).toFloat()

        val longDist = (6.0f + intNorm * 64.0f) * effectScale
        val steps = ceil(longDist / (0.9f * effectScale.coerceAtLeast(0.5f)))
            .toInt()
            .coerceIn(6, 130)

        val pivotX = drawLeft + contentW * 0.5f
        val pivotY = drawTop + contentH * 0.5f
        val deepTipColor = ColorUtils.blendARGB(shadowRgb, Color.BLACK, 0.25f)

        val sc = canvas.saveLayerAlpha(null, (masterAlpha * (0.65f + 0.30f * intNorm)).roundToInt().coerceIn(0, 255))
        val stepPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        for (i in steps downTo 1) {
            val t = i.toFloat() / steps.toFloat()
            // Subtle 3D perspective convergence toward vanishing point along direction
            val perspScale = (1f - t * (0.14f + 0.10f * intNorm)).coerceIn(0.68f, 1f)
            val stepColor = ColorUtils.blendARGB(shadowRgb, deepTipColor, t * 0.55f)
            val stepAlpha = ((1f - t * 0.42f) * 255f).roundToInt().coerceIn(30, 255)
            stepPaint.colorFilter = PorterDuffColorFilter(stepColor, PorterDuff.Mode.SRC_IN)
            stepPaint.alpha = stepAlpha

            canvas.save()
            canvas.translate(dxUnit * longDist * t, dyUnit * longDist * t)
            canvas.scale(perspScale, perspScale, pivotX, pivotY)
            canvas.drawBitmap(alphaMask, drawLeft, drawTop, stepPaint)
            canvas.restore()
        }
        canvas.restoreToCount(sc)
    }

    /**
     * 3. PERSPECTIVE SHADOW:
     * Angled, distorted 3D projective shadow.
     * Intensity controls depth and shadow strength; Angle controls 3D shadow direction and projective distortion.
     */
    private fun drawPerspectiveShadow(
        canvas: Canvas,
        alphaMask: Bitmap,
        contentW: Int,
        contentH: Int,
        intNorm: Float,
        angleDeg: Float,
        shadowRgb: Int,
        masterAlpha: Int,
        effectScale: Float,
        drawLeft: Float,
        drawTop: Float
    ) {
        val rad = Math.toRadians(angleDeg.toDouble())
        val dxUnit = cos(rad).toFloat()
        val dyUnit = sin(rad).toFloat()

        val wF = contentW.toFloat()
        val hF = contentH.toFloat()
        val castUp = dyUnit < -0.10f
        val baseLineY = if (castUp) drawTop + hF * 0.08f else drawTop + hF * 0.92f

        val depthScale = 0.36f + intNorm * 0.58f
        val projLength = hF * depthScale + intNorm * 14f * effectScale
        val skewShiftX = dxUnit * (wF * (0.28f + intNorm * 0.55f) + projLength * 0.45f)
        val tipY = if (castUp) baseLineY - projLength else baseLineY + projLength
        val tipExpandX = wF * (0.14f + intNorm * 0.22f)

        val srcPoly = floatArrayOf(
            drawLeft, drawTop,
            drawLeft + wF, drawTop,
            drawLeft + wF, drawTop + hF,
            drawLeft, drawTop + hF
        )

        val dstPoly = if (castUp) {
            // Top edge stays pinned at baseline; bottom-mapped edge projects upward with 3D trapezoid flare
            floatArrayOf(
                drawLeft + skewShiftX - tipExpandX, tipY,
                drawLeft + wF + skewShiftX + tipExpandX, tipY,
                drawLeft + wF, baseLineY,
                drawLeft, baseLineY
            )
        } else {
            // Bottom edge stays pinned at baseline; top-mapped edge projects downward with 3D trapezoid flare
            floatArrayOf(
                drawLeft + skewShiftX - tipExpandX, tipY,
                drawLeft + wF + skewShiftX + tipExpandX, tipY,
                drawLeft + wF, baseLineY,
                drawLeft, baseLineY
            )
        }

        val perspMatrix = Matrix()
        perspMatrix.setPolyToPoly(srcPoly, 0, dstPoly, 0, 4)

        val blurPx = ((2.2f + intNorm * 6.5f) * effectScale).coerceIn(1f, 64f)
        val sc = canvas.saveLayerAlpha(null, (masterAlpha * (0.58f + 0.36f * intNorm)).roundToInt().coerceIn(0, 255))

        val tipTransparent = Color.argb(
            (255 * 0.16f).roundToInt(),
            Color.red(shadowRgb), Color.green(shadowRgb), Color.blue(shadowRgb)
        )
        val castPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
            shader = LinearGradient(
                drawLeft, baseLineY,
                drawLeft + skewShiftX * 0.6f, tipY,
                shadowRgb, tipTransparent,
                Shader.TileMode.CLAMP
            )
        }
        canvas.save()
        canvas.concat(perspMatrix)
        canvas.translate(-drawLeft, -drawTop)
        canvas.drawBitmap(alphaMask, drawLeft, drawTop, castPaint)
        canvas.restore()

        // Grounded contact anchor strip along the baseline
        val contactPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = shadowRgb
            alpha = 190
            maskFilter = BlurMaskFilter((1.6f * effectScale).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.save()
        canvas.scale(1f, if (castUp) -0.14f else 0.14f, drawLeft + wF * 0.5f, baseLineY)
        canvas.skew(-dxUnit * 0.22f, 0f)
        canvas.drawBitmap(alphaMask, drawLeft, drawTop, contactPaint)
        canvas.restore()

        canvas.restoreToCount(sc)
    }

    /**
     * 4. SOFT SHADOW:
     * Smooth, naturally blurred outer shadow.
     * Intensity controls shadow opacity and softness; Angle controls its directional offset.
     */
    private fun drawSoftShadow(
        canvas: Canvas,
        alphaMask: Bitmap,
        intNorm: Float,
        angleDeg: Float,
        shadowRgb: Int,
        masterAlpha: Int,
        effectScale: Float,
        drawLeft: Float,
        drawTop: Float
    ) {
        val rad = Math.toRadians(angleDeg.toDouble())
        val dxUnit = cos(rad).toFloat()
        val dyUnit = sin(rad).toFloat()

        val offsetPx = (2.0f + intNorm * 11.5f) * effectScale
        val wideBlur = ((6.0f + intNorm * 26.0f) * effectScale).coerceIn(2f, 110f)
        val coreBlur = ((2.8f + intNorm * 11.0f) * effectScale).coerceIn(1.2f, 65f)

        // Wide natural atmospheric penumbra
        val penumbraPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = shadowRgb
            alpha = (masterAlpha * (0.28f + 0.36f * intNorm)).roundToInt().coerceIn(0, 255)
            maskFilter = BlurMaskFilter(wideBlur, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawBitmap(
            alphaMask,
            drawLeft + dxUnit * (offsetPx * 1.1f),
            drawTop + dyUnit * (offsetPx * 1.1f),
            penumbraPaint
        )

        // Smooth inner umbra
        val umbraPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = shadowRgb
            alpha = (masterAlpha * (0.36f + 0.44f * intNorm)).roundToInt().coerceIn(0, 255)
            maskFilter = BlurMaskFilter(coreBlur, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawBitmap(
            alphaMask,
            drawLeft + dxUnit * (offsetPx * 0.65f),
            drawTop + dyUnit * (offsetPx * 0.65f),
            umbraPaint
        )
    }
}
