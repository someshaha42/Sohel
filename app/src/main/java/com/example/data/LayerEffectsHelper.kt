package com.example.data

import android.graphics.Bitmap
import android.graphics.BlendMode as AndroidBlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import com.example.model.CornerPinOffsets
import com.example.model.EmbossStyleType
import com.example.model.GlowStyleType
import com.example.model.ImageCropRect
import com.example.model.ImageCropShape
import com.example.model.Layer3DTransform
import com.example.model.LayerAccentMode
import com.example.model.LayerBlendMode
import com.example.model.LayerEffectStyle
import com.example.model.LayerFillStyle
import com.example.model.ShadowColorMode
import com.example.model.ShadowStyleType
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shared rendering helpers for Layer Blend Modes, Fill Color/Media (SRC_ATOP),
 * outer Stroke & Drop Shadow, Puppet Mesh deformation (drawBitmapMesh),
 * and Universal Live-State Crop clipping.
 * Ensures live preview canvas and exported PNG/JPG output match identically.
 */
object LayerEffectsHelper {

    data class EffectBitmapResult(
        val bitmap: Bitmap,
        val padPx: Float,
        val recycledSource: Boolean
    )

    /**
     * Scans opaque pixels (alpha > 8) inside [cropNorm] + [cropShape] of [bmp] on a bounded sample grid
     * and returns the tight normalized bounding rect inside [0f..1f]. Falls back cleanly to full 0..1
     * when the bitmap is uniform/fully transparent.
     */
    fun computeTightOpaqueBoundsNorm(
        bmp: Bitmap,
        cropNorm: ImageCropRect = ImageCropRect(),
        cropShape: ImageCropShape = ImageCropShape.RECTANGLE
    ): RectF {
        if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return RectF(0f, 0f, 1f, 1f)
        val norm = cropNorm.normalized()
        val srcL = (norm.left * bmp.width).roundToInt().coerceIn(0, bmp.width - 1)
        val srcT = (norm.top * bmp.height).roundToInt().coerceIn(0, bmp.height - 1)
        val srcR = (norm.right * bmp.width).roundToInt().coerceIn(srcL + 1, bmp.width)
        val srcB = (norm.bottom * bmp.height).roundToInt().coerceIn(srcT + 1, bmp.height)
        val cw = (srcR - srcL).coerceAtLeast(1)
        val ch = (srcB - srcT).coerceAtLeast(1)

        val grid = 96
        val stepX = max(1, cw / grid)
        val stepY = max(1, ch / grid)
        var minNx = 1f
        var minNy = 1f
        var maxNx = 0f
        var maxNy = 0f
        var found = false

        var y = srcT
        while (y < srcB) {
            val ny = (y - srcT).toFloat() / ch.toFloat()
            var x = srcL
            while (x < srcR) {
                val nx = (x - srcL).toFloat() / cw.toFloat()
                val insideShape = if (cropShape == ImageCropShape.CIRCLE) {
                    val dx = nx - 0.5f
                    val dy = ny - 0.5f
                    (dx * dx + dy * dy) <= 0.255f
                } else true
                if (insideShape && android.graphics.Color.alpha(bmp.getPixel(x, y)) > 8) {
                    found = true
                    if (nx < minNx) minNx = nx
                    if (nx > maxNx) maxNx = nx
                    if (ny < minNy) minNy = ny
                    if (ny > maxNy) maxNy = ny
                }
                x += stepX
            }
            y += stepY
        }
        if (!found) return RectF(0f, 0f, 1f, 1f)
        val padX = (stepX.toFloat() / cw.toFloat()).coerceAtLeast(1f / grid.toFloat())
        val padY = (stepY.toFloat() / ch.toFloat()).coerceAtLeast(1f / grid.toFloat())
        val l = (minNx - padX).coerceIn(0f, 0.96f)
        val t = (minNy - padY).coerceIn(0f, 0.96f)
        val r = (maxNx + padX).coerceIn(l + 0.04f, 1f)
        val b = (maxNy + padY).coerceIn(t + 0.04f, 1f)
        return RectF(l, t, r, b)
    }

    fun toPorterDuffMode(blend: LayerBlendMode): PorterDuff.Mode {
        return when (blend) {
            LayerBlendMode.NORMAL -> PorterDuff.Mode.SRC_OVER
            LayerBlendMode.MULTIPLY -> PorterDuff.Mode.MULTIPLY
            LayerBlendMode.SCREEN -> PorterDuff.Mode.SCREEN
            LayerBlendMode.OVERLAY -> PorterDuff.Mode.OVERLAY
            LayerBlendMode.DARKEN -> PorterDuff.Mode.DARKEN
            LayerBlendMode.LIGHTEN -> PorterDuff.Mode.LIGHTEN
            LayerBlendMode.ADD -> PorterDuff.Mode.ADD
            LayerBlendMode.DIFFERENCE -> PorterDuff.Mode.XOR
        }
    }

