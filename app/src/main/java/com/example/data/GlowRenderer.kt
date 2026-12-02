package com.example.data

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.example.model.GlowStyleType
import com.example.model.ShadowColorMode
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Unified Glow rendering engine shared across TextLayer, ImageLayer, Export, and Previews.
 * Supports 5 distinct glow types:
 *  1. OUTER_GLOW — Soft ambient halo radiating evenly around the contour
 *  2. NEON_BLOOM — Saturated electric halo + bright white-tinted neon core rim
 *  3. EDGE_RIM   — Crisp silhouette contour rim light + tight bright halo
 *  4. SHINE_RAYS — Volumetric radial light beams shooting outward from the layer center
 *  5. INNER_GLOW — Internal edge luminance clipped strictly inside the silhouette
 */
object GlowRenderer {

    fun computeGlowPadPx(
        styleType: GlowStyleType,
        intensity: Float,
        blur: Float,
        spread: Float,
        effectScale: Float
    ): Float {
        if (styleType == GlowStyleType.INNER_GLOW) {
            return 2f * effectScale
        }
        val safeScale = effectScale.coerceAtLeast(0.2f)
        val intFactor = (intensity.coerceIn(0f, 100f) / 100f)
        val spreadRatio = spread.coerceIn(0f, 100f) / 100f
        val blurBase = (blur.coerceIn(1f, 100f) * 0.72f * safeScale) * (0.7f + intFactor * 0.55f)
        val spreadPx = spreadRatio * (18f * safeScale)
        return when (styleType) {
            GlowStyleType.OUTER_GLOW -> spreadPx + blurBase * 1.45f + 10f * safeScale
            GlowStyleType.NEON_BLOOM -> spreadPx * 1.1f + blurBase * 1.65f + 12f * safeScale
            GlowStyleType.EDGE_RIM -> spreadPx * 0.85f + blurBase * 1.35f + 10f * safeScale
            GlowStyleType.SHINE_RAYS -> spreadPx * 1.5f + blurBase * 1.35f + 26f * safeScale
            GlowStyleType.INNER_GLOW -> 2f * safeScale
        }
    }

    private fun resolveColors(
        colorMode: ShadowColorMode,
        primaryColorArgb: Long,
        secondaryColorArgb: Long,
        autoSeedRgb: Int
    ): Pair<Int, Int> {
        val c1 = when (colorMode) {
            ShadowColorMode.AUTO -> ColorUtils.blendARGB(autoSeedRgb or (0xFF shl 24), 0xFF1E6BFF.toInt(), 0.35f)
            ShadowColorMode.SOLID -> (primaryColorArgb.toInt() or (0xFF shl 24))
            ShadowColorMode.GRADIENT -> (primaryColorArgb.toInt() or (0xFF shl 24))
        }
        val c2 = (secondaryColorArgb.toInt() or (0xFF shl 24))
        return c1 to c2
    }

    private fun applyBrushAndFilter(
        paint: Paint,
        colorMode: ShadowColorMode,
        c1: Int,
        c2: Int,
        left: Float,
        top: Float,
        w: Float,
        h: Float,
        useShaderForAlphaBitmap: Boolean
    ) {
        if (colorMode == ShadowColorMode.GRADIENT && useShaderForAlphaBitmap) {
            paint.shader = LinearGradient(
                left,
                top,
                left + w.coerceAtLeast(1f),
                top + h.coerceAtLeast(1f),
                c1,
                c2,
                Shader.TileMode.CLAMP
            )
            paint.colorFilter = null
        } else {
            paint.shader = null
            paint.color = c1
            paint.colorFilter = PorterDuffColorFilter(c1, PorterDuff.Mode.SRC_IN)
        }
    }

