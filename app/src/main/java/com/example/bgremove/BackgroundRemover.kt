package com.example.bgremove

import android.graphics.Bitmap
import android.graphics.Color
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

enum class BgRemovalModel(
    val id: String,
    val displayName: String,
    val assetFileName: String,
    val description: String
) {
    U2NETP(
        id = "U2NETP",
        displayName = "U²-NetP",
        assetFileName = "models/u2netp.onnx",
        description = "Lightweight saliency (~4.57 MB)"
    ),
    MODNET(
        id = "MODNET",
        displayName = "MODNet",
        assetFileName = "models/modnet_photographic_portrait_matting.onnx",
        description = "Portrait alpha matting (~25 MB)"
    );

    companion object {
        fun fromId(id: String?): BgRemovalModel =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: U2NETP
    }
}

enum class SelectedRemoveMediaKind {
    NONE,
    PHOTO,
    VIDEO,
    UNSUPPORTED
}

data class SelectedRemoveMedia(
    val uriString: String = "",
    val displayName: String = "",
    val mimeType: String = "",
    val kind: SelectedRemoveMediaKind = SelectedRemoveMediaKind.NONE,
    val width: Int = 0,
    val height: Int = 0
)

data class MattePrediction(
    val alpha: FloatArray,
    val width: Int,
    val height: Int
)

interface BackgroundRemover {
    suspend fun predictForegroundMatte(sourceBitmap: Bitmap, model: BgRemovalModel): MattePrediction
}

object MatteCompositor {

    private val U2NET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val U2NET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    fun computeModNetDimensions(origWidth: Int, origHeight: Int, maxEdge: Int = 512): Pair<Int, Int> {
        val w = origWidth.coerceAtLeast(1)
        val h = origHeight.coerceAtLeast(1)
        val scale = minOf(maxEdge.toFloat() / w.toFloat(), maxEdge.toFloat() / h.toFloat(), 1f)
        val scaledW = (w * scale).roundToInt().coerceAtLeast(32)
        val scaledH = (h * scale).roundToInt().coerceAtLeast(32)
        val alignedW = (((scaledW + 16) / 32) * 32).coerceIn(32, maxEdge)
        val alignedH = (((scaledH + 16) / 32) * 32).coerceIn(32, maxEdge)
        return alignedW to alignedH
    }

    fun preprocessU2NetP(sourceBitmap: Bitmap): Pair<FloatBuffer, IntArray> {
        val targetW = 320
        val targetH = 320
        val resized = if (sourceBitmap.width == targetW && sourceBitmap.height == targetH) {
            sourceBitmap
        } else {
            Bitmap.createScaledBitmap(sourceBitmap, targetW, targetH, true)
        }
        try {
            val count = targetW * targetH
            val pixels = IntArray(count)
            resized.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
            val buffer = FloatBuffer.allocate(3 * count)
            val rArr = FloatArray(count)
            val gArr = FloatArray(count)
            val bArr = FloatArray(count)
            for (i in 0 until count) {
                val p = pixels[i]
                val a = Color.alpha(p)
                val r = if (a == 0) 255f else Color.red(p).toFloat()
                val g = if (a == 0) 255f else Color.green(p).toFloat()
                val b = if (a == 0) 255f else Color.blue(p).toFloat()
                rArr[i] = (r / 255f - U2NET_MEAN[0]) / U2NET_STD[0]
                gArr[i] = (g / 255f - U2NET_MEAN[1]) / U2NET_STD[1]
                bArr[i] = (b / 255f - U2NET_MEAN[2]) / U2NET_STD[2]
            }
            buffer.put(rArr)
            buffer.put(gArr)
            buffer.put(bArr)
            buffer.rewind()
            return buffer to intArrayOf(1, 3, targetH, targetW)
        } finally {
            if (resized !== sourceBitmap && !resized.isRecycled) {
                resized.recycle()
            }
        }
    }

    fun preprocessModNet(sourceBitmap: Bitmap): Triple<FloatBuffer, Int, Int> {
        val (targetW, targetH) = computeModNetDimensions(sourceBitmap.width, sourceBitmap.height, maxEdge = 512)
        val resized = if (sourceBitmap.width == targetW && sourceBitmap.height == targetH) {
            sourceBitmap
        } else {
            Bitmap.createScaledBitmap(sourceBitmap, targetW, targetH, true)
        }
        try {
            val count = targetW * targetH
            val pixels = IntArray(count)
            resized.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
            val buffer = FloatBuffer.allocate(3 * count)
            val rArr = FloatArray(count)
            val gArr = FloatArray(count)
            val bArr = FloatArray(count)
            for (i in 0 until count) {
                val p = pixels[i]
                val a = Color.alpha(p)
                val r = if (a == 0) 255f else Color.red(p).toFloat()
                val g = if (a == 0) 255f else Color.green(p).toFloat()
                val b = if (a == 0) 255f else Color.blue(p).toFloat()
                rArr[i] = (r / 127.5f) - 1f
                gArr[i] = (g / 127.5f) - 1f
                bArr[i] = (b / 127.5f) - 1f
            }
            buffer.put(rArr)
            buffer.put(gArr)
            buffer.put(bArr)
            buffer.rewind()
            return Triple(buffer, targetW, targetH)
        } finally {
            if (resized !== sourceBitmap && !resized.isRecycled) {
                resized.recycle()
            }
        }
    }