    fun applyBlendModeToPaint(paint: Paint, blend: LayerBlendMode, alphaInt: Int = 255): Paint {
        paint.alpha = alphaInt.coerceIn(0, 255)
        if (blend == LayerBlendMode.NORMAL) {
            paint.xfermode = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                paint.blendMode = AndroidBlendMode.SRC_OVER
            }
            return paint
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            paint.blendMode = when (blend) {
                LayerBlendMode.NORMAL -> AndroidBlendMode.SRC_OVER
                LayerBlendMode.MULTIPLY -> AndroidBlendMode.MULTIPLY
                LayerBlendMode.SCREEN -> AndroidBlendMode.SCREEN
                LayerBlendMode.OVERLAY -> AndroidBlendMode.OVERLAY
                LayerBlendMode.DARKEN -> AndroidBlendMode.DARKEN
                LayerBlendMode.LIGHTEN -> AndroidBlendMode.LIGHTEN
                LayerBlendMode.ADD -> AndroidBlendMode.PLUS
                LayerBlendMode.DIFFERENCE -> AndroidBlendMode.DIFFERENCE
            }
        } else {
            paint.xfermode = PorterDuffXfermode(toPorterDuffMode(blend))
        }
        return paint
    }

    /**
     * Composites [sourceBmp] with [fillStyle], optional [fillMediaBmp], and outer [effectStyle]
     * (when [applyOuterStrokeAndShadow] is true — set to false for TextLayer when crisp vector stroke/shadow
     * was already drawn by FontRenderEngine).
     * Returns an ARGB_8888 bitmap plus uniform pixel padding around its nominal rect.
     */
    fun applyFillAndOuterEffects(
        sourceBmp: Bitmap,
        fillStyle: LayerFillStyle,
        fillMediaBmp: Bitmap?,
        effectStyle: LayerEffectStyle,
        applyOuterStrokeAndShadow: Boolean,
        effectScale: Float = 1f,
        maxOutputDim: Int = 2400
    ): EffectBitmapResult {
        val hasFill = fillStyle.hasFill()
        val hasStroke = applyOuterStrokeAndShadow && effectStyle.strokeWidth > 0.05f
        val hasGlow = applyOuterStrokeAndShadow &&
            effectStyle.glowEnabled &&
            android.graphics.Color.alpha(effectStyle.glowColorArgb.toInt()) > 0
        val accent = effectStyle.accent
        val hasAccent = applyOuterStrokeAndShadow && accent.isEnabled()

        if (!hasFill && !hasStroke && !hasGlow && !hasAccent) {
            return EffectBitmapResult(sourceBmp, padPx = 0f, recycledSource = false)
        }

        val w = sourceBmp.width.coerceAtLeast(1)
        val h = sourceBmp.height.coerceAtLeast(1)
        val safeMaxDim = maxOutputDim.coerceIn(maxOf(w, h).coerceAtLeast(1), 4096)
        val strokePx = if (hasStroke) (effectStyle.strokeWidth * effectScale).coerceIn(1f, 120f) else 0f
        val spreadRatio = effectStyle.glowSpread.coerceIn(0f, 100f) / 100f
        val sizeBasePx = effectStyle.glowSize.coerceIn(0f, 100f) * 0.72f * effectScale
        val spreadPx = if (hasGlow) {
            spreadRatio * (max(sizeBasePx, 12f * effectScale) * 0.65f + 10f * effectScale)
        } else 0f
        val glowBlurPx = if (hasGlow) {
            (sizeBasePx * (1f - spreadRatio * 0.25f) + 4f * effectScale).coerceIn(1.5f, 110f)
        } else 0f
        val glowPad = if (hasGlow) spreadPx + glowBlurPx * 1.45f + 8f else 0f
        val accentOutlinePx = if (hasAccent && (accent.mode == LayerAccentMode.OUTLINE || accent.mode == LayerAccentMode.REVERSE_OUTLINE)) {
            if (accent.mode == LayerAccentMode.OUTLINE && accent.outlineWidth <= 0.05f) 0f
            else (accent.outlineWidth * effectScale).coerceIn(0.5f, 120f)
        } else 0f
        val accentBgPadPx = if (hasAccent && (accent.mode == LayerAccentMode.BACKGROUND || accent.mode == LayerAccentMode.REVERSE_BACKGROUND)) {
            if (accent.mode == LayerAccentMode.BACKGROUND) {
                (accent.bgPadding * effectScale).coerceIn(0f, 280f)
            } else {
                (accent.bgPadding * effectScale).coerceIn(2f, 240f)
            }
        } else 0f
        val accentPad = when {
            !hasAccent -> 0f
            accent.mode == LayerAccentMode.OUTLINE || accent.mode == LayerAccentMode.REVERSE_OUTLINE ->
                accentOutlinePx * 1.45f + 4f
            accent.mode == LayerAccentMode.BACKGROUND || accent.mode == LayerAccentMode.REVERSE_BACKGROUND ->
                accentBgPadPx.coerceAtLeast(0f) + 8f
            accent.mode == LayerAccentMode.SHADOW -> {
                val dist = (accent.shadowDistance.coerceIn(0f, 200f) / 100f) * 28f * effectScale
                val blur = (accent.shadowBlur * effectScale).coerceIn(1f, 90f)
                val extraDist = when (accent.shadowStyleType) {
                    ShadowStyleType.LONG_SHADOW -> dist * 1.4f
                    ShadowStyleType.PERSPECTIVE -> dist * 1.25f
                    else -> 0f
                }
                dist + blur * 1.5f + extraDist + 8f
            }
            accent.mode == LayerAccentMode.EMBOSS -> {
                if (accent.embossStyleType == EmbossStyleType.INNER_EMBOSS ||
                    accent.embossStyleType == EmbossStyleType.INNER_DEBOSS
                ) {
                    0f
                } else {
                    val embDepth = (accent.embossDepth.coerceIn(0f, 200f) / 100f) * 14f * effectScale
                    val embSmooth = (accent.embossSmoothness * effectScale).coerceIn(0f, 30f)
                    embDepth * 1.5f + embSmooth * 2f + 8f
                }
            }
            accent.mode == LayerAccentMode.GLOW -> {
                if (accent.glowStyleType == GlowStyleType.INNER_GLOW) {
                    0f
                } else {
                    val intensity = (accent.glowTabIntensity.coerceIn(0f, 200f) / 100f)
                    val blurBase = accent.glowTabBlur.coerceIn(1f, 100f) * effectScale * (0.65f + intensity * 0.6f)
                    val styleMult = when (accent.glowStyleType) {
                        GlowStyleType.NEON_GLOW -> 1.45f
                        GlowStyleType.SOFT_GLOW -> 1.25f
                        else -> 1.0f
                    }
                    blurBase * styleMult * 1.6f + 10f
                }
            }
            accent.mode == LayerAccentMode.THREE_D ->
                (accent.threeDDepth.coerceAtLeast(0f) + accent.threeDBlur.coerceAtLeast(0f) * 1.45f + 8f) * effectScale
            else -> 0f
        }
        val maxAllowedPad = ((safeMaxDim - maxOf(w, h)) / 2).coerceAtLeast(0)
        val pad = ceil(maxOf(strokePx * 1.35f, glowPad, accentPad)).coerceIn(0f, 480f)
        val padInt = pad.roundToInt().coerceAtMost(maxAllowedPad)

        val outW = (w + padInt * 2).coerceIn(1, safeMaxDim)
        val outH = (h + padInt * 2).coerceIn(1, safeMaxDim)
        val result = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val nomLeft = padInt.toFloat()
        val nomTop = padInt.toFloat()

        // 1. Optional Filled Interior Bitmap (preserving source alpha)
        val filledSrc: Bitmap = if (hasFill) {
            val tmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val fc = Canvas(tmp)
            val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
            val sc = fc.saveLayer(rect, null)
            fc.drawBitmap(sourceBmp, 0f, 0f, null)

            fillStyle.fillColorArgb?.let { colArgb ->
                val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colArgb.toInt()
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                }
                fc.drawRect(rect, cp)
            }

            if (fillMediaBmp != null && !fillMediaBmp.isRecycled) {
                val mediaPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                }
                val mw = fillMediaBmp.width.coerceAtLeast(1).toFloat()
                val mh = fillMediaBmp.height.coerceAtLeast(1).toFloat()
                val coverScale = max(w / mw, h / mh)
                val m = Matrix().apply {
                    postTranslate(-mw * 0.5f, -mh * 0.5f)
                    postScale(coverScale * fillStyle.fillMediaScale, coverScale * fillStyle.fillMediaScale)
                    postRotate(fillStyle.fillMediaRotationDeg)
                    postTranslate(
                        w * (0.5f + fillStyle.fillMediaOffsetX),
                        h * (0.5f + fillStyle.fillMediaOffsetY)
                    )
                }
                fc.drawBitmap(fillMediaBmp, m, mediaPaint)
            }
            fc.restoreToCount(sc)
            tmp
        } else {
            sourceBmp
        }

        val alphaMask = if (hasStroke || hasGlow || hasAccent) filledSrc.extractAlpha() else null

        // 2. KineMaster-style 360-degree Outer Glow (Spread dilation + Size blur) behind contour
        if (hasGlow && alphaMask != null) {
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                color = effectStyle.glowColorArgb.toInt()
                maskFilter = BlurMaskFilter(glowBlurPx, BlurMaskFilter.Blur.NORMAL)
            }
            if (spreadPx > 0.75f) {
                val expandInt = ceil(spreadPx).roundToInt().coerceIn(1, maxAllowedPad.coerceAtLeast(1).coerceAtMost(240))
                val dilatedW = (w + expandInt * 2).coerceIn(1, safeMaxDim)
                val dilatedH = (h + expandInt * 2).coerceIn(1, safeMaxDim)
                val dilatedMask = Bitmap.createBitmap(dilatedW, dilatedH, Bitmap.Config.ALPHA_8)
                val dc = Canvas(dilatedMask)
                val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val ringSteps = 16
                for (i in 0 until ringSteps) {
                    val angle = (2.0 * Math.PI * i) / ringSteps
                    val ox = (Math.cos(angle) * spreadPx).toFloat()
                    val oy = (Math.sin(angle) * spreadPx).toFloat()
                    dc.drawBitmap(alphaMask, expandInt + ox, expandInt + oy, stampPaint)
                }
                if (spreadPx > 5f) {
                    val midR = spreadPx * 0.55f
                    for (i in 0 until 8) {
                        val angle = (2.0 * Math.PI * i) / 8.0
                        val ox = (Math.cos(angle) * midR).toFloat()
                        val oy = (Math.sin(angle) * midR).toFloat()
                        dc.drawBitmap(alphaMask, expandInt + ox, expandInt + oy, stampPaint)
                    }
                }
                dc.drawBitmap(alphaMask, expandInt.toFloat(), expandInt.toFloat(), stampPaint)
                canvas.drawBitmap(dilatedMask, nomLeft - expandInt, nomTop - expandInt, glowPaint)
                dilatedMask.recycle()
            } else {
                canvas.drawBitmap(alphaMask, nomLeft, nomTop, glowPaint)
            }
        }

        // 2b. Accent Effects (Outline, Reverse Outline, Background, Reverse Background, Shadow)
        var hideForegroundForReverseAccent = false
        if (hasAccent && alphaMask != null) {
            val accentColorInt = accent.accentColorArgb.toInt()
            when (accent.mode) {
                LayerAccentMode.OUTLINE -> if (accentOutlinePx > 0.05f) {
                    val accentStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        colorFilter = PorterDuffColorFilter(accentColorInt, PorterDuff.Mode.SRC_IN)
                    }
                    val steps = 16
                    for (i in 0 until steps) {
                        val angle = (2.0 * Math.PI * i) / steps
                        val ox = (Math.cos(angle) * accentOutlinePx).toFloat()
                        val oy = (Math.sin(angle) * accentOutlinePx).toFloat()
                        canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, accentStrokePaint)
                    }
                    if (accentOutlinePx > 4f) {
                        val innerR = accentOutlinePx * 0.55f
                        for (i in 0 until 8) {
                            val angle = (2.0 * Math.PI * i) / 8.0
                            val ox = (Math.cos(angle) * innerR).toFloat()
                            val oy = (Math.sin(angle) * innerR).toFloat()
                            canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, accentStrokePaint)
                        }
                    }
                }
                LayerAccentMode.REVERSE_OUTLINE -> {
                    hideForegroundForReverseAccent = true
                    val accentStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        colorFilter = PorterDuffColorFilter(accentColorInt, PorterDuff.Mode.SRC_IN)
                    }
                    val steps = 16
                    for (i in 0 until steps) {
                        val angle = (2.0 * Math.PI * i) / steps
                        val ox = (Math.cos(angle) * accentOutlinePx).toFloat()
                        val oy = (Math.sin(angle) * accentOutlinePx).toFloat()
                        canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, accentStrokePaint)
                    }
                    if (accentOutlinePx > 4f) {
                        val innerR = accentOutlinePx * 0.55f
                        for (i in 0 until 8) {
                            val angle = (2.0 * Math.PI * i) / 8.0
                            val ox = (Math.cos(angle) * innerR).toFloat()
                            val oy = (Math.sin(angle) * innerR).toFloat()
                            canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, accentStrokePaint)
                        }
                    }
                    val revFillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        colorFilter = PorterDuffColorFilter(contrastingFillForAccent(accentColorInt), PorterDuff.Mode.SRC_IN)
                    }
                    canvas.drawBitmap(filledSrc, nomLeft, nomTop, revFillPaint)
                }
                LayerAccentMode.BACKGROUND -> {
                    var left = nomLeft - accentBgPadPx
                    var top = nomTop - accentBgPadPx
                    var right = nomLeft + w + accentBgPadPx
                    var bottom = nomTop + h + accentBgPadPx
                    if (right - left < 4f) {
                        val mid = (left + right) * 0.5f
                        left = mid - 2f; right = mid + 2f
                    }
                    if (bottom - top < 4f) {
                        val mid = (top + bottom) * 0.5f
                        top = mid - 2f; bottom = mid + 2f
                    }
                    val bgRect = RectF(left, top, right, bottom)
                    val corner = (accent.bgCornerRadius * effectScale).coerceIn(0f, min(bgRect.width(), bgRect.height()) * 0.5f)
                    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColorInt }
                    canvas.drawRoundRect(bgRect, corner, corner, bgPaint)
                }
                LayerAccentMode.REVERSE_BACKGROUND -> {
                    val dilatedMask = Bitmap.createBitmap(outW, outH, Bitmap.Config.ALPHA_8)
                    val dc = Canvas(dilatedMask)
                    val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    val ringSteps = 16
                    for (i in 0 until ringSteps) {
                        val angle = (2.0 * Math.PI * i) / ringSteps
                        val ox = (Math.cos(angle) * accentBgPadPx).toFloat()
                        val oy = (Math.sin(angle) * accentBgPadPx).toFloat()
                        dc.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, stampPaint)
                    }
                    if (accentBgPadPx > 5f) {
                        val midR = accentBgPadPx * 0.55f
                        for (i in 0 until 8) {
                            val angle = (2.0 * Math.PI * i) / 8.0
                            val ox = (Math.cos(angle) * midR).toFloat()
                            val oy = (Math.sin(angle) * midR).toFloat()
                            dc.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, stampPaint)
                        }
                    }
                    dc.drawBitmap(alphaMask, nomLeft, nomTop, stampPaint)

                    val smoothRad = (accent.bgCornerRadius * effectScale * 0.35f).coerceIn(0f, 24f)
                    if (smoothRad > 1.2f) {
                        val blurredTmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                        val bc = Canvas(blurredTmp)
                        val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            color = Color.BLACK
                            maskFilter = BlurMaskFilter(smoothRad, BlurMaskFilter.Blur.NORMAL)
                        }
                        bc.drawBitmap(dilatedMask, 0f, 0f, blurPaint)

                        val targetA = Color.alpha(accentColorInt).toFloat()
                        val alphaSlope = 14f * (targetA / 255f)
                        val alphaBias = -1540f * (targetA / 255f)
                        val thresholdPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            colorFilter = ColorMatrixColorFilter(
                                ColorMatrix(
                                    floatArrayOf(
                                        0f, 0f, 0f, 0f, Color.red(accentColorInt).toFloat(),
                                        0f, 0f, 0f, 0f, Color.green(accentColorInt).toFloat(),
                                        0f, 0f, 0f, 0f, Color.blue(accentColorInt).toFloat(),
                                        0f, 0f, 0f, alphaSlope, alphaBias
                                    )
                                )
                            )
                        }
                        canvas.drawBitmap(blurredTmp, 0f, 0f, thresholdPaint)
                        blurredTmp.recycle()
                    } else {
                        val contourPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            colorFilter = PorterDuffColorFilter(accentColorInt, PorterDuff.Mode.SRC_IN)
                        }
                        canvas.drawBitmap(dilatedMask, 0f, 0f, contourPaint)
                    }
                    dilatedMask.recycle()
                }
                LayerAccentMode.SHADOW -> {
                    val distPx = ((accent.shadowDistance.coerceIn(0f, 200f) / 100f) * 28f * effectScale).coerceAtLeast(0f)
                    val baseBlurPx = (accent.shadowBlur * effectScale).coerceIn(1f, 90f)
                    val effectiveBlurPx = when (accent.shadowStyleType) {
                        ShadowStyleType.SOFT_SHADOW -> (baseBlurPx * 1.8f + 4f).coerceIn(2f, 110f)
                        else -> baseBlurPx
                    }
                    val rad = Math.toRadians(accent.shadowAngleDeg.toDouble())
                    val dx = (Math.cos(rad) * distPx).toFloat()
                    val dy = (Math.sin(rad) * distPx).toFloat()
                    val shadowAlpha = (accent.shadowOpacity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
                    val primaryShadowColor = if (accent.shadowColorMode == ShadowColorMode.AUTO) {
                        Color.argb(255, 16, 20, 32)
                    } else {
                        accent.shadowColorArgb.toInt()
                    }
                    val secondaryShadowColor = accent.shadowGradientEndArgb.toInt()

                    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        color = primaryShadowColor
                        alpha = shadowAlpha
                        maskFilter = BlurMaskFilter(effectiveBlurPx, BlurMaskFilter.Blur.NORMAL)
                        if (accent.shadowColorMode == ShadowColorMode.GRADIENT) {
                            shader = LinearGradient(
                                nomLeft, nomTop, nomLeft + w, nomTop + h,
                                primaryShadowColor, secondaryShadowColor,
                                Shader.TileMode.CLAMP
                            )
                        }
                    }

                    when (accent.shadowStyleType) {
                        ShadowStyleType.DROP_SHADOW, ShadowStyleType.SOFT_SHADOW -> {
                            canvas.drawBitmap(alphaMask, nomLeft + dx, nomTop + dy, shadowPaint)
                        }
                        ShadowStyleType.LONG_SHADOW -> {
                            val longDx = dx * 2.1f
                            val longDy = dy * 2.1f
                            val steps = ceil(distPx * 1.5f).toInt().coerceIn(8, 44)
                            for (i in steps downTo 1) {
                                val t = i.toFloat() / steps.toFloat()
                                shadowPaint.alpha = (shadowAlpha * (1f - 0.65f * t)).roundToInt().coerceIn(0, 255)
                                if (accent.shadowColorMode == ShadowColorMode.GRADIENT) {
                                    val c = androidx.core.graphics.ColorUtils.blendARGB(primaryShadowColor, secondaryShadowColor, t)
                                    shadowPaint.shader = null
                                    shadowPaint.color = c
                                }
                                canvas.drawBitmap(alphaMask, nomLeft + longDx * t, nomTop + longDy * t, shadowPaint)
                            }
                        }
                        ShadowStyleType.PERSPECTIVE -> {
                            canvas.save()
                            val pivotX = nomLeft + w * 0.5f
                            val pivotY = nomTop + h * 0.92f
                            canvas.translate(pivotX + dx * 0.45f, pivotY + dy.coerceAtLeast(distPx * 0.35f) * 0.35f)
                            canvas.skew((Math.cos(rad) * 0.55).toFloat(), 0f)
                            canvas.scale(1f, 0.36f)
                            canvas.translate(-pivotX, -pivotY)
                            canvas.drawBitmap(alphaMask, nomLeft, nomTop, shadowPaint)
                            canvas.restore()
                        }
                    }
                }
                LayerAccentMode.EMBOSS -> {
                    val isOuter = accent.embossStyleType == EmbossStyleType.OUTER_EMBOSS ||
                        accent.embossStyleType == EmbossStyleType.OUTER_DEBOSS
                    if (isOuter) {
                        val depthPx = ((accent.embossDepth.coerceIn(0f, 200f) / 100f) * 14f * effectScale).coerceAtLeast(0.75f)
                        val smoothPx = (accent.embossSmoothness.coerceIn(0f, 50f) * effectScale).coerceAtLeast(0.4f)
                        val rad = Math.toRadians(accent.embossAngleDeg.toDouble())
                        val polaritySign = if (accent.embossStyleType == EmbossStyleType.OUTER_EMBOSS) 1f else -1f
                        val lightDx = (Math.cos(rad) * polaritySign).toFloat()
                        val lightDy = (Math.sin(rad) * polaritySign).toFloat()

                        val hlColor = when (accent.embossColorMode) {
                            ShadowColorMode.AUTO -> Color.WHITE
                            else -> accent.embossHighlightColorArgb.toInt()
                        }
                        val shColor = when (accent.embossColorMode) {
                            ShadowColorMode.AUTO -> Color.BLACK
                            ShadowColorMode.SOLID -> contrastingFillForAccent(hlColor)
                            ShadowColorMode.GRADIENT -> accent.embossShadowColorArgb.toInt()
                        }
                        val shAlpha = (accent.embossShadowIntensity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
                        val hlAlpha = (accent.embossHighlightIntensity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)

                        val shPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            color = shColor
                            alpha = shAlpha
                            maskFilter = BlurMaskFilter(smoothPx * 1.2f, BlurMaskFilter.Blur.NORMAL)
                        }
                        canvas.drawBitmap(alphaMask, nomLeft - lightDx * depthPx, nomTop - lightDy * depthPx, shPaint)

                        val hlPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            color = hlColor
                            alpha = hlAlpha
                            maskFilter = BlurMaskFilter(smoothPx * 1.1f, BlurMaskFilter.Blur.NORMAL)
                        }
                        canvas.drawBitmap(alphaMask, nomLeft + lightDx * depthPx * 0.85f, nomTop + lightDy * depthPx * 0.85f, hlPaint)
                    }
                }
                LayerAccentMode.GLOW -> {
                    if (accent.glowStyleType != GlowStyleType.INNER_GLOW) {
                        val intensity = (accent.glowTabIntensity.coerceIn(0f, 200f) / 100f).coerceIn(0f, 2f)
                        val baseBlur = (accent.glowTabBlur.coerceIn(1f, 100f) * effectScale).coerceIn(1.5f, 110f)
                        val primaryGlow = if (accent.glowTabColorMode == ShadowColorMode.AUTO) {
                            Color.argb(255, 30, 107, 255)
                        } else {
                            accent.glowTabColorArgb.toInt()
                        }
                        val secondaryGlow = accent.glowTabGradientEndArgb.toInt()
                        val haloAlpha = (intensity.coerceAtMost(1f) * 235f + 20f).roundToInt().coerceIn(0, 255)

                        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            color = primaryGlow
                            alpha = haloAlpha
                            val radBlur = when (accent.glowStyleType) {
                                GlowStyleType.SOFT_GLOW -> (baseBlur * 1.35f + 4f).coerceIn(2f, 110f)
                                GlowStyleType.NEON_GLOW -> (baseBlur * 1.55f + 5f).coerceIn(2f, 110f)
                                else -> baseBlur
                            }
                            maskFilter = BlurMaskFilter(radBlur, BlurMaskFilter.Blur.NORMAL)
                            if (accent.glowTabColorMode == ShadowColorMode.GRADIENT) {
                                shader = LinearGradient(
                                    nomLeft, nomTop, nomLeft + w, nomTop + h,
                                    primaryGlow, secondaryGlow,
                                    Shader.TileMode.CLAMP
                                )
                            }
                        }
                        canvas.drawBitmap(alphaMask, nomLeft, nomTop, glowPaint)
                        if (accent.glowStyleType == GlowStyleType.NEON_GLOW) {
                            val corePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                                color = Color.WHITE
                                alpha = (haloAlpha * 0.72f).roundToInt().coerceIn(0, 255)
                                maskFilter = BlurMaskFilter((baseBlur * 0.35f).coerceIn(1.5f, 36f), BlurMaskFilter.Blur.NORMAL)
                            }
                            canvas.drawBitmap(alphaMask, nomLeft, nomTop, corePaint)
                        }
                    }
                }
                LayerAccentMode.THREE_D -> {
                    val depthPx = (accent.threeDDepth.coerceIn(0f, 140f) * effectScale)
                    if (depthPx > 0.25f) {
                        val rad = Math.toRadians(accent.threeDAngleDeg.toDouble())
                        val dxUnit = Math.cos(rad).toFloat()
                        val dyUnit = Math.sin(rad).toFloat()
                        val steps = ceil((depthPx / 1.5f).toDouble()).toInt().coerceIn(6, 90)
                        val blurPx = (accent.threeDBlur * effectScale).coerceIn(0f, 60f)
                        val p3d = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            if (blurPx > 0.5f) {
                                maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
                            }
                        }
                        val c1 = accent.threeDColorArgb.toInt() or (0xFF shl 24)
                        val c2 = accent.threeDGradientEndArgb.toInt() or (0xFF shl 24)
                        for (i in steps downTo 1) {
                            val t = i.toFloat() / steps.toFloat()
                            val baseRgb = if (accent.threeDColorMode == com.example.model.ThreeDColorMode.GRADIENT) {
                                androidx.core.graphics.ColorUtils.blendARGB(c1, c2, t)
                            } else {
                                c1
                            }
                            val shade = (accent.threeDDarken * (0.2f + 0.8f * t)).coerceIn(0f, 0.96f)
                            val finalRgb = androidx.core.graphics.ColorUtils.blendARGB(baseRgb, Color.BLACK, shade)
                            p3d.colorFilter = PorterDuffColorFilter(finalRgb, PorterDuff.Mode.SRC_IN)
                            p3d.alpha = (accent.threeDOpacity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
                            canvas.drawBitmap(
                                alphaMask,
                                nomLeft + dxUnit * depthPx * t,
                                nomTop + dyUnit * depthPx * t,
                                p3d
                            )
                        }
                    }
                }
                LayerAccentMode.NONE -> Unit
            }
        }

        // 3. Outer Stroke via radially stepped alpha-tinted stamps
        if (hasStroke && !hideForegroundForReverseAccent && alphaMask != null) {
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = PorterDuffColorFilter(effectStyle.strokeColorArgb.toInt(), PorterDuff.Mode.SRC_IN)
            }
            val steps = 12
            for (i in 0 until steps) {
                val angle = (2.0 * Math.PI * i) / steps
                val ox = (Math.cos(angle) * strokePx).toFloat()
                val oy = (Math.sin(angle) * strokePx).toFloat()
                canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, strokePaint)
            }
            if (strokePx > 4f) {
                val innerR = strokePx * 0.55f
                for (i in 0 until 8) {
                    val angle = (2.0 * Math.PI * i) / 8.0
                    val ox = (Math.cos(angle) * innerR).toFloat()
                    val oy = (Math.sin(angle) * innerR).toFloat()
                    canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, strokePaint)
                }
            }
        }

        // 4. Foreground filled content (omitted for Reverse Outline / Reverse Background cutouts)
        if (!hideForegroundForReverseAccent) {
            canvas.drawBitmap(filledSrc, nomLeft, nomTop, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

            // 4b. Inner Emboss/Deboss & Inner Glow overlay clipped inside foreground alpha
            if (hasAccent && alphaMask != null) {
                if (accent.mode == LayerAccentMode.EMBOSS &&
                    (accent.embossStyleType == EmbossStyleType.INNER_EMBOSS ||
                        accent.embossStyleType == EmbossStyleType.INNER_DEBOSS)
                ) {
                    val depthPx = ((accent.embossDepth.coerceIn(0f, 200f) / 100f) * 10f * effectScale).coerceAtLeast(0.75f)
                    val smoothPx = (accent.embossSmoothness.coerceIn(0f, 50f) * effectScale).coerceAtLeast(0.6f)
                    val rad = Math.toRadians(accent.embossAngleDeg.toDouble())
                    val polaritySign = if (accent.embossStyleType == EmbossStyleType.INNER_EMBOSS) 1f else -1f
                    val ldx = (Math.cos(rad) * polaritySign).toFloat()
                    val ldy = (Math.sin(rad) * polaritySign).toFloat()
                    val hlColor = if (accent.embossColorMode == ShadowColorMode.AUTO) Color.WHITE else accent.embossHighlightColorArgb.toInt()
                    val shColor = when (accent.embossColorMode) {
                        ShadowColorMode.AUTO -> Color.BLACK
                        ShadowColorMode.SOLID -> contrastingFillForAccent(hlColor)
                        ShadowColorMode.GRADIENT -> accent.embossShadowColorArgb.toInt()
                    }
                    val nomRect = RectF(nomLeft, nomTop, nomLeft + w, nomTop + h)

                    fun drawInnerEdgeBevel(tintColor: Int, alphaFrac: Float, dx: Float, dy: Float) {
                        val edgeBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        val ec = Canvas(edgeBmp)
                        ec.drawColor(tintColor)
                        val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                            maskFilter = BlurMaskFilter(smoothPx, BlurMaskFilter.Blur.NORMAL)
                        }
                        ec.drawBitmap(alphaMask, dx, dy, erasePaint)
                        val clipLayer = canvas.saveLayer(nomRect, null)
                        canvas.drawBitmap(alphaMask, nomLeft, nomTop, Paint(Paint.ANTI_ALIAS_FLAG))
                        val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            alpha = (alphaFrac.coerceIn(0f, 1f) * 230f).roundToInt().coerceIn(0, 255)
                            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
                        }
                        canvas.drawBitmap(edgeBmp, nomLeft, nomTop, overlayPaint)
                        canvas.restoreToCount(clipLayer)
                        edgeBmp.recycle()
                    }

                    drawInnerEdgeBevel(shColor, accent.embossShadowIntensity, -ldx * depthPx, -ldy * depthPx)
                    drawInnerEdgeBevel(hlColor, accent.embossHighlightIntensity, ldx * depthPx * 0.85f, ldy * depthPx * 0.85f)
                } else if (accent.mode == LayerAccentMode.GLOW && accent.glowStyleType == GlowStyleType.INNER_GLOW) {
                    val intensity = (accent.glowTabIntensity.coerceIn(0f, 200f) / 100f).coerceIn(0f, 2f)
                    val blurPx = (accent.glowTabBlur.coerceIn(1f, 100f) * effectScale).coerceIn(1.5f, 90f)
                    val c1 = if (accent.glowTabColorMode == ShadowColorMode.AUTO) Color.argb(255, 30, 107, 255) else accent.glowTabColorArgb.toInt()
                    val c2 = accent.glowTabGradientEndArgb.toInt()
                    val glowBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val gc = Canvas(glowBmp)
                    if (accent.glowTabColorMode == ShadowColorMode.GRADIENT) {
                        val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), c1, c2, Shader.TileMode.CLAMP)
                        }
                        gc.drawRect(0f, 0f, w.toFloat(), h.toFloat(), gradPaint)
                    } else {
                        gc.drawColor(c1)
                    }
                    val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                        maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
                    }
                    gc.drawBitmap(alphaMask, 0f, 0f, erasePaint)
                    val nomRect = RectF(nomLeft, nomTop, nomLeft + w, nomTop + h)
                    val clipLayer = canvas.saveLayer(nomRect, null)
                    canvas.drawBitmap(alphaMask, nomLeft, nomTop, Paint(Paint.ANTI_ALIAS_FLAG))
                    val inPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        alpha = (intensity.coerceAtMost(1f) * 235f + 20f).roundToInt().coerceIn(0, 255)
                        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
                    }
                    canvas.drawBitmap(glowBmp, nomLeft, nomTop, inPaint)
                    canvas.restoreToCount(clipLayer)
                    glowBmp.recycle()
                }
            }
        }

        alphaMask?.recycle()

        if (filledSrc !== sourceBmp) {
            filledSrc.recycle()
        }
        return EffectBitmapResult(result, padPx = padInt.toFloat(), recycledSource = false)
    }

    /**
     * Draws [bmp] mapped into [boxW]x[boxH] (with extra margin [padRatioX]/[padRatioY] >= 1f)
     * applying both 4-corner CornerPin/3D perspective and optional smooth Puppet Deformation Mesh.
     */
    fun drawBitmapWithEffectsAndWarp(
        canvas: Canvas,
        bmp: Bitmap,
        boxW: Float,
        boxH: Float,
        transform3D: Layer3DTransform,
        cornerPin: CornerPinOffsets,
        blendMode: LayerBlendMode,
        alphaInt: Int,
        padRatioX: Float = 1f,
        padRatioY: Float = 1f
    ) {
        val paint = applyBlendModeToPaint(
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
            blendMode,
            alphaInt
        )
        if (cornerPin.puppetPins.isNotEmpty()) {
            val cols = 14
            val rows = 14
            val verts = LayerTransformMatrix.buildWarpedMeshVerts(
                cols = cols,
                rows = rows,
                boxW = boxW,
                boxH = boxH,
                transform3D = transform3D,
                cornerPin = cornerPin,
                padRatioX = padRatioX,
                padRatioY = padRatioY
            )
            canvas.drawBitmapMesh(bmp, cols, rows, verts, 0, null, 0, paint)
        } else if (padRatioX > 1.001f || padRatioY > 1.001f) {
            val m = LayerTransformMatrix.buildPaddedBitmapDrawMatrix(
                bitmapWidth = bmp.width,
                bitmapHeight = bmp.height,
                padRatioX = padRatioX,
                padRatioY = padRatioY,
                boxW = boxW,
                boxH = boxH,
                transform3D = transform3D,
                cornerPin = cornerPin
            )
            canvas.drawBitmap(bmp, m, paint)
        } else {
            val m = LayerTransformMatrix.buildBitmapDrawMatrix(
                bitmapWidth = bmp.width,
                bitmapHeight = bmp.height,
                boxW = boxW,
                boxH = boxH,
                transform3D = transform3D,
                cornerPin = cornerPin
            )
            canvas.drawBitmap(bmp, m, paint)
        }
    }

    private fun contrastingFillForAccent(accentColorInt: Int): Int {
        val r = Color.red(accentColorInt)
        val g = Color.green(accentColorInt)
        val b = Color.blue(accentColorInt)
        val luma = 0.299 * r + 0.587 * g + 0.114 * b
        return if (luma >= 128.0) Color.BLACK else Color.WHITE
    }

    fun clipLiveCropRect(
        canvas: Canvas,
        liveCrop: ImageCropRect,
        bounds: LayerTransformMatrix.LocalBounds
    ): Boolean {
        if (liveCrop.isFull()) return false
        val norm = liveCrop.normalized()
        val l = bounds.minX + norm.left * bounds.width
        val t = bounds.minY + norm.top * bounds.height
        val r = bounds.minX + norm.right * bounds.width
        val b = bounds.minY + norm.bottom * bounds.height
        canvas.clipRect(l, t, r, b)
        return true
    }
}