    fun drawOuterGlow(
        canvas: Canvas,
        alphaMask: Bitmap,
        contentW: Int,
        contentH: Int,
        styleType: GlowStyleType,
        intensity: Float,
        blur: Float,
        spread: Float,
        opacity: Float,
        colorMode: ShadowColorMode,
        primaryColorArgb: Long,
        secondaryColorArgb: Long,
        autoSeedRgb: Int,
        effectScale: Float,
        drawLeft: Float,
        drawTop: Float
    ) {
        if (styleType == GlowStyleType.INNER_GLOW) return
        if (alphaMask.isRecycled || contentW <= 0 || contentH <= 0) return

        val safeScale = effectScale.coerceAtLeast(0.2f)
        val intFrac = (intensity.coerceIn(0f, 100f) / 100f)
        val opFrac = opacity.coerceIn(0f, 1f)
        val masterAlpha = (opFrac * (0.28f + intFrac * 0.72f) * 255f).roundToInt().coerceIn(0, 255)
        if (masterAlpha <= 0) return

        val spreadRatio = spread.coerceIn(0f, 100f) / 100f
        val blurPx = (blur.coerceIn(1f, 100f) * 0.72f * safeScale).coerceIn(1.5f, 120f)
        val spreadRadiusPx = spreadRatio * 14f * safeScale
        val (c1, c2) = resolveColors(colorMode, primaryColorArgb, secondaryColorArgb, autoSeedRgb)

        val wF = contentW.toFloat()
        val hF = contentH.toFloat()

        // Dilate mask slightly when Spread > 0 for clean radial expansion
        val maskToDraw: Bitmap
        val maskOffset: Float
        val shouldRecycleDilated: Boolean
        if (spreadRadiusPx > 0.9f && styleType != GlowStyleType.SHINE_RAYS) {
            val expInt = ceil(spreadRadiusPx).roundToInt().coerceIn(1, 140)
            val dw = (alphaMask.width + expInt * 2).coerceAtMost(2800)
            val dh = (alphaMask.height + expInt * 2).coerceAtMost(2800)
            val dilated = Bitmap.createBitmap(dw, dh, Bitmap.Config.ALPHA_8)
            val dc = Canvas(dilated)
            val sp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val ringSteps = 12
            for (i in 0 until ringSteps) {
                val angle = (2.0 * Math.PI * i) / ringSteps
                val ox = (cos(angle) * spreadRadiusPx).toFloat()
                val oy = (sin(angle) * spreadRadiusPx).toFloat()
                dc.drawBitmap(alphaMask, expInt + ox, expInt + oy, sp)
            }
            if (spreadRadiusPx > 4f) {
                val mid = spreadRadiusPx * 0.55f
                for (i in 0 until 8) {
                    val angle = (2.0 * Math.PI * i) / 8.0
                    val ox = (cos(angle) * mid).toFloat()
                    val oy = (sin(angle) * mid).toFloat()
                    dc.drawBitmap(alphaMask, expInt + ox, expInt + oy, sp)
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
            when (styleType) {
                GlowStyleType.OUTER_GLOW -> {
                    val outerP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        maskFilter = BlurMaskFilter((blurPx * 1.25f).coerceIn(2f, 120f), BlurMaskFilter.Blur.NORMAL)
                        alpha = (masterAlpha * 0.85f).roundToInt().coerceIn(0, 255)
                        applyBrushAndFilter(this, colorMode, c1, c2, drawLeft, drawTop, wF, hF, true)
                    }
                    canvas.drawBitmap(maskToDraw, drawX, drawY, outerP)

                    val innerBloomP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        maskFilter = BlurMaskFilter((blurPx * 0.48f).coerceIn(1.5f, 64f), BlurMaskFilter.Blur.NORMAL)
                        alpha = (masterAlpha * (0.45f + intFrac * 0.45f)).roundToInt().coerceIn(0, 255)
                        applyBrushAndFilter(this, colorMode, c1, c2, drawLeft, drawTop, wF, hF, true)
                    }
                    canvas.drawBitmap(maskToDraw, drawX, drawY, innerBloomP)
                }

                GlowStyleType.NEON_BLOOM -> {
                    // Wide saturated neon bloom
                    val wideBloom = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        maskFilter = BlurMaskFilter((blurPx * 1.45f + 3f * safeScale).coerceIn(2f, 130f), BlurMaskFilter.Blur.NORMAL)
                        alpha = (masterAlpha * 0.78f).roundToInt().coerceIn(0, 255)
                        applyBrushAndFilter(this, colorMode, c1, c2, drawLeft, drawTop, wF, hF, true)
                    }
                    canvas.drawBitmap(maskToDraw, drawX, drawY, wideBloom)

                    // Punchy mid-band neon aura
                    val midNeon = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        maskFilter = BlurMaskFilter((blurPx * 0.55f + 1.5f * safeScale).coerceIn(1.5f, 70f), BlurMaskFilter.Blur.NORMAL)
                        alpha = masterAlpha
                        applyBrushAndFilter(this, colorMode, c1, c2, drawLeft, drawTop, wF, hF, true)
                    }
                    canvas.drawBitmap(maskToDraw, drawX, drawY, midNeon)

                    // Bright white-hot neon tube rim
                    val tubeColor = ColorUtils.blendARGB(c1, Color.WHITE, 0.78f)
                    val tubeRim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        maskFilter = BlurMaskFilter((2.2f * safeScale).coerceIn(1f, 12f), BlurMaskFilter.Blur.NORMAL)
                        alpha = (opFrac * (0.55f + intFrac * 0.45f) * 255f).roundToInt().coerceIn(0, 255)
                        colorFilter = PorterDuffColorFilter(tubeColor, PorterDuff.Mode.SRC_IN)
                    }
                    val rimOffset = (1.6f * safeScale).coerceAtLeast(1f)
                    for (i in 0 until 8) {
                        val a = (2.0 * Math.PI * i) / 8.0
                        canvas.drawBitmap(
                            alphaMask,
                            drawLeft + (cos(a) * rimOffset).toFloat(),
                            drawTop + (sin(a) * rimOffset).toFloat(),
                            tubeRim
                        )
                    }
                }