    fun normalizeMatte(raw: FloatArray, width: Int, height: Int, minMaxNormalize: Boolean): FloatArray {
        val count = (width * height).coerceAtMost(raw.size)
        val out = FloatArray(count)
        if (!minMaxNormalize) {
            for (i in 0 until count) {
                val v = raw[i]
                out[i] = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
            }
            return out
        }

        var minV = Float.POSITIVE_INFINITY
        var maxV = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            val v = raw[i]
            if (v.isFinite()) {
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }
        }
        val range = maxV - minV
        if (!minV.isFinite() || !maxV.isFinite() || range <= 1e-4f) {
            for (i in 0 until count) {
                val v = raw[i]
                out[i] = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
            }
            return out
        }
        for (i in 0 until count) {
            val v = raw[i]
            out[i] = if (v.isFinite()) ((v - minV) / range).coerceIn(0f, 1f) else 0f
        }
        return out
    }

    /**
     * Applies a low/inference-resolution [matte] onto [original] at full original pixel dimensions
     * using bilinear interpolation, preserving exact RGB colors, resolution, and soft hair/edge alpha.
     */
    fun applySoftAlphaMaskToOriginal(original: Bitmap, matte: MattePrediction): Bitmap {
        val origW = original.width.coerceAtLeast(1)
        val origH = original.height.coerceAtLeast(1)
        val matteW = matte.width.coerceAtLeast(1)
        val matteH = matte.height.coerceAtLeast(1)
        val alphaData = matte.alpha

        val result = Bitmap.createBitmap(origW, origH, Bitmap.Config.ARGB_8888)
        val rowPixels = IntArray(origW)
        val scaleX = matteW.toFloat() / origW.toFloat()
        val scaleY = matteH.toFloat() / origH.toFloat()

        // Precompute X interpolation indices & weights for speed on high-res photos
        val x0Arr = IntArray(origW)
        val x1Arr = IntArray(origW)
        val wxArr = FloatArray(origW)
        for (x in 0 until origW) {
            val sx = ((x + 0.5f) * scaleX - 0.5f).coerceIn(0f, (matteW - 1).toFloat())
            val x0 = floor(sx).toInt().coerceIn(0, matteW - 1)
            val x1 = ceil(sx).toInt().coerceIn(0, matteW - 1)
            x0Arr[x] = x0
            x1Arr[x] = x1
            wxArr[x] = sx - x0
        }

        for (y in 0 until origH) {
            original.getPixels(rowPixels, 0, origW, 0, y, origW, 1)
            val sy = ((y + 0.5f) * scaleY - 0.5f).coerceIn(0f, (matteH - 1).toFloat())
            val y0 = floor(sy).toInt().coerceIn(0, matteH - 1)
            val y1 = ceil(sy).toInt().coerceIn(0, matteH - 1)
            val wy = sy - y0
            val oneMinusWy = 1f - wy
            val rowOff0 = y0 * matteW
            val rowOff1 = y1 * matteW

            for (x in 0 until origW) {
                val p = rowPixels[x]
                val origA = (p ushr 24) and 0xFF
                if (origA == 0) {
                    rowPixels[x] = 0
                    continue
                }
                val x0 = x0Arr[x]
                val x1 = x1Arr[x]
                val wx = wxArr[x]
                val oneMinusWx = 1f - wx

                val a00 = alphaData[rowOff0 + x0]
                val a10 = alphaData[rowOff0 + x1]
                val a01 = alphaData[rowOff1 + x0]
                val a11 = alphaData[rowOff1 + x1]

                val top = a00 * oneMinusWx + a10 * wx
                val bottom = a01 * oneMinusWx + a11 * wx
                val matteAlpha = (top * oneMinusWy + bottom * wy).coerceIn(0f, 1f)

                val outA = (origA * matteAlpha).roundToInt().coerceIn(0, 255)
                rowPixels[x] = if (outA <= 1) {
                    0
                } else {
                    (outA shl 24) or (p and 0x00FFFFFF)
                }
            }
            result.setPixels(rowPixels, 0, origW, 0, y, origW, 1)
        }
        return result
    }
}
