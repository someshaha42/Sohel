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
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Outer Emboss renderer with 3 independent algorithms driven by:
 *  - intensity (0f..100f): raised depth and lighting/relief strength
 *  - angleDeg  (0f..360f): 360-degree directional lighting & 3D surface shading
 *  - colorArgb (ARGB Long): highlight / outer relief tint color
 */
object Emboss3DRenderer {

    data class EmbossResult(
        val bitmap: Bitmap,
        val padPx: Int
    )

    fun computePadPx(
        embossType: EmbossType,
        intensity: Float,
        effectScale: Float = 1f
    ): Float {
        val intNorm = (intensity.coerceIn(0f, 100f) / 100f)
        if (intNorm <= 0.001f) return 4f * effectScale
        return when (embossType) {
            EmbossType.OUTER_EMBOSS_3D -> {
                val extrudePx = intNorm * 10.5f * effectScale
                val shadowOffsetPx = intNorm * 12.5f * effectScale
                val shadowBlurPx = (1.5f + intNorm * 6.0f) * effectScale
                ceil(extrudePx + shadowOffsetPx + shadowBlurPx * 1.45f + 6f * effectScale)
                    .coerceIn(4f, 320f)
            }
            EmbossType.OUTER_EMBOSS_SOFT -> {
                val haloOffsetPx = intNorm * 6.5f * effectScale
                val haloBlurPx = (3.0f + intNorm * 11.0f) * effectScale
                ceil(haloOffsetPx + haloBlurPx * 1.5f + 6f * effectScale)
                    .coerceIn(4f, 320f)
            }
            EmbossType.OUTER_EMBOSS_CLASSIC -> {
                val reliefOffsetPx = (1.0f + intNorm * 5.2f) * effectScale
                ceil(reliefOffsetPx * 2.2f + 6f * effectScale)
                    .coerceIn(4f, 320f)
            }
        }
    }

    fun applyEmboss(
        sourceBmp: Bitmap,
        embossType: EmbossType,
        intensity: Float,
        angleDeg: Float,
        colorArgb: Long,
        effectScale: Float = 1f,
        maxOutputDim: Int = 2400
    ): EmbossResult {
        return when (embossType) {
            EmbossType.OUTER_EMBOSS_3D -> renderOuterEmboss3D(
                sourceBmp = sourceBmp,
                intensity = intensity,
                angleDeg = angleDeg,
                colorArgb = colorArgb,
                effectScale = effectScale,
                maxOutputDim = maxOutputDim
            )
            EmbossType.OUTER_EMBOSS_SOFT -> renderOuterEmbossSoft(
                sourceBmp = sourceBmp,
                intensity = intensity,
                angleDeg = angleDeg,
                colorArgb = colorArgb,
                effectScale = effectScale,
                maxOutputDim = maxOutputDim
            )
            EmbossType.OUTER_EMBOSS_CLASSIC -> renderOuterEmbossClassic(
                sourceBmp = sourceBmp,
                intensity = intensity,
                angleDeg = angleDeg,
                colorArgb = colorArgb,
                effectScale = effectScale,
                maxOutputDim = maxOutputDim
            )
        }
    }

    private data class CroppedField(
        val w: Int,
        val h: Int,
        val padInt: Int,
        val outW: Int,
        val outH: Int,
        val minX: Int,
        val minY: Int,
        val cw: Int,
        val ch: Int,
        val pw: Int,
        val ph: Int,
        val srcPixels: IntArray,
        val dist: FloatArray,
        val maxDist: Float
    )

