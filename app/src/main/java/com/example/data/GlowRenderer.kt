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
import com.example.model.GlowStyleType
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Independent Soft Glow rendering engine:
 *  - SOFT_GLOW: Smooth light spreading around the entire outer boundary of the object.
 *
 * Driven by:
 *  - intensity (0f..100f): controls glow strength and outer spread radius
 *  - angleDeg  (0f..360f): controls directional light distribution around the object's outer boundary
 *  - colorArgb (ARGB Long): glow hue
 */
object GlowRenderer {

    fun computeGlowPadPx(
        styleType: GlowStyleType = GlowStyleType.SOFT_GLOW,
        intensity: Float,
        effectScale: Float
    ): Float {
        val safeScale = effectScale.coerceAtLeast(0.2f)
        val intNorm = (intensity.coerceIn(0f, 100f) / 100f)
        if (intNorm <= 0.001f) return 2f * safeScale
        val spreadPx = intNorm * 11.0f * safeScale
        val outerBlur = (4.0f + intNorm * 26.0f) * safeScale
        val dirShift = intNorm * 5.0f * safeScale
        return spreadPx + outerBlur * 1.4f + dirShift + 6f * safeScale
    }

    fun drawSoftGlow(
        canvas: Canvas,
        alphaMask: Bitmap,
        contentW: Int,
        contentH: Int,
        intensity: Float,
        angleDeg: Float,
        colorArgb: Long,
        opacityMultiplier: Float = 1f,
        effectScale: Float,
        drawLeft: Float,
        drawTop: Float
    ) {
        if (alphaMask.isRecycled || contentW <= 0 || contentH <= 0) return

        val safeScale = effectScale.coerceAtLeast(0.2f)
        val intNorm = (intensity.coerceIn(0f, 100f) / 100f)
        val colorAlphaFrac = Color.alpha(colorArgb.toInt()) / 255f
        val masterAlpha = (intNorm * opacityMultiplier.coerceIn(0f, 1f) * colorAlphaFrac.coerceAtLeast(0.05f) * 255f)
            .roundToInt().coerceIn(0, 255)
        if (masterAlpha <= 0) return

        val baseRgb = colorArgb.toInt() or (0xFF shl 24)
        val hotRgb = ColorUtils.blendARGB(baseRgb, Color.WHITE, 0.38f * intNorm)

        val rad = Math.toRadians(angleDeg.toDouble())
        val dxUnit = cos(rad).toFloat()
        val dyUnit = sin(rad).toFloat()

        // Dilate outer boundary mask smoothly based on Intensity
        val spreadRadiusPx = intNorm * 9.5f * safeScale
        val maskToDraw: Bitmap
        val maskOffset: Float
        val shouldRecycleDilated: Boolean
        if (spreadRadiusPx > 0.8f) {
            val expInt = ceil(spreadRadiusPx).roundToInt().coerceIn(1, 120)
            val dw = (alphaMask.width + expInt * 2).coerceAtMost(2800)
            val dh = (alphaMask.height + expInt * 2).coerceAtMost(2800)
            val dilated = Bitmap.createBitmap(dw, dh, Bitmap.Config.ALPHA_8)
            val dc = Canvas(dilated)
            val sp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val ringSteps = 14
            for (i in 0 until ringSteps) {
                val a = (2.0 * PI * i) / ringSteps
                dc.drawBitmap(
                    alphaMask,
                    expInt + (cos(a) * spreadRadiusPx).toFloat(),
                    expInt + (sin(a) * spreadRadiusPx).toFloat(),
                    sp
                )
            }
            if (spreadRadiusPx > 4f) {
                val mid = spreadRadiusPx * 0.55f
                for (i in 0 until 8) {
                    val a = (2.0 * PI * i) / 8.0
                    dc.drawBitmap(
                        alphaMask,
                        expInt + (cos(a) * mid).toFloat(),
                        expInt + (sin(a) * mid).toFloat(),
                        sp
                    )
                }
            }
            dc.drawBitmap(alphaMask, expInt.toFloat(), expInt.toFloat(), sp)
            maskToDraw = dilated
            maskOffset = expInt.toFloat()
            shouldRecycleDilated = true
        } else {
            maskToDraw = alphaMask
            maskOffset = 0f
            shouldRecycleDilated = false
        }

        try {
            val drawX = drawLeft - maskOffset
            val drawY = drawTop - maskOffset
            val outerBlur = (5.0f + intNorm * 25.0f) * safeScale
            val innerBlur = (2.2f + intNorm * 10.0f) * safeScale

            // 1. Full 360-degree soft outer aura wrapping the entire boundary
            val cx = drawLeft + contentW * 0.5f
            val cy = drawTop + contentH * 0.5f
            val gradSpan = maxOf(contentW, contentH) * 0.55f
            val dimEdgeColor = Color.argb(
                (255 * 0.52f).roundToInt(),
                Color.red(baseRgb), Color.green(baseRgb), Color.blue(baseRgb)
            )
            val brightEdgeColor = Color.argb(
                255,
                Color.red(hotRgb), Color.green(hotRgb), Color.blue(hotRgb)
            )

            val outerAuraPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                maskFilter = BlurMaskFilter(outerBlur.coerceIn(2f, 125f), BlurMaskFilter.Blur.NORMAL)
                alpha = (masterAlpha * 0.80f).roundToInt().coerceIn(0, 255)
                shader = LinearGradient(
                    cx - dxUnit * gradSpan, cy - dyUnit * gradSpan,
                    cx + dxUnit * gradSpan, cy + dyUnit * gradSpan,
                    dimEdgeColor, brightEdgeColor,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawBitmap(maskToDraw, drawX, drawY, outerAuraPaint)

            // 2. Smooth inner boundary bloom hugging the entire outer contour
            val innerBloomPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                maskFilter = BlurMaskFilter(innerBlur.coerceIn(1.5f, 65f), BlurMaskFilter.Blur.NORMAL)
                alpha = (masterAlpha * (0.50f + 0.45f * intNorm)).roundToInt().coerceIn(0, 255)
                colorFilter = PorterDuffColorFilter(baseRgb, PorterDuff.Mode.SRC_IN)
            }
            canvas.drawBitmap(maskToDraw, drawX, drawY, innerBloomPaint)

            // 3. Directional outer light distribution lobe steered by Angle (0°..360°)
            val dirShift = (1.5f + intNorm * 5.0f) * safeScale
            val dirLobePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                maskFilter = BlurMaskFilter((innerBlur * 1.15f).coerceIn(2f, 75f), BlurMaskFilter.Blur.NORMAL)
                alpha = (masterAlpha * (0.36f + 0.34f * intNorm)).roundToInt().coerceIn(0, 255)
                colorFilter = PorterDuffColorFilter(hotRgb, PorterDuff.Mode.SRC_IN)
            }
            canvas.drawBitmap(
                maskToDraw,
                drawX + dxUnit * dirShift,
                drawY + dyUnit * dirShift,
                dirLobePaint
            )
        } finally {
            if (shouldRecycleDilated && !maskToDraw.isRecycled) {
                maskToDraw.recycle()
            }
        }
    }
}
