package com.example.data

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import com.example.model.EmbossType
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Unified 3D Glossy Beveled Emboss renderer.
 *
 * Produces raised 3D surfaces with:
 * - Subpixel-accurate distance-field bevel height map & smoothed surface normals
 * - Preserved layer hue with upper-left lit bevel highlights & rich darkened inner bevel walls
 * - Glossy plastic/gel specular highlights & curved upper-edge specular sheen
 * - Self-colored raised 3D outer depth extrusion & dimensional blurred contact shadow
 *
 * Driven exclusively by 5 user controls: Depth, Bevel, Highlight, Shadow, Gloss.
 */
object Emboss3DRenderer {

    data class EmbossResult(
        val bitmap: Bitmap,
        val padPx: Int
    )

    fun computePadPx(depth: Float, effectScale: Float = 1f): Float {
        val d = (depth.coerceIn(0f, 100f) / 100f)
        if (d <= 0.001f) return 4f * effectScale
        val extrudePx = d * 9f * effectScale
        val shadowOffsetPx = d * 11.5f * effectScale
        val shadowBlurPx = (1.5f + d * 5.5f) * effectScale
        return ceil(extrudePx + shadowOffsetPx + shadowBlurPx * 1.45f + 6f * effectScale)
            .coerceIn(4f, 320f)
    }