    private fun buildDistanceField(
        sourceBmp: Bitmap,
        embossType: EmbossType,
        intensity: Float,
        effectScale: Float,
        maxOutputDim: Int
    ): CroppedField? {
        val w = sourceBmp.width.coerceAtLeast(1)
        val h = sourceBmp.height.coerceAtLeast(1)
        val rawPad = computePadPx(embossType, intensity, effectScale).roundToInt()
        val safeMaxDim = maxOutputDim.coerceIn(max(w, h), 4096)
        val maxAllowedPad = ((safeMaxDim - max(w, h)) / 2).coerceAtLeast(0)
        val padInt = rawPad.coerceIn(0, maxAllowedPad)
        val outW = (w + padInt * 2).coerceIn(1, safeMaxDim)
        val outH = (h + padInt * 2).coerceIn(1, safeMaxDim)

        val srcPixels = IntArray(w * h)
        sourceBmp.getPixels(srcPixels, 0, w, 0, 0, w, h)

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
        if (maxX < minX || maxY < minY) return null

        val cw = maxX - minX + 1
        val ch = maxY - minY + 1
        val pw = cw + 4
        val ph = ch + 4
        val pLen = pw * ph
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
                    if (d < 500_000f && d > maxDist) maxDist = d
                }
            }
        }

        return CroppedField(w, h, padInt, outW, outH, minX, minY, cw, ch, pw, ph, srcPixels, dist, maxDist)
    }

    /**
     * Converts standard 0..360 angle (with 135° matching classic top-left studio lighting)
     * into a normalized 3D light vector (lx, ly, lz) and opposite cast direction (castX, castY).
     */
    private fun computeLightVectors(angleDeg: Float, elevationZ: Float): FloatArray {
        val rad = Math.toRadians((angleDeg - 270f).toDouble())
        val horiz = sqrt((1f - elevationZ * elevationZ).coerceIn(0.05f, 0.99f))
        val lx = (cos(rad) * horiz).toFloat()
        val ly = (sin(rad) * horiz).toFloat()
        val lz = elevationZ
        val castLen = sqrt(lx * lx + ly * ly).coerceAtLeast(0.001f)
        val castX = -lx / castLen
        val castY = -ly / castLen
        return floatArrayOf(lx, ly, lz, castX, castY)
    }

    /**
     * 1. OUTER EMBOSS 3D:
     * Raised 3D extruded wall + convex beveled dome + Phong specular sheen + directional shadow.
     */
    private fun renderOuterEmboss3D(
        sourceBmp: Bitmap,
        intensity: Float,
        angleDeg: Float,
        colorArgb: Long,
        effectScale: Float,
        maxOutputDim: Int
    ): EmbossResult {
        val intNorm = (intensity.coerceIn(0f, 100f) / 100f)
        val field = buildDistanceField(sourceBmp, EmbossType.OUTER_EMBOSS_3D, intensity, effectScale, maxOutputDim)
            ?: return EmbossResult(
                Bitmap.createBitmap(sourceBmp.width.coerceAtLeast(1), sourceBmp.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888),
                0
            )
        if (intNorm <= 0.005f) {
            val out = Bitmap.createBitmap(field.outW, field.outH, Bitmap.Config.ARGB_8888)
            Canvas(out).drawBitmap(sourceBmp, field.padInt.toFloat(), field.padInt.toFloat(), null)
            return EmbossResult(out, field.padInt)
        }

        val pLen = field.pw * field.ph
        val heightA = FloatArray(pLen)
        val heightB = FloatArray(pLen)
        val tMap = FloatArray(pLen)
        val bevelRadius = max(2.8f * effectScale, field.maxDist * (0.28f + 0.65f * intNorm))

        for (i in 0 until pLen) {
            val d = field.dist[i]
            if (d > 0f) {
                val t = (d / bevelRadius).coerceIn(0f, 1f)
                tMap[i] = t
                val oneMinusT = 1f - t
                val cushion = sqrt((1f - oneMinusT * oneMinusT).coerceIn(0f, 1f))
                val smooth = t * t * (3f - 2f * t)
                heightA[i] = (0.72f * cushion + 0.28f * smooth) * bevelRadius
            }
        }
        smoothHeight3x3(heightA, heightB, field.pw, field.ph)
        smoothHeight3x3(heightB, heightA, field.pw, field.ph)

        val vec = computeLightVectors(angleDeg, elevationZ = 0.50f)
        val lx = vec[0]; val ly = vec[1]; val lz = vec[2]
        val castX = vec[3]; val castY = vec[4]

        val hxRaw = lx; val hyRaw = ly; val hzRaw = lz + 1f
        val hInv = 1f / sqrt(hxRaw * hxRaw + hyRaw * hyRaw + hzRaw * hzRaw)
        val hx = hxRaw * hInv; val hy = hyRaw * hInv; val hz = hzRaw * hInv

        val hlCol = colorArgb.toInt()
        val hlR = Color.red(hlCol).toFloat()
        val hlG = Color.green(hlCol).toFloat()
        val hlB = Color.blue(hlCol).toFloat()

        val slopeScale = (0.75f + 1.65f * intNorm)
        val shininess = 18f + intNorm * 40f
        val hlStrength = 0.25f + intNorm * 0.72f
        val shStrength = 0.22f + intNorm * 0.68f
        val glossStrength = 0.20f + intNorm * 0.68f

        val litPixels = IntArray(field.cw * field.ch)
        val extrudePixels = IntArray(field.cw * field.ch)
        val extrudeKeep = (1f - (0.42f + 0.34f * intNorm)).coerceIn(0.18f, 0.75f)

        for (y in 0 until field.ch) {
            val srcRow = (field.minY + y) * field.w + field.minX
            val pRow = (y + 2) * field.pw + 2
            val outRow = y * field.cw
            for (x in 0 until field.cw) {
                val argb = field.srcPixels[srcRow + x]
                val a = (argb ushr 24) and 0xFF
                if (a == 0) continue

                val r0 = (argb ushr 16) and 0xFF
                val g0 = (argb ushr 8) and 0xFF
                val b0 = argb and 0xFF

                val er = (r0 * extrudeKeep).roundToInt().coerceIn(0, 255)
                val eg = (g0 * extrudeKeep).roundToInt().coerceIn(0, 255)
                val eb = (b0 * extrudeKeep).roundToInt().coerceIn(0, 255)
                extrudePixels[outRow + x] = (a shl 24) or (er shl 16) or (eg shl 8) or eb

                val pIdx = pRow + x
                val gx = (heightA[pIdx + 1] - heightA[pIdx - 1]) * 0.5f * slopeScale
                val gy = (heightA[pIdx + field.pw] - heightA[pIdx - field.pw]) * 0.5f * slopeScale
                val nxRaw = -gx; val nyRaw = -gy; val nzRaw = 1f
                val nInv = 1f / sqrt(nxRaw * nxRaw + nyRaw * nyRaw + nzRaw * nzRaw)
                val nx = nxRaw * nInv; val ny = nyRaw * nInv; val nz = nzRaw * nInv

                val ndotl = nx * lx + ny * ly + nz * lz
                val relLight = ndotl - lz

                var rf = r0.toFloat()
                var gf = g0.toFloat()
                var bf = b0.toFloat()

                if (relLight > 0f) {
                    val lit = (relLight / (1f - lz)).coerceIn(0f, 1f) * hlStrength
                    val gain = 1f + lit * 0.24f
                    val mix = (lit * 0.58f).coerceIn(0f, 0.92f)
                    rf = (rf * gain).coerceAtMost(255f) * (1f - mix) + hlR * mix
                    gf = (gf * gain).coerceAtMost(255f) * (1f - mix) + hlG * mix
                    bf = (bf * gain).coerceAtMost(255f) * (1f - mix) + hlB * mix
                } else {
                    val dark = (-relLight / (1f + lz)).coerceIn(0f, 1f) * shStrength
                    val shade = (1f - dark * 0.72f).coerceIn(0.16f, 1f)
                    rf *= shade; gf *= shade; bf *= shade
                }

                val ndoth = (nx * hx + ny * hy + nz * hz).coerceIn(0f, 1f)
                val spec = (ndoth.pow(shininess) * glossStrength * 1.15f).coerceIn(0f, 0.92f)
                if (spec > 0.005f) {
                    rf += (hlR - rf) * spec * 0.65f + (255f - rf) * spec * 0.35f
                    gf += (hlG - gf) * spec * 0.65f + (255f - gf) * spec * 0.35f
                    bf += (hlB - bf) * spec * 0.65f + (255f - bf) * spec * 0.35f
                }

                litPixels[outRow + x] = (a shl 24) or
                    (rf.roundToInt().coerceIn(0, 255) shl 16) or
                    (gf.roundToInt().coerceIn(0, 255) shl 8) or
                    bf.roundToInt().coerceIn(0, 255)
            }
        }

        val litBmp = Bitmap.createBitmap(field.cw, field.ch, Bitmap.Config.ARGB_8888).apply {
            setPixels(litPixels, 0, field.cw, 0, 0, field.cw, field.ch)
        }
        val extrudeBmp = Bitmap.createBitmap(field.cw, field.ch, Bitmap.Config.ARGB_8888).apply {
            setPixels(extrudePixels, 0, field.cw, 0, 0, field.cw, field.ch)
        }

        val result = Bitmap.createBitmap(field.outW, field.outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val baseX = (field.padInt + field.minX).toFloat()
        val baseY = (field.padInt + field.minY).toFloat()

        // Dimensional cast shadow opposite light
        val alphaMask = litBmp.extractAlpha()
        val shadowOffset = intNorm * 11.5f * effectScale
        val shadowBlur = ((1.5f + intNorm * 5.5f) * effectScale).coerceIn(1f, 64f)
        val shPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = Color.BLACK
            alpha = ((0.22f + intNorm * 0.45f) * 255f).roundToInt().coerceIn(0, 255)
            maskFilter = BlurMaskFilter(shadowBlur, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawBitmap(alphaMask, baseX + castX * shadowOffset, baseY + castY * shadowOffset, shPaint)

        // Subtle outer lit rim on light-facing side
        val outerLitPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(hlCol, PorterDuff.Mode.SRC_IN)
            alpha = ((intNorm * 0.48f) * 255f).roundToInt().coerceIn(0, 255)
            maskFilter = BlurMaskFilter((1.4f * effectScale).coerceAtLeast(0.8f), BlurMaskFilter.Blur.NORMAL)
        }
        val rimShift = (1.2f + intNorm * 2.0f) * effectScale
        canvas.drawBitmap(alphaMask, baseX - castX * rimShift, baseY - castY * rimShift, outerLitPaint)
        alphaMask.recycle()

        // Raised 3D outer depth extrusion
        val extrudeDist = intNorm * 9.5f * effectScale
        if (extrudeDist > 0.35f) {
            val steps = ceil(extrudeDist / (1.1f * effectScale.coerceAtLeast(0.5f))).toInt().coerceIn(2, 24)
            val extrudePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            for (i in steps downTo 1) {
                val frac = i.toFloat() / steps.toFloat()
                val sliceDarken = (frac * 0.36f * intNorm).coerceIn(0f, 0.45f)
                val mult = ((1f - sliceDarken) * 255f).roundToInt().coerceIn(115, 255)
                extrudePaint.colorFilter = PorterDuffColorFilter(Color.rgb(mult, mult, mult), PorterDuff.Mode.MULTIPLY)
                canvas.drawBitmap(
                    extrudeBmp,
                    baseX + castX * extrudeDist * frac,
                    baseY + castY * extrudeDist * frac,
                    extrudePaint
                )
            }
        }

        canvas.drawBitmap(litBmp, baseX, baseY, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        litBmp.recycle()
        extrudeBmp.recycle()

        return EmbossResult(result, field.padInt)
    }

    /**
     * 2. OUTER EMBOSS SOFT:
     * Smooth, pillowy raised emboss with multi-pass smoothed cushion profile and soft outer lift halos.
     */
    private fun renderOuterEmbossSoft(
        sourceBmp: Bitmap,
        intensity: Float,
        angleDeg: Float,
        colorArgb: Long,
        effectScale: Float,
        maxOutputDim: Int
    ): EmbossResult {
        val intNorm = (intensity.coerceIn(0f, 100f) / 100f)
        val field = buildDistanceField(sourceBmp, EmbossType.OUTER_EMBOSS_SOFT, intensity, effectScale, maxOutputDim)
            ?: return EmbossResult(
                Bitmap.createBitmap(sourceBmp.width.coerceAtLeast(1), sourceBmp.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888),
                0
            )
        if (intNorm <= 0.005f) {
            val out = Bitmap.createBitmap(field.outW, field.outH, Bitmap.Config.ARGB_8888)
            Canvas(out).drawBitmap(sourceBmp, field.padInt.toFloat(), field.padInt.toFloat(), null)
            return EmbossResult(out, field.padInt)
        }

        val pLen = field.pw * field.ph
        val heightA = FloatArray(pLen)
        val heightB = FloatArray(pLen)
        val bevelRadius = max(4.2f * effectScale, field.maxDist * (0.48f + 0.52f * intNorm))

        for (i in 0 until pLen) {
            val d = field.dist[i]
            if (d > 0f) {
                val t = (d / bevelRadius).coerceIn(0f, 1f)
                val dome = sin(t * PI * 0.5).toFloat().pow(0.82f)
                heightA[i] = dome * bevelRadius * 1.1f
            }
        }
        // Extra smoothing passes for velvety, seamless raised cushion curvature
        repeat(3) {
            smoothHeight3x3(heightA, heightB, field.pw, field.ph)
            smoothHeight3x3(heightB, heightA, field.pw, field.ph)
        }

        val vec = computeLightVectors(angleDeg, elevationZ = 0.58f)
        val lx = vec[0]; val ly = vec[1]; val lz = vec[2]
        val castX = vec[3]; val castY = vec[4]

        val hlCol = colorArgb.toInt()
        val hlR = Color.red(hlCol).toFloat()
        val hlG = Color.green(hlCol).toFloat()
        val hlB = Color.blue(hlCol).toFloat()

        val slopeScale = (0.55f + 1.15f * intNorm)
        val hlStrength = 0.22f + intNorm * 0.56f
        val shStrength = 0.16f + intNorm * 0.48f

        val litPixels = IntArray(field.cw * field.ch)
        for (y in 0 until field.ch) {
            val srcRow = (field.minY + y) * field.w + field.minX
            val pRow = (y + 2) * field.pw + 2
            val outRow = y * field.cw
            for (x in 0 until field.cw) {
                val argb = field.srcPixels[srcRow + x]
                val a = (argb ushr 24) and 0xFF
                if (a == 0) continue

                val r0 = ((argb ushr 16) and 0xFF).toFloat()
                val g0 = ((argb ushr 8) and 0xFF).toFloat()
                val b0 = (argb and 0xFF).toFloat()

                val pIdx = pRow + x
                val gx = (heightA[pIdx + 1] - heightA[pIdx - 1]) * 0.5f * slopeScale
                val gy = (heightA[pIdx + field.pw] - heightA[pIdx - field.pw]) * 0.5f * slopeScale
                val nxRaw = -gx; val nyRaw = -gy; val nzRaw = 1f
                val nInv = 1f / sqrt(nxRaw * nxRaw + nyRaw * nyRaw + nzRaw * nzRaw)
                val nx = nxRaw * nInv; val ny = nyRaw * nInv; val nz = nzRaw * nInv

                val ndotl = nx * lx + ny * ly + nz * lz
                val relLight = ndotl - lz

                var rf = r0
                var gf = g0
                var bf = b0

                if (relLight >= 0f) {
                    val lit = ((relLight / (1f - lz)).coerceIn(0f, 1f)).pow(0.85f) * hlStrength
                    rf = rf * (1f - lit * 0.45f) + hlR * (lit * 0.45f) + (255f - rf) * (lit * 0.18f)
                    gf = gf * (1f - lit * 0.45f) + hlG * (lit * 0.45f) + (255f - gf) * (lit * 0.18f)
                    bf = bf * (1f - lit * 0.45f) + hlB * (lit * 0.45f) + (255f - bf) * (lit * 0.18f)
                } else {
                    val dark = ((-relLight / (1f + lz)).coerceIn(0f, 1f)).pow(0.90f) * shStrength
                    val shade = (1f - dark * 0.54f).coerceIn(0.30f, 1f)
                    rf *= shade; gf *= shade; bf *= shade
                }

                litPixels[outRow + x] = (a shl 24) or
                    (rf.roundToInt().coerceIn(0, 255) shl 16) or
                    (gf.roundToInt().coerceIn(0, 255) shl 8) or
                    bf.roundToInt().coerceIn(0, 255)
            }
        }

        val litBmp = Bitmap.createBitmap(field.cw, field.ch, Bitmap.Config.ARGB_8888).apply {
            setPixels(litPixels, 0, field.cw, 0, 0, field.cw, field.ch)
        }
        val result = Bitmap.createBitmap(field.outW, field.outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val baseX = (field.padInt + field.minX).toFloat()
        val baseY = (field.padInt + field.minY).toFloat()

        val alphaMask = litBmp.extractAlpha()
        val softBlur = ((3.0f + intNorm * 10.5f) * effectScale).coerceIn(1.5f, 80f)
        val haloShift = (1.5f + intNorm * 5.5f) * effectScale

        // Soft outer shadow pillow
        val softShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = Color.BLACK
            alpha = ((0.18f + intNorm * 0.40f) * 255f).roundToInt().coerceIn(0, 255)
            maskFilter = BlurMaskFilter(softBlur, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawBitmap(alphaMask, baseX + castX * haloShift, baseY + castY * haloShift, softShadowPaint)

        // Soft outer highlight pillow on lit side
        val softHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(hlCol, PorterDuff.Mode.SRC_IN)
            alpha = ((0.22f + intNorm * 0.52f) * 255f).roundToInt().coerceIn(0, 255)
            maskFilter = BlurMaskFilter((softBlur * 0.78f).coerceIn(1.2f, 70f), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawBitmap(alphaMask, baseX - castX * (haloShift * 0.75f), baseY - castY * (haloShift * 0.75f), softHighlightPaint)
        alphaMask.recycle()

        canvas.drawBitmap(litBmp, baseX, baseY, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        litBmp.recycle()

        return EmbossResult(result, field.padInt)
    }

    /**
     * 3. OUTER EMBOSS CLASSIC:
     * Traditional sharp embossed relief — crisp directional outer lit rim + crisp outer shadow rim
     * + sharp linear chisel bevel shading on the face.
     */
    private fun renderOuterEmbossClassic(
        sourceBmp: Bitmap,
        intensity: Float,
        angleDeg: Float,
        colorArgb: Long,
        effectScale: Float,
        maxOutputDim: Int
    ): EmbossResult {
        val intNorm = (intensity.coerceIn(0f, 100f) / 100f)
        val field = buildDistanceField(sourceBmp, EmbossType.OUTER_EMBOSS_CLASSIC, intensity, effectScale, maxOutputDim)
            ?: return EmbossResult(
                Bitmap.createBitmap(sourceBmp.width.coerceAtLeast(1), sourceBmp.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888),
                0
            )
        if (intNorm <= 0.005f) {
            val out = Bitmap.createBitmap(field.outW, field.outH, Bitmap.Config.ARGB_8888)
            Canvas(out).drawBitmap(sourceBmp, field.padInt.toFloat(), field.padInt.toFloat(), null)
            return EmbossResult(out, field.padInt)
        }

        val pLen = field.pw * field.ph
        val height = FloatArray(pLen)
        val chiselWidth = max(1.8f * effectScale, field.maxDist * (0.14f + 0.34f * intNorm))
        for (i in 0 until pLen) {
            val d = field.dist[i]
            if (d > 0f) {
                val t = (d / chiselWidth).coerceIn(0f, 1f)
                height[i] = t * chiselWidth // Sharp linear chisel ramp (no Gaussian blur)
            }
        }

        val vec = computeLightVectors(angleDeg, elevationZ = 0.45f)
        val lx = vec[0]; val ly = vec[1]; val lz = vec[2]
        val castX = vec[3]; val castY = vec[4]

        val hlCol = colorArgb.toInt()
        val hlR = Color.red(hlCol).toFloat()
        val hlG = Color.green(hlCol).toFloat()
        val hlB = Color.blue(hlCol).toFloat()

        val slopeScale = (0.95f + 1.85f * intNorm)
        val hlStrength = 0.30f + intNorm * 0.65f
        val shStrength = 0.28f + intNorm * 0.62f

        val litPixels = IntArray(field.cw * field.ch)
        for (y in 0 until field.ch) {
            val srcRow = (field.minY + y) * field.w + field.minX
            val pRow = (y + 2) * field.pw + 2
            val outRow = y * field.cw
            for (x in 0 until field.cw) {
                val argb = field.srcPixels[srcRow + x]
                val a = (argb ushr 24) and 0xFF
                if (a == 0) continue

                val r0 = ((argb ushr 16) and 0xFF).toFloat()
                val g0 = ((argb ushr 8) and 0xFF).toFloat()
                val b0 = (argb and 0xFF).toFloat()

                val pIdx = pRow + x
                val gx = (height[pIdx + 1] - height[pIdx - 1]) * 0.5f * slopeScale
                val gy = (height[pIdx + field.pw] - height[pIdx - field.pw]) * 0.5f * slopeScale
                val nxRaw = -gx; val nyRaw = -gy; val nzRaw = 1f
                val nInv = 1f / sqrt(nxRaw * nxRaw + nyRaw * nyRaw + nzRaw * nzRaw)
                val nx = nxRaw * nInv; val ny = nyRaw * nInv; val nz = nzRaw * nInv

                val ndotl = nx * lx + ny * ly + nz * lz
                val relLight = ndotl - lz

                var rf = r0
                var gf = g0
                var bf = b0

                if (relLight > 0.01f) {
                    val lit = (relLight / (1f - lz)).coerceIn(0f, 1f) * hlStrength
                    val mix = (lit * 0.68f).coerceIn(0f, 0.92f)
                    rf = rf * (1f - mix) + hlR * mix
                    gf = gf * (1f - mix) + hlG * mix
                    bf = bf * (1f - mix) + hlB * mix
                } else if (relLight < -0.01f) {
                    val dark = (-relLight / (1f + lz)).coerceIn(0f, 1f) * shStrength
                    val shade = (1f - dark * 0.68f).coerceIn(0.18f, 1f)
                    rf *= shade; gf *= shade; bf *= shade
                }

                litPixels[outRow + x] = (a shl 24) or
                    (rf.roundToInt().coerceIn(0, 255) shl 16) or
                    (gf.roundToInt().coerceIn(0, 255) shl 8) or
                    bf.roundToInt().coerceIn(0, 255)
            }
        }

        val litBmp = Bitmap.createBitmap(field.cw, field.ch, Bitmap.Config.ARGB_8888).apply {
            setPixels(litPixels, 0, field.cw, 0, 0, field.cw, field.ch)
        }
        val result = Bitmap.createBitmap(field.outW, field.outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val baseX = (field.padInt + field.minX).toFloat()
        val baseY = (field.padInt + field.minY).toFloat()

        val alphaMask = litBmp.extractAlpha()
        val chiselOffset = (0.9f + intNorm * 4.2f) * effectScale
        val crispBlur = (0.65f + intNorm * 0.85f) * effectScale

        // Sharp outer embossed shadow rim away from light
        val darkRimPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = Color.BLACK
            alpha = ((0.38f + intNorm * 0.52f) * 255f).roundToInt().coerceIn(0, 255)
            maskFilter = BlurMaskFilter(crispBlur.coerceAtLeast(0.6f), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawBitmap(alphaMask, baseX + castX * chiselOffset, baseY + castY * chiselOffset, darkRimPaint)

        // Sharp outer embossed highlight rim toward light
        val lightRimPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(hlCol, PorterDuff.Mode.SRC_IN)
            alpha = ((0.35f + intNorm * 0.58f) * 255f).roundToInt().coerceIn(0, 255)
            maskFilter = BlurMaskFilter(crispBlur.coerceAtLeast(0.6f), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawBitmap(alphaMask, baseX - castX * chiselOffset, baseY - castY * chiselOffset, lightRimPaint)
        alphaMask.recycle()

        canvas.drawBitmap(litBmp, baseX, baseY, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        litBmp.recycle()

        return EmbossResult(result, field.padInt)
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
