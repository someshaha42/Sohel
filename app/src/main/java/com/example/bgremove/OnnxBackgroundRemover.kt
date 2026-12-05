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
    private var cachedModelKey: String? = null
    private var cachedSession: OrtSession? = null
    private var cachedDetectorKey: String? = null
    private var cachedDetectorSession: OrtSession? = null

    private fun getOrCreateSession(env: OrtEnvironment, model: BgRemovalModel): OrtSession {
        val key = "builtin:${model.id}"
        val existing = cachedSession
        if (cachedModelKey == key && existing != null) {
            return existing
        }
        cachedSession?.let { runCatching { it.close() } }
        cachedSession = null
        cachedModelKey = null

        val modelFile = ensureModelFileOnDisk(model)
        val session = createOptimizedSession(env, modelFile)
        cachedModelKey = key
        cachedSession = session
        return session
    }

    private fun getOrCreateCustomSession(env: OrtEnvironment, model: OnnxModelMetadata): OrtSession {
        val file = File(model.filePath)
        if (!file.exists()) {
            error("ONNX model file '${model.displayName}' could not be found on device.")
        }
        val key = "file:${file.absolutePath}:${file.lastModified()}"
        if (model.role == BgModelRole.DETECTOR) {
            val existingDet = cachedDetectorSession
            if (cachedDetectorKey == key && existingDet != null) return existingDet
            cachedDetectorSession?.let { runCatching { it.close() } }
            cachedDetectorSession = null
            cachedDetectorKey = null
            val session = createOptimizedSession(env, file)
            cachedDetectorKey = key
            cachedDetectorSession = session
            return session
        }

        val existing = cachedSession
        if (cachedModelKey == key && existing != null) {
            return existing
        }
        cachedSession?.let { runCatching { it.close() } }
        cachedSession = null
        cachedModelKey = null
        val session = createOptimizedSession(env, file)
        cachedModelKey = key
        cachedSession = session
        return session
    }

    private fun createOptimizedSession(env: OrtEnvironment, modelFile: File): OrtSession {
        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
        }
        return try {
            env.createSession(modelFile.absolutePath, opts)
        } finally {
            opts.close()
        }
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

    private fun ensureBuiltInDetectorOnDisk(): Pair<File, OnnxModelMetadata>? {
        val assetPath = "models/yolov8n.onnx"
        val hasAsset = runCatching {
            val list = context.assets.list("models").orEmpty()
            "yolov8n.onnx" in list
        }.getOrDefault(false)
        if (!hasAsset) return null

        val dir = File(context.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        val destFile = File(dir, "yolov8n.onnx")
        if (!destFile.exists() || destFile.length() <= 1024L * 100L) {
            val tmpFile = File(dir, "yolov8n.onnx.tmp")
            context.assets.open(assetPath).use { input ->
                FileOutputStream(tmpFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            if (tmpFile.length() > 1024L * 100L) {
                if (destFile.exists()) destFile.delete()
                if (!tmpFile.renameTo(destFile)) {
                    tmpFile.copyTo(destFile, overwrite = true)
                    tmpFile.delete()
                }
            } else {
                tmpFile.delete()
                return null
            }
        }
        val meta = OnnxModelMetadata(
            id = "internal:yolov8n",
            displayName = "Auto Detector",
            fileName = "yolov8n.onnx",
            filePath = destFile.absolutePath,
            isBuiltIn = true,
            fileSizeBytes = destFile.length(),
            role = BgModelRole.DETECTOR,
            targetCategory = DetectedSubjectCategory.GENERAL,
            inputSpecSummary = "640×640 Detector",
            inputWidth = 640,
            inputHeight = 640,
            isNhwc = false,
            normalization = OnnxNormalizationMode.ZERO_TO_ONE
        )
        return destFile to meta
    }

    suspend fun detectSubject(
        sourceBitmap: Bitmap,
        detectorModel: OnnxModelMetadata?
    ): SubjectDetectionResult = withContext(Dispatchers.Default) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N) {
            return@withContext DynamicOnnxEngine.detectSubjectHeuristic(sourceBitmap)
        }
        sessionMutex.withLock {
            val env = runCatching { OrtEnvironment.getEnvironment() }.getOrNull()
            val effectiveDetector = if (detectorModel != null && !detectorModel.isBuiltIn && File(detectorModel.filePath).exists()) {
                detectorModel
            } else {
                ensureBuiltInDetectorOnDisk()?.second
            }
            val detSession = if (env != null && effectiveDetector != null) {
                runCatching { getOrCreateCustomSession(env, effectiveDetector) }.getOrNull()
            } else null
            DynamicOnnxEngine.detectSubject(sourceBitmap, env, detSession, effectiveDetector)
        }
    }

    private fun ensureBuiltInAssetOnDisk(fileName: String): File {
        val dir = File(context.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        val destFile = File(dir, fileName)
        if (destFile.exists() && destFile.length() > 1024L * 100L) {
            return destFile
        }
        val tmpFile = File(dir, "$fileName.tmp")
        context.assets.open("models/$fileName").use { input ->
            FileOutputStream(tmpFile).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        if (tmpFile.length() <= 1024L * 100L) {
            tmpFile.delete()
            error("Bundled ONNX model '$fileName' is missing or corrupted.")
        }
        if (destFile.exists()) destFile.delete()
        if (!tmpFile.renameTo(destFile)) {
            tmpFile.copyTo(destFile, overwrite = true)
            tmpFile.delete()
        }
        return destFile
    }

    suspend fun predictForegroundMatteWithQuality(
        sourceBitmap: Bitmap,
        model: OnnxModelMetadata
    ): Pair<MattePrediction, Float> = withContext(Dispatchers.Default) {
        if (model.isBuiltIn && model.id == "builtin:MODNET") {
            val matte = predictForegroundMatte(sourceBitmap, BgRemovalModel.MODNET)
            val q = DynamicOnnxEngine.computeMatteQualityScore(matte.alpha, matte.width, matte.height)
            return@withContext matte to q
        }
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N) {
            error("Offline ONNX background removal requires Android 7.0 (API 24) or higher.")
        }
        val effectiveModel = if (model.isBuiltIn && model.filePath.isBlank()) {
            val diskFile = ensureBuiltInAssetOnDisk(model.fileName)
            model.copy(filePath = diskFile.absolutePath)
        } else {
            model
        }
        sessionMutex.withLock {
            val env = OrtEnvironment.getEnvironment()
            val session = getOrCreateCustomSession(env, effectiveModel)
            DynamicOnnxEngine.runSegmentationModel(sourceBitmap, env, session, effectiveModel)
        }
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

            val (inputBuffer, outW, outH) = MatteCompositor.preprocessModNet(sourceBitmap)
            val inputShape = longArrayOf(1L, 3L, outH.toLong(), outW.toLong())
            val minMaxNormalize = false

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
        cachedModelKey = null
        cachedDetectorSession?.let { runCatching { it.close() } }
        cachedDetectorSession = null
        cachedDetectorKey = null
    }
}