                GlowStyleType.EDGE_RIM -> {
                    // Tight outer silhouette halo + focused crisp luminous contour rim
                    val haloP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        maskFilter = BlurMaskFilter((blurPx * 1.1f).coerceIn(2f, 110f), BlurMaskFilter.Blur.NORMAL)
                        alpha = (masterAlpha * 0.72f).roundToInt().coerceIn(0, 255)
                        applyBrushAndFilter(this, colorMode, c1, c2, drawLeft, drawTop, wF, hF, true)
                    }
                    canvas.drawBitmap(maskToDraw, drawX, drawY, haloP)

                    val rimRadius = (2.2f * safeScale + spreadRatio * 5.5f * safeScale).coerceIn(1.2f, 24f)
                    val rimTint = ColorUtils.blendARGB(c1, Color.WHITE, 0.45f)
                    val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        maskFilter = BlurMaskFilter((blurPx * 0.28f + 1.2f * safeScale).coerceIn(1f, 22f), BlurMaskFilter.Blur.NORMAL)
                        alpha = (opFrac * (0.65f + intFrac * 0.35f) * 255f).roundToInt().coerceIn(0, 255)
                        applyBrushAndFilter(this, colorMode, rimTint, ColorUtils.blendARGB(c2, Color.WHITE, 0.4f), drawLeft, drawTop, wF, hF, true)
                    }
                    val steps = 12
                    for (i in 0 until steps) {
                        val a = (2.0 * Math.PI * i) / steps
                        canvas.drawBitmap(
                            alphaMask,
                            drawLeft + (cos(a) * rimRadius).toFloat(),
                            drawTop + (sin(a) * rimRadius).toFloat(),
                            rimPaint
                        )
                    }
                    // Highlight upper-left & bottom-right edge crest for dramatic silhouette rim
                    val hotCore = ColorUtils.blendARGB(c1, Color.WHITE, 0.85f)
                    val crestPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        maskFilter = BlurMaskFilter((1.4f * safeScale).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
                        alpha = (masterAlpha * 0.9f).roundToInt().coerceIn(0, 255)
                        colorFilter = PorterDuffColorFilter(hotCore, PorterDuff.Mode.SRC_IN)
                    }
                    val crestR = (rimRadius * 0.52f).coerceAtLeast(0.8f)
                    canvas.drawBitmap(alphaMask, drawLeft - crestR, drawTop - crestR, crestPaint)
                    canvas.drawBitmap(alphaMask, drawLeft + crestR, drawTop + crestR, crestPaint)
                }

                GlowStyleType.SHINE_RAYS -> {
                    val cx = drawLeft + wF * 0.5f
                    val cy = drawTop + hF * 0.5f
                    val maxBoost = 0.22f + spreadRatio * 0.52f + intFrac * 0.25f
                    val raySteps = 12
                    val rayBlur = (blurPx * 0.55f + 2f * safeScale).coerceIn(1.5f, 65f)
                    val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        maskFilter = BlurMaskFilter(rayBlur, BlurMaskFilter.Blur.NORMAL)
                    }

                    // Volumetric light rays expanding radially from center outward
                    for (i in raySteps downTo 1) {
                        val t = i.toFloat() / raySteps.toFloat()
                        val s = 1f + maxBoost * t
                        val stepColor = if (colorMode == ShadowColorMode.GRADIENT) {
                            ColorUtils.blendARGB(ColorUtils.blendARGB(c1, Color.WHITE, 0.35f), c2, t)
                        } else {
                            ColorUtils.blendARGB(Color.WHITE, c1, min(1f, 0.25f + t * 0.75f))
                        }
                        val stepAlpha = (masterAlpha * (1f - t * 0.78f) * 0.42f).roundToInt().coerceIn(4, 255)
                        rayPaint.alpha = stepAlpha
                        rayPaint.colorFilter = PorterDuffColorFilter(stepColor, PorterDuff.Mode.SRC_IN)

                        canvas.save()
                        canvas.scale(s, s, cx, cy)
                        canvas.drawBitmap(alphaMask, drawLeft, drawTop, rayPaint)
                        canvas.restore()
                    }

                    // Ambient base glow beneath the rays
                    val baseShine = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        maskFilter = BlurMaskFilter((blurPx * 0.9f).coerceIn(2f, 95f), BlurMaskFilter.Blur.NORMAL)
                        alpha = (masterAlpha * 0.85f).roundToInt().coerceIn(0, 255)
                        applyBrushAndFilter(this, colorMode, ColorUtils.blendARGB(c1, Color.WHITE, 0.3f), c2, drawLeft, drawTop, wF, hF, true)
                    }
                    canvas.drawBitmap(alphaMask, drawLeft, drawTop, baseShine)
                }

                GlowStyleType.INNER_GLOW -> Unit
            }
        } finally {
            if (shouldRecycleDilated && !maskToDraw.isRecycled) {
                maskToDraw.recycle()
            }
        }
    }

    fun drawInnerGlow(
        canvas: Canvas,
        alphaMask: Bitmap,
        contentW: Int,
        contentH: Int,
        intensity: Float,
        blur: Float,
        spread: Float,
        opacity: Float,
        colorMode: ShadowColorMode,
        primaryColorArgb: Long,
        secondaryColorArgb: Long,
        autoSeedRgb: Int,
        effectScale: Float,
        drawLeft: Float,
        drawTop: Float
    ) {
        if (alphaMask.isRecycled || contentW <= 0 || contentH <= 0) return
        val safeScale = effectScale.coerceAtLeast(0.2f)
        val intFrac = (intensity.coerceIn(0f, 100f) / 100f)
        val opFrac = opacity.coerceIn(0f, 1f)
        val innerAlpha = (opFrac * (0.28f + intFrac * 0.72f) * 255f).roundToInt().coerceIn(0, 255)
        if (innerAlpha <= 0) return

        val spreadRatio = spread.coerceIn(0f, 100f) / 100f
        val blurPx = (blur.coerceIn(1f, 100f) * 0.45f * safeScale + 1.5f * safeScale).coerceIn(1.5f, 80f)
        val (rawC1, c2) = resolveColors(colorMode, primaryColorArgb, secondaryColorArgb, autoSeedRgb)
        val c1 = if (colorMode == ShadowColorMode.AUTO) ColorUtils.blendARGB(rawC1, Color.WHITE, 0.45f) else rawC1

        val glowBmp = Bitmap.createBitmap(contentW, contentH, Bitmap.Config.ARGB_8888)
        val gc = Canvas(glowBmp)
        if (colorMode == ShadowColorMode.GRADIENT) {
            val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, 0f, contentW.toFloat(), contentH.toFloat(), c1, c2, Shader.TileMode.CLAMP)
            }
            gc.drawRect(0f, 0f, contentW.toFloat(), contentH.toFloat(), gradPaint)
        } else {
            gc.drawColor(c1)
        }

        // Choke/spread erodes inner hole slightly so inner glow hugs further inside the glyph/photo edges
        val chokeBlur = (blurPx * (0.75f + spreadRatio * 0.65f)).coerceIn(1.5f, 95f)
        val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            maskFilter = BlurMaskFilter(chokeBlur, BlurMaskFilter.Blur.NORMAL)
        }
        val inwardShift = (spreadRatio * 3.5f * safeScale)
        if (inwardShift > 0.8f) {
            gc.drawBitmap(alphaMask, inwardShift, inwardShift, erasePaint)
            gc.drawBitmap(alphaMask, -inwardShift, -inwardShift, erasePaint)
        } else {
            gc.drawBitmap(alphaMask, 0f, 0f, erasePaint)
        }

        val nomRect = RectF(drawLeft, drawTop, drawLeft + contentW, drawTop + contentH)
        val clipLayer = canvas.saveLayer(nomRect, null)
        canvas.drawBitmap(alphaMask, drawLeft, drawTop, Paint(Paint.ANTI_ALIAS_FLAG))
        val inPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = innerAlpha
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        }
        canvas.drawBitmap(glowBmp, drawLeft, drawTop, inPaint)
        canvas.restoreToCount(clipLayer)
        glowBmp.recycle()
    }
}
