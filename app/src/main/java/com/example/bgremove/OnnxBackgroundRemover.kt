package com.example.bgremove

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer

class OnnxBackgroundRemover(private val context: Context) : BackgroundRemover {

    private val sessionMutex = Mutex()
    private var cachedModel: BgRemovalModel? = null
    private var cachedSession: OrtSession? = null

    private fun getOrCreateSession(env: OrtEnvironment, model: BgRemovalModel): OrtSession {
        val existing = cachedSession
        if (cachedModel == model && existing != null) {
            return existing
        }
        cachedSession?.let { runCatching { it.close() } }
        cachedSession = null
        cachedModel = null

        val modelFile = ensureModelFileOnDisk(model)
        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
        }
        val session = try {
            env.createSession(modelFile.absolutePath, opts)
        } finally {
            opts.close()
        }
        cachedModel = model
        cachedSession = session
        return session
    }

    private fun ensureModelFileOnDisk(model: BgRemovalModel): File {
        val dir = File(context.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        val fileName = model.assetFileName.substringAfterLast('/')
        val destFile = File(dir, fileName)
        if (destFile.exists() && destFile.length() > 1024L * 100L) {
            return destFile
        }
        val tmpFile = File(dir, "$fileName.tmp")
        context.assets.open(model.assetFileName).use { input ->
            FileOutputStream(tmpFile).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        if (tmpFile.length() <= 1024L * 100L) {
            tmpFile.delete()
            error("Bundled ONNX model '${model.displayName}' is missing or corrupted.")
        }
        if (destFile.exists()) destFile.delete()
        if (!tmpFile.renameTo(destFile)) {
            tmpFile.copyTo(destFile, overwrite = true)
            tmpFile.delete()
        }
        return destFile
    }

    override suspend fun predictForegroundMatte(
        sourceBitmap: Bitmap,
        model: BgRemovalModel
    ): MattePrediction = withContext(Dispatchers.Default) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N) {
            error("Offline ONNX background removal requires Android 7.0 (API 24) or higher.")
        }
        sessionMutex.withLock {
            val env = OrtEnvironment.getEnvironment()
            val session = getOrCreateSession(env, model)
            val inputName = session.inputNames.firstOrNull()
                ?: error("Model ${model.displayName} has no input tensor.")
            val outputName = session.outputNames.firstOrNull()
                ?: error("Model ${model.displayName} has no output tensor.")

            val inputBuffer: FloatBuffer
            val inputShape: LongArray
            val outW: Int
            val outH: Int
            val minMaxNormalize: Boolean

            when (model) {
                BgRemovalModel.U2NETP -> {
                    val (buf, dims) = MatteCompositor.preprocessU2NetP(sourceBitmap)
                    inputBuffer = buf
                    inputShape = longArrayOf(dims[0].toLong(), dims[1].toLong(), dims[2].toLong(), dims[3].toLong())
                    outH = dims[2]
                    outW = dims[3]
                    minMaxNormalize = true
                }
                BgRemovalModel.MODNET -> {
                    val (buf, w, h) = MatteCompositor.preprocessModNet(sourceBitmap)
                    inputBuffer = buf
                    inputShape = longArrayOf(1L, 3L, h.toLong(), w.toLong())
                    outW = w
                    outH = h
                    minMaxNormalize = false
                }
            }

            val inputTensor = OnnxTensor.createTensor(env, inputBuffer, inputShape)
            try {
                session.run(mapOf(inputName to inputTensor)).use { outputs ->
                    val outTensor = (outputs[outputName].orElse(null)
                        ?: outputs.firstOrNull()?.value) as? OnnxTensor
                        ?: error("Unexpected output tensor from ${model.displayName}")
                    val rawFloats = FloatArray(outW * outH)
                    val fb = outTensor.floatBuffer
                    fb.rewind()
                    val readable = minOf(rawFloats.size, fb.remaining())
                    fb.get(rawFloats, 0, readable)
                    val normalized = MatteCompositor.normalizeMatte(
                        raw = rawFloats,
                        width = outW,
                        height = outH,
                        minMaxNormalize = minMaxNormalize
                    )
                    MattePrediction(alpha = normalized, width = outW, height = outH)
                }
            } finally {
                inputTensor.close()
            }
        }
    }

    fun close() {
        cachedSession?.let { runCatching { it.close() } }
        cachedSession = null
        cachedModel = null
    }
}