    fun applyGlossyBeveledEmboss(
        sourceBmp: Bitmap,
        depth: Float,
        bevel: Float,
        highlight: Float,
        shadow: Float,
        gloss: Float,
        embossType: EmbossType = EmbossType.TYPE_1,
        effectScale: Float = 1f,
        maxOutputDim: Int = 2400
    ): EmbossResult {
        val w = sourceBmp.width.coerceAtLeast(1)
        val h = sourceBmp.height.coerceAtLeast(1)

        val depthNorm = (depth.coerceIn(0f, 100f) / 100f)
        val bevelNorm = (bevel.coerceIn(0f, 100f) / 100f)
        val hlNorm = highlight.coerceIn(0f, 1f)
        val shNorm = shadow.coerceIn(0f, 1f)
        val glossNorm = gloss.coerceIn(0f, 1f)

        val rawPad = computePadPx(depth, effectScale).roundToInt()
        val safeMaxDim = maxOutputDim.coerceIn(max(w, h), 4096)
        val maxAllowedPad = ((safeMaxDim - max(w, h)) / 2).coerceAtLeast(0)
        val padInt = rawPad.coerceIn(0, maxAllowedPad)

        val outW = (w + padInt * 2).coerceIn(1, safeMaxDim)
        val outH = (h + padInt * 2).coerceIn(1, safeMaxDim)

        val srcPixels = IntArray(w * h)
        sourceBmp.getPixels(srcPixels, 0, w, 0, 0, w, h)

        // Find tight opaque bounds so large transparent margins cost zero distance-field work.
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if ((srcPixels[row + x] ushr 24) > 3) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        if (maxX < minX || maxY < minY) {
            val emptyOut = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            return EmbossResult(emptyOut, padInt)
        }

        val cw = maxX - minX + 1
        val ch = maxY - minY + 1
        val pw = cw + 4
        val ph = ch + 4
        val pLen = pw * ph

        // 1. Subpixel-initialized 2-pass Chamfer 3-4 distance transform
        val dist = FloatArray(pLen)
        for (y in 0 until ch) {
            val srcRow = (minY + y) * w + minX
            val dstRow = (y + 2) * pw + 2
            for (x in 0 until cw) {
                val a = (srcPixels[srcRow + x] ushr 24) and 0xFF
                dist[dstRow + x] = when {
                    a >= 250 -> 1_000_000f
                    a > 0 -> a / 255f
                    else -> 0f
                }
            }
        }

        for (y in 1 until ph - 1) {
            val r = y * pw
            val ru = (y - 1) * pw
            for (x in 1 until pw - 1) {
                val idx = r + x
                var d = dist[idx]
                if (d > 0f) {
                    val dUp = dist[ru + x] + 1f
                    val dLeft = dist[idx - 1] + 1f
                    val dUL = dist[ru + x - 1] + 1.4142135f
                    val dUR = dist[ru + x + 1] + 1.4142135f
                    if (dUp < d) d = dUp
                    if (dLeft < d) d = dLeft
                    if (dUL < d) d = dUL
                    if (dUR < d) d = dUR
                    dist[idx] = d
                }
            }
        }

        var maxDist = 1f
        for (y in ph - 2 downTo 1) {
            val r = y * pw
            val rd = (y + 1) * pw
            for (x in pw - 2 downTo 1) {
                val idx = r + x
                var d = dist[idx]
                if (d > 0f) {
                    val dDown = dist[rd + x] + 1f
                    val dRight = dist[idx + 1] + 1f
                    val dDR = dist[rd + x + 1] + 1.4142135f
                    val dDL = dist[rd + x - 1] + 1.4142135f
                    if (dDown < d) d = dDown
                    if (dRight < d) d = dRight
                    if (dDR < d) d = dDR
                    if (dDL < d) d = dDL
                    dist[idx] = d
                    if (d < 500_000f && d > maxDist) {
                        maxDist = d
                    }
                }
            }
        }

        // 2. Build curved 3D height field tailored per EmbossType
        val bevelRadius = when (embossType) {
            EmbossType.TYPE_1 -> if (bevelNorm <= 0.005f) {
                0.001f
            } else {
                max(2.2f * effectScale, maxDist * (0.18f + 0.82f * bevelNorm))
            }
            EmbossType.TYPE_2 -> {
                // Inflated balloon/puff dome curves smoothly across most of the stroke even at mid bevel
                max(3.6f * effectScale, maxDist * (0.42f + 0.58f * bevelNorm))
            }
            EmbossType.TYPE_3 -> {
                // Liquid gel dome has a fuller rounded top with crisp curved edge lip
                max(3.0f * effectScale, maxDist * (0.30f + 0.70f * bevelNorm))
            }
        }

        val heightA = FloatArray(pLen)
        val heightB = FloatArray(pLen)
        val tMap = FloatArray(pLen)

        if (bevelRadius > 0.01f) {
            for (i in 0 until pLen) {
                val d = dist[i]
                if (d > 0f) {
                    val t = (d / bevelRadius).coerceIn(0f, 1f)
                    tMap[i] = t
                    val oneMinusT = 1f - t
                    val cushion = sqrt((1f - oneMinusT * oneMinusT).coerceIn(0f, 1f))
                    val smooth = t * t * (3f - 2f * t)
                    heightA[i] = when (embossType) {
                        EmbossType.TYPE_1 -> (0.68f * cushion + 0.32f * smooth) * bevelRadius
                        EmbossType.TYPE_2 -> {
                            // Deep round spherical puff dome
                            val dome = sin(t * PI * 0.5).toFloat().pow(0.76f)
                            (0.55f * dome + 0.45f * cushion) * bevelRadius * 1.15f
                        }
                        EmbossType.TYPE_3 -> {
                            // Liquid bubble dome with steep outer meniscus and smooth convex crown
                            val gel = cushion.pow(0.68f)
                            (0.80f * gel + 0.20f * smooth) * bevelRadius * 1.05f
                        }
                    }
                }
            }

            // Two quick 3x3 smoothing passes (extra pass for ultra-smooth balloon/gel curves)
            smoothHeight3x3(heightA, heightB, pw, ph)
            smoothHeight3x3(heightB, heightA, pw, ph)
            if (embossType != EmbossType.TYPE_1) {
                smoothHeight3x3(heightA, heightB, pw, ph)
                smoothHeight3x3(heightB, heightA, pw, ph)
            }
        }

        // 3. Shade foreground pixels with normal-based 3D diffuse bevel + glossy specular sheen
        // Studio top-left light vector
        val lx = -0.55f
        val ly = -0.68f
        val lz = 0.4847f
        // Half vector normalize(L + (0, 0, 1))
        val hxRaw = lx
        val hyRaw = ly
        val hzRaw = lz + 1f
        val hLen = sqrt(hxRaw * hxRaw + hyRaw * hyRaw + hzRaw * hzRaw)
        val hx = hxRaw / hLen
        val hy = hyRaw / hLen
        val hz = hzRaw / hLen

        val shininess = when (embossType) {
            EmbossType.TYPE_1 -> 10f + glossNorm * 44f
            EmbossType.TYPE_2 -> 14f + glossNorm * 34f
            EmbossType.TYPE_3 -> 28f + glossNorm * 68f
        }
        val slopeScale = when (embossType) {
            EmbossType.TYPE_1 -> (0.55f + 1.35f * bevelNorm) * (0.65f + 0.35f * depthNorm)
            EmbossType.TYPE_2 -> (0.85f + 1.45f * bevelNorm) * (0.72f + 0.28f * depthNorm)
            EmbossType.TYPE_3 -> (0.70f + 1.50f * bevelNorm) * (0.68f + 0.32f * depthNorm)
        }
        val litPixels = IntArray(cw * ch)
        val darkExtrudePixels = IntArray(cw * ch)

        val extrudeDarken = (0.48f + 0.36f * shNorm).coerceIn(0.25f, 0.88f)
        val extrudeKeep = 1f - extrudeDarken

        for (y in 0 until ch) {
            val srcRow = (minY + y) * w + minX
            val pRow = (y + 2) * pw + 2
            val outRow = y * cw
            for (x in 0 until cw) {
                val argb = srcPixels[srcRow + x]
                val a = (argb ushr 24) and 0xFF
                if (a == 0) continue

                val r0 = (argb ushr 16) and 0xFF
                val g0 = (argb ushr 8) and 0xFF
                val b0 = argb and 0xFF

                // Precompute darkened self-colored pixel for outer 3D extruded wall
                val er = (r0 * extrudeKeep).roundToInt().coerceIn(0, 255)
                val eg = (g0 * extrudeKeep).roundToInt().coerceIn(0, 255)
                val eb = (b0 * extrudeKeep).roundToInt().coerceIn(0, 255)
                darkExtrudePixels[outRow + x] = (a shl 24) or (er shl 16) or (eg shl 8) or eb

                if (embossType == EmbossType.TYPE_1 && bevelNorm <= 0.005f) {
                    litPixels[outRow + x] = argb
                    continue
                }

                val pIdx = pRow + x
                val gx = (heightA[pIdx + 1] - heightA[pIdx - 1]) * 0.5f * slopeScale
                val gy = (heightA[pIdx + pw] - heightA[pIdx - pw]) * 0.5f * slopeScale
                val nxRaw = -gx
                val nyRaw = -gy
                val nzRaw = 1f
                val nInv = 1f / sqrt(nxRaw * nxRaw + nyRaw * nyRaw + nzRaw * nzRaw)
                val nx = nxRaw * nInv
                val ny = nyRaw * nInv
                val nz = nzRaw * nInv

                val ndotl = nx * lx + ny * ly + nz * lz
                val relLight = ndotl - lz
                val t = tMap[pIdx]

                var rf = r0.toFloat()
                var gf = g0.toFloat()
                var bf = b0.toFloat()

                when (embossType) {
                    EmbossType.TYPE_1 -> {
                        if (relLight > 0f) {
                            val lit = ((relLight / (1f - lz)).coerceIn(0f, 1f)) * hlNorm
                            val tintMix = lit * 0.52f
                            val gain = 1f + lit * 0.28f
                            rf = (rf * gain) + (255f - (rf * gain).coerceAtMost(255f)) * tintMix
                            gf = (gf * gain) + (255f - (gf * gain).coerceAtMost(255f)) * tintMix
                            bf = (bf * gain) + (255f - (bf * gain).coerceAtMost(255f)) * tintMix
                        } else {
                            val dark = ((-relLight / (1f + lz)).coerceIn(0f, 1f)) * shNorm
                            val shade = (1f - dark * 0.72f).coerceIn(0.14f, 1f)
                            rf *= shade
                            gf *= shade
                            bf *= shade
                        }
                        if (glossNorm > 0.01f) {
                            val ndoth = (nx * hx + ny * hy + nz * hz).coerceIn(0f, 1f)
                            val specPrimary = ndoth.pow(shininess) * glossNorm * (0.35f + 0.65f * hlNorm) * 1.18f
                            val specRim = if (t in 0.08f..0.78f && ny < -0.10f && relLight > 0.04f) {
                                val band = sin(((t - 0.08f) / 0.70f) * PI).toFloat().coerceIn(0f, 1f)
                                band * (-ny).coerceIn(0f, 1f) * glossNorm * (0.30f + 0.70f * hlNorm) * 0.52f
                            } else 0f
                            val spec = (specPrimary + specRim).coerceIn(0f, 0.94f)
                            if (spec > 0.005f) {
                                rf += (255f - rf) * spec
                                gf += (255f - gf) * spec
                                bf += (255f - bf) * spec
                            }
                        }
                        if (t < 0.16f && relLight < -0.04f && shNorm > 0.05f) {
                            val rimDark = (1f - (1f - t / 0.16f) * 0.28f * shNorm).coerceIn(0.55f, 1f)
                            rf *= rimDark
                            gf *= rimDark
                            bf *= rimDark
                        }
                    }
                    EmbossType.TYPE_2 -> {
                        // 3D Inflated Balloon / Puff Glossy:
                        // Smooth wrap-around diffuse, plump core illumination, ambient edge darkening, & rounded pill specular highlights
                        val ao = (0.62f + 0.38f * sin(t.coerceIn(0f, 1f) * PI * 0.5).toFloat()).coerceIn(0.5f, 1f)
                        if (relLight > 0f) {
                            val lit = ((relLight / (1f - lz)).coerceIn(0f, 1f)) * hlNorm
                            val tintMix = lit * 0.42f
                            val gain = 1f + lit * 0.25f
                            rf = (rf * gain) + (255f - (rf * gain).coerceAtMost(255f)) * tintMix
                            gf = (gf * gain) + (255f - (gf * gain).coerceAtMost(255f)) * tintMix
                            bf = (bf * gain) + (255f - (bf * gain).coerceAtMost(255f)) * tintMix
                        } else {
                            val dark = ((-relLight / (1f + lz)).coerceIn(0f, 1f)) * shNorm
                            val shade = (1f - dark * 0.76f).coerceIn(0.16f, 1f) * (1f - (1f - ao) * shNorm * 0.55f)
                            rf *= shade
                            gf *= shade
                            bf *= shade
                        }
                        // Soft bounced skylight along bottom edge so balloon looks 3D-lit from all sides
                        if (ny > 0.35f && t < 0.45f) {
                            val bounce = ((ny - 0.35f) / 0.65f).coerceIn(0f, 1f) * hlNorm * 0.22f
                            rf += (255f - rf) * bounce
                            gf += (255f - gf) * bounce
                            bf += (255f - bf) * bounce
                        }
                        if (glossNorm > 0.01f) {
                            val ndoth = (nx * hx + ny * hy + nz * hz).coerceIn(0f, 1f)
                            // Broad plastic balloon sheen + sharp white capsule highlight
                            val specWide = ndoth.pow((shininess * 0.45f).coerceAtLeast(5f)) * glossNorm * (0.25f + 0.55f * hlNorm) * 0.55f
                            val specSharp = ndoth.pow(shininess * 1.45f) * glossNorm * (0.40f + 0.60f * hlNorm) * 1.25f
                            val crestSheen = if (t in 0.22f..0.85f && ny < -0.14f) {
                                val band = sin(((t - 0.22f) / 0.63f) * PI).toFloat().coerceIn(0f, 1f)
                                band * (-ny).coerceIn(0f, 1f) * glossNorm * 0.48f
                            } else 0f
                            val spec = (specWide + specSharp + crestSheen).coerceIn(0f, 0.96f)
                            if (spec > 0.005f) {
                                rf += (255f - rf) * spec
                                gf += (255f - gf) * spec
                                bf += (255f - bf) * spec
                            }
                        }
                    }
                    EmbossType.TYPE_3 -> {
                        // 3D Liquid Gel / Bubble Dome:
                        // Crisp clear-coat specular reflection streaks + deep saturated candy body + lower rim bounce
                        if (relLight > 0f) {
                            val lit = ((relLight / (1f - lz)).coerceIn(0f, 1f)) * hlNorm
                            val gain = 1f + lit * 0.20f
                            val tintMix = lit * 0.28f
                            rf = (rf * gain) + (255f - (rf * gain).coerceAtMost(255f)) * tintMix
                            gf = (gf * gain) + (255f - (gf * gain).coerceAtMost(255f)) * tintMix
                            bf = (bf * gain) + (255f - (bf * gain).coerceAtMost(255f)) * tintMix
                        } else {
                            val dark = ((-relLight / (1f + lz)).coerceIn(0f, 1f)) * shNorm
                            val shade = (1f - dark * 0.82f).coerceIn(0.12f, 1f)
                            rf *= shade
                            gf *= shade
                            bf *= shade
                        }
                        if (glossNorm > 0.01f) {
                            val ndoth = (nx * hx + ny * hy + nz * hz).coerceIn(0f, 1f)
                            // Tight mirror-like clear-coat bubble reflection
                            val specMirror = ndoth.pow(shininess) * glossNorm * (0.45f + 0.55f * hlNorm) * 1.45f
                            // Crisp upper-edge liquid rim streak
                            val upperRibbon = if (t in 0.06f..0.46f && ny < -0.22f && relLight > 0.02f) {
                                val band = sin(((t - 0.06f) / 0.40f) * PI).toFloat().coerceIn(0f, 1f)
                                band.pow(1.6f) * (-ny).coerceIn(0f, 1f) * glossNorm * (0.45f + 0.55f * hlNorm) * 0.78f
                            } else 0f
                            // Subtle lower-right liquid internal reflection
                            val lowerBounce = if (t in 0.10f..0.42f && ny > 0.30f && nx > 0.12f) {
                                val band = sin(((t - 0.10f) / 0.32f) * PI).toFloat().coerceIn(0f, 1f)
                                band * glossNorm * 0.32f
                            } else 0f
                            val spec = (specMirror + upperRibbon + lowerBounce).coerceIn(0f, 0.97f)
                            if (spec > 0.005f) {
                                rf += (255f - rf) * spec
                                gf += (255f - gf) * spec
                                bf += (255f - bf) * spec
                            }
                        }
                        // Crisp dark candy edge separation
                        if (t < 0.14f && shNorm > 0.05f) {
                            val edgeDeepen = (1f - (1f - t / 0.14f) * 0.34f * shNorm).coerceIn(0.45f, 1f)
                            rf *= edgeDeepen
                            gf *= edgeDeepen
                            bf *= edgeDeepen
                        }
                    }
                }

                val rr = rf.roundToInt().coerceIn(0, 255)
                val gg = gf.roundToInt().coerceIn(0, 255)
                val bb = bf.roundToInt().coerceIn(0, 255)
                litPixels[outRow + x] = (a shl 24) or (rr shl 16) or (gg shl 8) or bb
            }
        }

        val litCropBmp = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888).apply {
            setPixels(litPixels, 0, cw, 0, 0, cw, ch)
        }
        val extrudeCropBmp = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888).apply {
            setPixels(darkExtrudePixels, 0, cw, 0, 0, cw, ch)
        }

        // 4. Composite final bitmap: Dimensional Shadow -> Raised 3D Outer Depth Wall -> Glossy Beveled Face
        val result = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val baseX = (padInt + minX).toFloat()
        val baseY = (padInt + minY).toFloat()

        // Direction opposite top-left light -> bottom-right (+0.68, +0.73)
        val dirX = 0.68f
        val dirY = 0.73f

        if (depthNorm > 0.005f) {
            val shadowAlpha = (shNorm * 0.62f * 255f).roundToInt().coerceIn(0, 255)
            if (shadowAlpha > 2) {
                val alphaMask = litCropBmp.extractAlpha()
                val shadowOffset = depthNorm * 11.5f * effectScale
                val shadowBlur = ((1.5f + depthNorm * 5.5f) * effectScale).coerceIn(1f, 64f)
                val shPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    color = Color.BLACK
                    alpha = shadowAlpha
                    maskFilter = BlurMaskFilter(shadowBlur, BlurMaskFilter.Blur.NORMAL)
                }
                canvas.drawBitmap(
                    alphaMask,
                    baseX + dirX * shadowOffset,
                    baseY + dirY * shadowOffset,
                    shPaint
                )
                alphaMask.recycle()
            }

            val extrudeDist = depthNorm * 8.5f * effectScale
            if (extrudeDist > 0.35f) {
                val steps = ceil(extrudeDist / (1.15f * effectScale.coerceAtLeast(0.5f)))
                    .toInt()
                    .coerceIn(2, 24)
                val extrudePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                for (i in steps downTo 1) {
                    val frac = i.toFloat() / steps.toFloat()
                    // Slightly darken deeper slices for true 3D thickness shading
                    val sliceDarken = (frac * 0.35f * shNorm).coerceIn(0f, 0.45f)
                    if (sliceDarken > 0.02f) {
                        val mult = ((1f - sliceDarken) * 255f).roundToInt().coerceIn(120, 255)
                        extrudePaint.colorFilter = PorterDuffColorFilter(
                            Color.rgb(mult, mult, mult),
                            PorterDuff.Mode.MULTIPLY
                        )
                    } else {
                        extrudePaint.colorFilter = null
                    }
                    canvas.drawBitmap(
                        extrudeCropBmp,
                        baseX + dirX * extrudeDist * frac,
                        baseY + dirY * extrudeDist * frac,
                        extrudePaint
                    )
                }
            }
        }

        // Foreground lit beveled & glossy face
        canvas.drawBitmap(
            litCropBmp,
            baseX,
            baseY,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        )

        litCropBmp.recycle()
        extrudeCropBmp.recycle()

        return EmbossResult(result, padInt)
    }

    private fun smoothHeight3x3(src: FloatArray, dst: FloatArray, pw: Int, ph: Int) {
        for (y in 1 until ph - 1) {
            val r = y * pw
            val ru = (y - 1) * pw
            val rd = (y + 1) * pw
            for (x in 1 until pw - 1) {
                val idx = r + x
                if (src[idx] <= 0f) {
                    dst[idx] = 0f
                } else {
                    dst[idx] = (
                        src[ru + x - 1] + 2f * src[ru + x] + src[ru + x + 1] +
                            2f * src[idx - 1] + 4f * src[idx] + 2f * src[idx + 1] +
                            src[rd + x - 1] + 2f * src[rd + x] + src[rd + x + 1]
                        ) * (1f / 16f)
                }
            }
        }
    }
}
