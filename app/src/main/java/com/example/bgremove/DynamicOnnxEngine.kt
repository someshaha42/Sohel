package com.example.bgremove

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.graphics.Color
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Dynamic ONNX inspector, preprocessor, YOLOv8/object detector runner, smart model router,
 * and multi-vendor segmentation matte extractor.
 */
object DynamicOnnxEngine {

    private val COCO_LABELS = arrayOf(
        "person", "bicycle", "car", "motorcycle", "airplane", "bus", "train", "truck", "boat",
        "traffic light", "fire hydrant", "stop sign", "parking meter", "bench", "bird", "cat",
        "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe", "backpack",
        "umbrella", "handbag", "tie", "suitcase", "frisbee", "skis", "snowboard", "sports ball",
        "kite", "baseball bat", "baseball glove", "skateboard", "surfboard", "tennis racket",
        "bottle", "wine glass", "cup", "fork", "knife", "spoon", "bowl", "banana", "apple",
        "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake", "chair",
        "couch", "potted plant", "bed", "dining table", "toilet", "tv", "laptop", "mouse",
        "remote", "keyboard", "cell phone", "microwave", "oven", "toaster", "sink", "refrigerator",
        "book", "clock", "vase", "scissors", "teddy bear", "hair drier", "toothbrush"
    )

    private data class InputLayoutSpec(
        val inputName: String,
        val shape: LongArray,
        val javaType: OnnxJavaType,
        val isNhwc: Boolean,
        val fixedWidth: Int,
        val fixedHeight: Int
    )

    fun inspectModelFile(env: OrtEnvironment, file: File, existingId: String? = null): OnnxModelMetadata {
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(1)
        }
        val session = try {
            env.createSession(file.absolutePath, opts)
        } finally {
            opts.close()
        }
        return session.use { inspectSession(it, file, existingId) }
    }

    fun inspectSession(session: OrtSession, file: File, existingId: String? = null): OnnxModelMetadata {
        val fileName = file.name
        val lower = fileName.lowercase()
        val inputSpec = resolvePrimaryImageInput(session)
        val outputShape = (session.outputInfo.values.firstOrNull()?.info as? TensorInfo)?.shape
        val role = inferModelRole(lower, inputSpec, outputShape, session)
        val targetCategory = inferTargetCategory(lower, role, session)
        val normalization = inferNormalization(lower, role, session)
        val specSummary = buildSpecSummary(inputSpec, role)

        return OnnxModelMetadata(
            id = existingId ?: "imported:$fileName",
            displayName = fileName,
            fileName = fileName,
            filePath = file.absolutePath,
            isBuiltIn = false,
            fileSizeBytes = file.length(),
            role = role,
            targetCategory = targetCategory,
            inputSpecSummary = specSummary,
            inputWidth = inputSpec.fixedWidth,
            inputHeight = inputSpec.fixedHeight,
            isNhwc = inputSpec.isNhwc,
            isFloat16 = inputSpec.javaType == OnnxJavaType.FLOAT16,
            isUint8 = inputSpec.javaType == OnnxJavaType.UINT8,
            normalization = normalization,
            addedAtMillis = System.currentTimeMillis()
        )
    }

    private fun resolvePrimaryImageInput(session: OrtSession): InputLayoutSpec {
        val entries = session.inputInfo.entries
        val primaryEntry = entries.firstOrNull { (_, nodeInfo) ->
            val tInfo = nodeInfo.info as? TensorInfo
            tInfo != null && tInfo.shape.size == 4
        } ?: entries.firstOrNull()

        val name = primaryEntry?.key ?: session.inputNames.firstOrNull() ?: "input"
        val tensorInfo = primaryEntry?.value?.info as? TensorInfo
        val shape = tensorInfo?.shape ?: longArrayOf(1L, 3L, -1L, -1L)
        val javaType = tensorInfo?.type ?: OnnxJavaType.FLOAT

        var isNhwc = false
        var fixedH = 0
        var fixedW = 0
        if (shape.size == 4) {
            val d1 = shape[1]
            val d2 = shape[2]
            val d3 = shape[3]
            isNhwc = (d3 == 3L && d1 != 3L)
            if (isNhwc) {
                fixedH = if (d1 > 0L) d1.toInt() else 0
                fixedW = if (d2 > 0L) d2.toInt() else 0
            } else {
                fixedH = if (d2 > 0L) d2.toInt() else 0
                fixedW = if (d3 > 0L) d3.toInt() else 0
            }
        }
        return InputLayoutSpec(
            inputName = name,
            shape = shape,
            javaType = javaType,
            isNhwc = isNhwc,
            fixedWidth = fixedW,
            fixedHeight = fixedH
        )
    }

    private fun inferModelRole(
        lowerFileName: String,
        inputSpec: InputLayoutSpec,
        outputShape: LongArray?,
        session: OrtSession
    ): BgModelRole {
        if (lowerFileName.contains("yolo") ||
            lowerFileName.contains("detect") ||
            lowerFileName.contains("rtdetr") ||
            lowerFileName.contains("ssd")
        ) {
            return BgModelRole.DETECTOR
        }
        val metaNames = session.metadata.customMetadata?.keys?.joinToString(" ")?.lowercase().orEmpty()
        if ("names" in metaNames && ("stride" in metaNames || "task" in metaNames)) {
            val taskVal = session.metadata.customMetadata?.get("task")?.lowercase().orEmpty()
            if (taskVal == "detect" || taskVal.isEmpty()) {
                return BgModelRole.DETECTOR
            }
        }
        if (outputShape != null) {
            // Typical YOLOv8 detection output: [1, 84, 8400] or [1, 8400, 84] or [1, N, 6]
            if (outputShape.size == 3) {
                val d1 = outputShape[1]
                val d2 = outputShape[2]
                val looksLikeYolo = (d1 in 5L..256L && d2 >= 500L) ||
                    (d2 in 5L..256L && d1 >= 500L) ||
                    (d2 == 6L && d1 > 0L)
                if (looksLikeYolo && session.outputInfo.size == 1 && inputSpec.fixedWidth == 640 && inputSpec.fixedHeight == 640) {
                    return BgModelRole.DETECTOR
                }
            }
        }
        return BgModelRole.SEGMENTATION
    }

    private fun inferTargetCategory(
        lowerFileName: String,
        role: BgModelRole,
        session: OrtSession
    ): DetectedSubjectCategory {
        if (role == BgModelRole.DETECTOR) return DetectedSubjectCategory.GENERAL
        return when {
            lowerFileName.contains("anime") ||
                lowerFileName.contains("cartoon") ||
                lowerFileName.contains("manga") ||
                lowerFileName.contains("waifu") ||
                lowerFileName.contains("comic") -> DetectedSubjectCategory.ANIME
            lowerFileName.contains("human") ||
                lowerFileName.contains("portrait") ||
                lowerFileName.contains("person") ||
                lowerFileName.contains("selfie") ||
                lowerFileName.contains("modnet") ||
                lowerFileName.contains("rvm") -> DetectedSubjectCategory.HUMAN
            lowerFileName.contains("product") ||
                lowerFileName.contains("object") ||
                lowerFileName.contains("birefnet") ||
                lowerFileName.contains("rmbg") -> DetectedSubjectCategory.PRODUCT_OBJECT
            else -> {
                val meta = session.metadata.customMetadata?.values?.joinToString(" ")?.lowercase().orEmpty()
                when {
                    meta.contains("anime") -> DetectedSubjectCategory.ANIME
                    meta.contains("human") || meta.contains("portrait") -> DetectedSubjectCategory.HUMAN
                    else -> DetectedSubjectCategory.GENERAL
                }
            }
        }
    }

    fun inferEffectiveNormalization(model: OnnxModelMetadata, customMeta: Map<String, String>? = null): OnnxNormalizationMode {
        if (model.normalization != OnnxNormalizationMode.AUTO) {
            return model.normalization
        }
        return inferNormalization(model.fileName.lowercase(), model.role, customMeta)
    }

    private fun inferNormalization(
        lowerFileName: String,
        role: BgModelRole,
        session: OrtSession
    ): OnnxNormalizationMode {
        return inferNormalization(lowerFileName, role, session.metadata.customMetadata)
    }

    private fun inferNormalization(
        lowerFileName: String,
        role: BgModelRole,
        customMeta: Map<String, String>?
    ): OnnxNormalizationMode {
        if (role == BgModelRole.DETECTOR) return OnnxNormalizationMode.ZERO_TO_ONE
        val metaCombined = customMeta?.entries?.joinToString(" ") { "${it.key}=${it.value}" }?.lowercase().orEmpty()
        if (metaCombined.contains("0.485") && metaCombined.contains("0.229")) {
            return OnnxNormalizationMode.IMAGENET
        }
        return when {
            lowerFileName.contains("modnet") -> OnnxNormalizationMode.MINUS_ONE_TO_ONE
            lowerFileName.contains("rmbg-1") || lowerFileName.contains("rmbg1") || lowerFileName.contains("rmbg_1") ->
                OnnxNormalizationMode.HALF_CENTERED
            lowerFileName.contains("isnet") || lowerFileName.contains("dis") ->
                OnnxNormalizationMode.HALF_CENTERED
            lowerFileName.contains("birefnet") ||
                lowerFileName.contains("rmbg-2") ||
                lowerFileName.contains("rmbg2") ||
                lowerFileName.contains("rmbg_2") ||
                lowerFileName.contains("u2net") ||
                lowerFileName.contains("silueta") ||
                lowerFileName.contains("ben") -> OnnxNormalizationMode.IMAGENET
            else -> OnnxNormalizationMode.IMAGENET
        }
    }

    private fun buildSpecSummary(inputSpec: InputLayoutSpec, role: BgModelRole): String {
        val dimStr = if (inputSpec.fixedWidth > 0 && inputSpec.fixedHeight > 0) {
            "${inputSpec.fixedWidth}×${inputSpec.fixedHeight}"
        } else {
            "Dynamic"
        }
        val layout = if (inputSpec.isNhwc) "NHWC" else "NCHW"
        val dtype = when (inputSpec.javaType) {
            OnnxJavaType.FLOAT16 -> "FP16"
            OnnxJavaType.UINT8 -> "U8"
            else -> ""
        }
        val roleSuffix = if (role == BgModelRole.DETECTOR) "Detector" else layout
        return listOf(dimStr, roleSuffix, dtype).filter { it.isNotEmpty() }.joinToString(" ")
    }

    fun resolveTargetDimensions(
        sourceW: Int,
        sourceH: Int,
        model: OnnxModelMetadata,
        inputSpecWidth: Int,
        inputSpecHeight: Int
    ): Pair<Int, Int> {
        if (inputSpecWidth > 0 && inputSpecHeight > 0) {
            return inputSpecWidth to inputSpecHeight
        }
        if (model.inputWidth > 0 && model.inputHeight > 0) {
            return model.inputWidth to model.inputHeight
        }
        val lower = model.fileName.lowercase()
        return when {
            model.role == BgModelRole.DETECTOR -> 640 to 640
            lower.contains("birefnet") || lower.contains("rmbg-2") || lower.contains("rmbg2") -> 1024 to 1024
            lower.contains("isnet") || lower.contains("rmbg") -> 1024 to 1024
            lower.contains("u2net") || lower.contains("silueta") -> 320 to 320
            else -> MatteCompositor.computeModNetDimensions(sourceW, sourceH, maxEdge = 512)
        }
    }

    /**
     * Runs an ONNX object detection model (e.g. YOLOv8n) or falls back to smart visual subject analysis
     * so Smart Routing can automatically choose the best segmentation model.
     */
    fun detectSubject(
        sourceBitmap: Bitmap,
        env: OrtEnvironment?,
        detectorSession: OrtSession?,
        detectorModel: OnnxModelMetadata?
    ): SubjectDetectionResult {
        if (env != null && detectorSession != null && detectorModel != null) {
            val onnxRes = runCatching {
                runOnnxDetector(sourceBitmap, env, detectorSession, detectorModel)
            }.getOrNull()
            if (onnxRes != null) {
                return onnxRes
            }
        }
        return detectSubjectHeuristic(sourceBitmap)
    }

    private data class LetterboxResult(
        val bitmap: Bitmap,
        val targetW: Int,
        val targetH: Int,
        val scale: Float,
        val padLeft: Int,
        val padTop: Int,
        val srcW: Int,
        val srcH: Int
    )

    private fun runOnnxDetector(
        sourceBitmap: Bitmap,
        env: OrtEnvironment,
        session: OrtSession,
        model: OnnxModelMetadata
    ): SubjectDetectionResult? {
        val inputSpec = resolvePrimaryImageInput(session)
        val (targetW, targetH) = resolveTargetDimensions(
            sourceBitmap.width,
            sourceBitmap.height,
            model,
            inputSpec.fixedWidth,
            inputSpec.fixedHeight
        )
        val customLabels = parseMetadataClassNames(session.metadata.customMetadata?.get("names"))
        val labels = customLabels ?: COCO_LABELS

        val normMode = inferEffectiveNormalization(model, session.metadata.customMetadata)
        val lb = createLetterboxResult(sourceBitmap, targetW, targetH)
        val tensorMap = try {
            buildInputTensors(lb.bitmap, env, session, inputSpec, targetW, targetH, normMode)
        } finally {
            if (lb.bitmap !== sourceBitmap && !lb.bitmap.isRecycled) {
                lb.bitmap.recycle()
            }
        }
        try {
            session.run(tensorMap).use { outputs ->
                val outTensor = outputs.firstOrNull()?.value as? OnnxTensor ?: return null
                val outInfo = outTensor.info
                val shape = outInfo.shape
                val floats = readTensorAsFloats(outTensor, outInfo)
                val detections = parseYoloDetections(
                    floats = floats,
                    shape = shape,
                    labels = labels,
                    srcW = lb.srcW,
                    srcH = lb.srcH,
                    targetW = lb.targetW,
                    targetH = lb.targetH,
                    scale = lb.scale,
                    padLeft = lb.padLeft,
                    padTop = lb.padTop,
                    isFlatArtwork = looksLikeFlatIllustration(sourceBitmap)
                )
                if (detections.isEmpty()) return null

                // Pick most prominent foreground detection balancing confidence and area
                val primary = detections.maxByOrNull { det ->
                    det.confidence * (0.65f + 0.35f * (det.box.area / 0.55f).coerceIn(0f, 1f))
                } ?: detections.first()

                val minClusterConf = (primary.confidence * 0.55f).coerceAtLeast(0.28f)
                val cluster = detections.filter { it.confidence >= minClusterConf }
                val unionBox = if (cluster.isNotEmpty()) {
                    NormalizedRect(
                        left = cluster.minOf { it.box.left },
                        top = cluster.minOf { it.box.top },
                        right = cluster.maxOf { it.box.right },
                        bottom = cluster.maxOf { it.box.bottom }
                    )
                } else primary.box

                return SubjectDetectionResult(
                    category = primary.category,
                    label = primary.label.replaceFirstChar { it.uppercase() },
                    confidence = primary.confidence,
                    detectorName = "Auto Detector",
                    primaryBox = primary.box,
                    unionBox = unionBox,
                    boxes = detections
                )
            }
        } finally {
            tensorMap.values.forEach { runCatching { it.close() } }
        }
    }

    private fun createLetterboxResult(source: Bitmap, targetW: Int, targetH: Int): LetterboxResult {
        val sw = source.width.coerceAtLeast(1)
        val sh = source.height.coerceAtLeast(1)
        if (sw == targetW && sh == targetH) {
            return LetterboxResult(source, targetW, targetH, 1f, 0, 0, sw, sh)
        }
        val scale = minOf(targetW.toFloat() / sw, targetH.toFloat() / sh)
        val drawW = (sw * scale).roundToInt().coerceIn(1, targetW)
        val drawH = (sh * scale).roundToInt().coerceIn(1, targetH)
        val left = (targetW - drawW) / 2
        val top = (targetH - drawH) / 2
        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(Color.rgb(114, 114, 114))
        val scaled = Bitmap.createScaledBitmap(source, drawW, drawH, true)
        try {
            canvas.drawBitmap(scaled, left.toFloat(), top.toFloat(), null)
        } finally {
            if (scaled !== source && !scaled.isRecycled) scaled.recycle()
        }
        return LetterboxResult(out, targetW, targetH, scale, left, top, sw, sh)
    }

    fun parseYoloDetections(
        floats: FloatArray,
        shape: LongArray,
        labels: Array<String> = COCO_LABELS,
        srcW: Int = 640,
        srcH: Int = 640,
        targetW: Int = 640,
        targetH: Int = 640,
        scale: Float = 1f,
        padLeft: Int = 0,
        padTop: Int = 0,
        isFlatArtwork: Boolean = false,
        minConf: Float = 0.25f
    ): List<DetectedObjectBox> {
        if (floats.isEmpty() || shape.size < 2) return emptyList()

        data class RawDet(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val conf: Float, val cls: Int)
        val candidates = ArrayList<RawDet>(32)

        fun addCandidate(raw0: Float, raw1: Float, raw2: Float, raw3: Float, conf: Float, cls: Int, isCenterFormat: Boolean) {
            if (conf < minConf || cls !in labels.indices) return
            val looksNormalized = maxOf(abs(raw0), abs(raw1), abs(raw2), abs(raw3)) <= 1.5f && targetW >= 32
            val sx = if (looksNormalized) targetW.toFloat() else 1f
            val sy = if (looksNormalized) targetH.toFloat() else 1f
            val x1: Float
            val y1: Float
            val x2: Float
            val y2: Float
            if (isCenterFormat) {
                val cx = raw0 * sx
                val cy = raw1 * sy
                val bw = raw2 * sx
                val bh = raw3 * sy
                x1 = cx - bw * 0.5f
                y1 = cy - bh * 0.5f
                x2 = cx + bw * 0.5f
                y2 = cy + bh * 0.5f
            } else {
                x1 = raw0 * sx
                y1 = raw1 * sy
                x2 = raw2 * sx
                y2 = raw3 * sy
            }
            val safeScale = scale.coerceAtLeast(1e-5f)
            val nx1 = (((x1 - padLeft) / safeScale) / srcW.coerceAtLeast(1)).coerceIn(0f, 1f)
            val ny1 = (((y1 - padTop) / safeScale) / srcH.coerceAtLeast(1)).coerceIn(0f, 1f)
            val nx2 = (((x2 - padLeft) / safeScale) / srcW.coerceAtLeast(1)).coerceIn(0f, 1f)
            val ny2 = (((y2 - padTop) / safeScale) / srcH.coerceAtLeast(1)).coerceIn(0f, 1f)
            if (nx2 - nx1 > 0.015f && ny2 - ny1 > 0.015f) {
                candidates += RawDet(nx1, ny1, nx2, ny2, conf.coerceIn(0f, 1f), cls)
            }
        }

        when {
            // [1, N, 6] or [N, 6] post-NMS format: (x1, y1, x2, y2, score, classId)
            shape.last() == 6L -> {
                val rows = floats.size / 6
                for (i in 0 until rows) {
                    val off = i * 6
                    addCandidate(
                        floats[off], floats[off + 1], floats[off + 2], floats[off + 3],
                        floats[off + 4], floats[off + 5].roundToInt(), isCenterFormat = false
                    )
                }
            }
            // [1, 4+C, N] (standard YOLOv8 export e.g. [1, 84, 8400])
            shape.size == 3 && shape[1] in 5L..256L && (shape[2] > shape[1] || shape[2] !in 5L..256L) -> {
                val channels = shape[1].toInt()
                val anchors = shape[2].toInt()
                val numClasses = minOf(channels - 4, labels.size)
                for (a in 0 until anchors) {
                    var bestC = -1
                    var bestScore = minConf
                    for (c in 0 until numClasses) {
                        val idx = (4 + c) * anchors + a
                        if (idx < floats.size) {
                            val sc = floats[idx]
                            if (sc >= bestScore) {
                                bestScore = sc
                                bestC = c
                            }
                        }
                    }
                    if (bestC >= 0 && (3 * anchors + a) < floats.size) {
                        addCandidate(
                            floats[a], floats[anchors + a], floats[2 * anchors + a], floats[3 * anchors + a],
                            bestScore, bestC, isCenterFormat = true
                        )
                    }
                }
            }
            // [1, N, 4+C] (transposed YOLOv8 export e.g. [1, 8400, 84])
            shape.size == 3 && shape[2] in 5L..256L -> {
                val anchors = shape[1].toInt()
                val channels = shape[2].toInt()
                val numClasses = minOf(channels - 4, labels.size)
                for (a in 0 until anchors) {
                    val base = a * channels
                    if (base + 4 + numClasses > floats.size) break
                    var bestC = -1
                    var bestScore = minConf
                    for (c in 0 until numClasses) {
                        val sc = floats[base + 4 + c]
                        if (sc >= bestScore) {
                            bestScore = sc
                            bestC = c
                        }
                    }
                    if (bestC >= 0) {
                        addCandidate(
                            floats[base], floats[base + 1], floats[base + 2], floats[base + 3],
                            bestScore, bestC, isCenterFormat = true
                        )
                    }
                }
            }
        }

        if (candidates.isEmpty()) return emptyList()
        candidates.sortByDescending { it.conf }

        // IoU Non-Maximum Suppression
        val kept = ArrayList<DetectedObjectBox>(12)
        val suppressed = BooleanArray(candidates.size)
        for (i in candidates.indices) {
            if (suppressed[i]) continue
            val a = candidates[i]
            val label = labels[a.cls]
            val cat = mapLabelToCategory(label, a.conf, isFlatArtwork)
            kept += DetectedObjectBox(
                label = label,
                confidence = a.conf,
                box = NormalizedRect(a.x1, a.y1, a.x2, a.y2),
                category = cat
            )
            if (kept.size >= 12) break
            val areaA = (a.x2 - a.x1) * (a.y2 - a.y1)
            for (j in (i + 1) until candidates.size) {
                if (suppressed[j]) continue
                val b = candidates[j]
                val ix1 = maxOf(a.x1, b.x1)
                val iy1 = maxOf(a.y1, b.y1)
                val ix2 = minOf(a.x2, b.x2)
                val iy2 = minOf(a.y2, b.y2)
                if (ix2 > ix1 && iy2 > iy1) {
                    val inter = (ix2 - ix1) * (iy2 - iy1)
                    val areaB = (b.x2 - b.x1) * (b.y2 - b.y1)
                    val iou = inter / (areaA + areaB - inter).coerceAtLeast(1e-6f)
                    if (iou > 0.45f) {
                        suppressed[j] = true
                    }
                }
            }
        }
        return kept
    }

    private fun mapLabelToCategory(label: String, conf: Float, isFlatArtwork: Boolean): DetectedSubjectCategory {
        val lowerLabel = label.lowercase()
        return when {
            lowerLabel.contains("anime") || lowerLabel.contains("cartoon") ||
                lowerLabel.contains("manga") || lowerLabel.contains("comic") -> DetectedSubjectCategory.ANIME
            lowerLabel == "person" || lowerLabel.contains("human") || lowerLabel.contains("face") -> {
                if (isFlatArtwork) DetectedSubjectCategory.ANIME else DetectedSubjectCategory.HUMAN
            }
            else -> {
                if (isFlatArtwork && conf < 0.65f) DetectedSubjectCategory.ANIME else DetectedSubjectCategory.PRODUCT_OBJECT
            }
        }
    }

    fun parseYoloTopDetection(
        floats: FloatArray,
        shape: LongArray,
        labels: Array<String> = COCO_LABELS,
        minConf: Float = 0.25f
    ): Pair<String, Float>? {
        if (floats.isEmpty() || shape.size < 2) return null

        var bestClassIdx = -1
        var bestConf = 0f

        when {
            // [1, N, 6] or [N, 6] post-NMS format: (x1, y1, x2, y2, score, classId)
            shape.last() == 6L -> {
                val rows = (floats.size / 6)
                for (i in 0 until rows) {
                    val off = i * 6
                    val score = floats[off + 4]
                    val cls = floats[off + 5].roundToInt()
                    if (score > bestConf && score >= minConf && cls in labels.indices) {
                        bestConf = score
                        bestClassIdx = cls
                    }
                }
            }
            // [1, 4+C, N] (standard YOLOv8 export e.g. [1, 84, 8400])
            shape.size == 3 && shape[1] in 5L..256L && (shape[2] > shape[1] || shape[2] !in 5L..256L) -> {
                val channels = shape[1].toInt()
                val anchors = shape[2].toInt()
                val numClasses = channels - 4
                for (c in 0 until numClasses) {
                    val rowOffset = (4 + c) * anchors
                    for (a in 0 until anchors) {
                        val idx = rowOffset + a
                        if (idx < floats.size) {
                            val score = floats[idx]
                            if (score > bestConf && score >= minConf) {
                                bestConf = score
                                bestClassIdx = c
                            }
                        }
                    }
                }
            }
            // [1, N, 4+C] (transposed YOLOv8 export e.g. [1, 8400, 84])
            shape.size == 3 && shape[2] in 5L..256L -> {
                val anchors = shape[1].toInt()
                val channels = shape[2].toInt()
                val numClasses = channels - 4
                for (a in 0 until anchors) {
                    val base = a * channels
                    for (c in 0 until numClasses) {
                        val idx = base + 4 + c
                        if (idx < floats.size) {
                            val score = floats[idx]
                            if (score > bestConf && score >= minConf) {
                                bestConf = score
                                bestClassIdx = c
                            }
                        }
                    }
                }
            }
        }

        if (bestClassIdx !in labels.indices) return null
        return labels[bestClassIdx] to bestConf.coerceIn(0f, 1f)
    }

    private fun parseMetadataClassNames(raw: String?): Array<String>? {
        if (raw.isNullOrBlank()) return null
        val matches = Regex("""\d+\s*:\s*['"]([^'"]+)['"]""").findAll(raw).map { it.groupValues[1] }.toList()
        if (matches.isNotEmpty()) return matches.toTypedArray()
        return null
    }

    fun detectSubjectHeuristic(sourceBitmap: Bitmap): SubjectDetectionResult {
        val sample = Bitmap.createScaledBitmap(sourceBitmap, 72, 72, true)
        return try {
            val total = 72 * 72
            val pixels = IntArray(total)
            sample.getPixels(pixels, 0, 72, 0, 0, 72, 72)

            var skinLikeCount = 0
            var flatNeighborCount = 0
            var vividSatCount = 0

            // Border background color baseline for coarse saliency ROI box
            var bgR = 0
            var bgG = 0
            var bgB = 0
            var bgCount = 0
            for (y in 0 until 72) {
                for (x in 0 until 72) {
                    if (x <= 2 || x >= 69 || y <= 2 || y >= 69) {
                        val p = pixels[y * 72 + x]
                        if (Color.alpha(p) >= 32) {
                            bgR += Color.red(p)
                            bgG += Color.green(p)
                            bgB += Color.blue(p)
                            bgCount++
                        }
                    }
                }
            }
            val meanBgR = if (bgCount > 0) bgR / bgCount else 255
            val meanBgG = if (bgCount > 0) bgG / bgCount else 255
            val meanBgB = if (bgCount > 0) bgB / bgCount else 255

            var salMinX = 72
            var salMinY = 72
            var salMaxX = -1
            var salMaxY = -1
            var salCount = 0

            for (y in 0 until 72) {
                for (x in 0 until 72) {
                    val idx = y * 72 + x
                    val p = pixels[idx]
                    val a = Color.alpha(p)
                    if (a < 32) continue
                    val r = Color.red(p)
                    val g = Color.green(p)
                    val b = Color.blue(p)

                    val bgDist = abs(r - meanBgR) + abs(g - meanBgG) + abs(b - meanBgB)
                    if (bgDist > 52) {
                        if (x < salMinX) salMinX = x
                        if (x > salMaxX) salMaxX = x
                        if (y < salMinY) salMinY = y
                        if (y > salMaxY) salMaxY = y
                        salCount++
                    }

                    if (x in 14..58 && y in 8..60) {
                        val maxC = maxOf(r, g, b)
                        val minC = minOf(r, g, b)
                        if (r > 95 && g > 40 && b > 20 && (maxC - minC) > 15 && abs(r - g) > 15 && r > g && r > b) {
                            skinLikeCount++
                        }
                    }

                    val maxC = maxOf(r, g, b)
                    val minC = minOf(r, g, b)
                    if (maxC > 60 && (maxC - minC).toFloat() / maxC.toFloat() > 0.48f) {
                        vividSatCount++
                    }
                    if (x + 1 < 72) {
                        val np = pixels[idx + 1]
                        val diff = abs(r - Color.red(np)) + abs(g - Color.green(np)) + abs(b - Color.blue(np))
                        if (diff <= 6) flatNeighborCount++
                    }
                }
            }

            val saliencyBox = if (salCount in (total / 25)..(total * 82 / 100) && salMaxX > salMinX + 4 && salMaxY > salMinY + 4) {
                NormalizedRect(
                    left = (salMinX / 72f).coerceIn(0f, 1f),
                    top = (salMinY / 72f).coerceIn(0f, 1f),
                    right = ((salMaxX + 1) / 72f).coerceIn(0f, 1f),
                    bottom = ((salMaxY + 1) / 72f).coerceIn(0f, 1f)
                )
            } else null

            val skinRatio = skinLikeCount.toFloat() / (45f * 53f)
            val flatRatio = flatNeighborCount.toFloat() / total.toFloat()
            val vividRatio = vividSatCount.toFloat() / total.toFloat()

            when {
                flatRatio > 0.48f && vividRatio > 0.22f -> SubjectDetectionResult(
                    category = DetectedSubjectCategory.ANIME,
                    label = "Illustration / Anime",
                    confidence = (flatRatio * 0.85f).coerceIn(0.55f, 0.92f),
                    detectorName = "Smart Auto",
                    primaryBox = saliencyBox,
                    unionBox = saliencyBox
                )
                skinRatio > 0.14f -> SubjectDetectionResult(
                    category = DetectedSubjectCategory.HUMAN,
                    label = "Portrait / Person",
                    confidence = (0.55f + skinRatio).coerceIn(0.6f, 0.94f),
                    detectorName = "Smart Auto",
                    primaryBox = saliencyBox,
                    unionBox = saliencyBox
                )
                else -> SubjectDetectionResult(
                    category = DetectedSubjectCategory.PRODUCT_OBJECT,
                    label = "Product / Object",
                    confidence = 0.72f,
                    detectorName = "Smart Auto",
                    primaryBox = saliencyBox,
                    unionBox = saliencyBox
                )
            }
        } finally {
            if (sample !== sourceBitmap && !sample.isRecycled) {
                sample.recycle()
            }
        }
    }

    private fun looksLikeFlatIllustration(sourceBitmap: Bitmap): Boolean {
        val sample = Bitmap.createScaledBitmap(sourceBitmap, 64, 64, true)
        return try {
            val pixels = IntArray(64 * 64)
            sample.getPixels(pixels, 0, 64, 0, 0, 64, 64)
            var flatCount = 0
            for (y in 0 until 64) {
                for (x in 0 until 63) {
                    val p1 = pixels[y * 64 + x]
                    val p2 = pixels[y * 64 + x + 1]
                    val diff = abs(Color.red(p1) - Color.red(p2)) +
                        abs(Color.green(p1) - Color.green(p2)) +
                        abs(Color.blue(p1) - Color.blue(p2))
                    if (diff <= 4) flatCount++
                }
            }
            flatCount.toFloat() / (64f * 63f) > 0.56f
        } finally {
            if (sample !== sourceBitmap && !sample.isRecycled) sample.recycle()
        }
    }

    /**
     * Picks the best segmentation ONNX model for a detected subject category.
     */
    fun pickBestSegmentationModel(
        category: DetectedSubjectCategory,
        segmentationModels: List<OnnxModelMetadata>
    ): OnnxModelMetadata? {
        if (segmentationModels.isEmpty()) return null
        if (segmentationModels.size == 1) return segmentationModels.first()

        fun score(model: OnnxModelMetadata): Int {
            val name = model.fileName.lowercase()
            var s = 0
            if (model.targetCategory == category) s += 100
            when (category) {
                DetectedSubjectCategory.HUMAN -> {
                    when {
                        name.contains("human") -> s += 90
                        name.contains("portrait") && !name.contains("modnet") -> s += 75
                        name.contains("modnet") -> s += 65
                        name.contains("birefnet") -> s += 40
                        name.contains("rmbg") -> s += 35
                    }
                    if (name.contains("anime")) s -= 40
                }
                DetectedSubjectCategory.ANIME -> {
                    if (name.contains("anime")) s += 90
                    if (name.contains("cartoon") || name.contains("manga")) s += 80
                    if (name.contains("isnet")) s += 35
                    if (name.contains("birefnet")) s += 25
                }
                DetectedSubjectCategory.PRODUCT_OBJECT,
                DetectedSubjectCategory.GENERAL -> {
                    if (name.contains("birefnet")) s += 85
                    if (name.contains("rmbg")) s += 75
                    if (name.contains("ben")) s += 70
                    if (name.contains("isnet-general") || name.contains("isnet_general")) s += 68
                    if (name.contains("u2net") && !name.contains("human")) s += 55
                    if (name.contains("silueta")) s += 50
                    if (name.contains("anime")) s -= 20
                }
            }
            if (!model.isBuiltIn) s += 5 // Prefer user-imported specialized models on tie
            return s
        }

        return segmentationModels.maxByOrNull { score(it) }
    }

    /**
     * Runs any segmentation/matting ONNX model dynamically by inspecting its input/output tensors
     * at runtime and adapting resolution, color layout (NCHW/NHWC), data type, and normalization.
     */
    fun runSegmentationModel(
        sourceBitmap: Bitmap,
        env: OrtEnvironment,
        session: OrtSession,
        model: OnnxModelMetadata
    ): Pair<MattePrediction, Float> {
        val inputSpec = resolvePrimaryImageInput(session)
        val (targetW, targetH) = resolveTargetDimensions(
            sourceBitmap.width,
            sourceBitmap.height,
            model,
            inputSpec.fixedWidth,
            inputSpec.fixedHeight
        )
        val normMode = inferEffectiveNormalization(model, session.metadata.customMetadata)
        val inputTensors = buildInputTensors(sourceBitmap, env, session, inputSpec, targetW, targetH, normMode)
        try {
            session.run(inputTensors).use { outputs ->
                val (rawFloats, outW, outH) = extractBestMaskTensor(outputs, targetW, targetH)
                val processed = postProcessMaskValues(rawFloats, outW, outH, model)
                val quality = computeMatteQualityScore(processed, outW, outH)
                return MattePrediction(alpha = processed, width = outW, height = outH) to quality
            }
        } finally {
            inputTensors.values.forEach { runCatching { it.close() } }
        }
    }

    private fun buildInputTensors(
        sourceBitmap: Bitmap,
        env: OrtEnvironment,
        session: OrtSession,
        primarySpec: InputLayoutSpec,
        targetW: Int,
        targetH: Int,
        normMode: OnnxNormalizationMode
    ): Map<String, OnnxTensor> {
        val result = LinkedHashMap<String, OnnxTensor>()
        val resized = if (sourceBitmap.width == targetW && sourceBitmap.height == targetH) {
            sourceBitmap
        } else {
            Bitmap.createScaledBitmap(sourceBitmap, targetW, targetH, true)
        }
        try {
            val count = targetW * targetH
            val pixels = IntArray(count)
            resized.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)

            val shape = if (primarySpec.isNhwc) {
                longArrayOf(1L, targetH.toLong(), targetW.toLong(), 3L)
            } else {
                longArrayOf(1L, 3L, targetH.toLong(), targetW.toLong())
            }

            val primaryTensor = when (primarySpec.javaType) {
                OnnxJavaType.UINT8 -> {
                    val buf = ByteBuffer.allocateDirect(3 * count).order(ByteOrder.nativeOrder())
                    if (primarySpec.isNhwc) {
                        for (i in 0 until count) {
                            val p = pixels[i]
                            val a = Color.alpha(p)
                            buf.put((if (a == 0) 255 else Color.red(p)).toByte())
                            buf.put((if (a == 0) 255 else Color.green(p)).toByte())
                            buf.put((if (a == 0) 255 else Color.blue(p)).toByte())
                        }
                    } else {
                        for (c in 0..2) {
                            for (i in 0 until count) {
                                val p = pixels[i]
                                val a = Color.alpha(p)
                                val v = when (c) {
                                    0 -> if (a == 0) 255 else Color.red(p)
                                    1 -> if (a == 0) 255 else Color.green(p)
                                    else -> if (a == 0) 255 else Color.blue(p)
                                }
                                buf.put(v.toByte())
                            }
                        }
                    }
                    buf.rewind()
                    OnnxTensor.createTensor(env, buf, shape, OnnxJavaType.UINT8)
                }
                OnnxJavaType.FLOAT16 -> {
                    val floats = buildNormalizedFloatArray(pixels, count, primarySpec.isNhwc, normMode)
                    val buf = ByteBuffer.allocateDirect(floats.size * 2).order(ByteOrder.nativeOrder())
                    for (f in floats) {
                        buf.putShort(floatToFloat16(f))
                    }
                    buf.rewind()
                    OnnxTensor.createTensor(env, buf, shape, OnnxJavaType.FLOAT16)
                }
                else -> {
                    val floats = buildNormalizedFloatArray(pixels, count, primarySpec.isNhwc, normMode)
                    val fb = FloatBuffer.wrap(floats)
                    OnnxTensor.createTensor(env, fb, shape)
                }
            }
            result[primarySpec.inputName] = primaryTensor

            // Populate any auxiliary inputs (e.g., downsample_ratio or recurrent hidden states) safely
            for ((name, nodeInfo) in session.inputInfo) {
                if (name == primarySpec.inputName) continue
                val tInfo = nodeInfo.info as? TensorInfo ?: continue
                val auxShape = tInfo.shape.map { if (it <= 0L) 1L else it }.toLongArray()
                val auxLen = auxShape.fold(1L) { acc, d -> acc * d }.toInt().coerceAtLeast(1)
                val auxArr = FloatArray(auxLen)
                if (name.lowercase().contains("downsample")) {
                    auxArr[0] = 0.25f
                }
                result[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(auxArr), auxShape)
            }
            return result
        } finally {
            if (resized !== sourceBitmap && !resized.isRecycled) {
                resized.recycle()
            }
        }
    }

    fun buildNormalizedFloatArray(
        pixels: IntArray,
        count: Int,
        isNhwc: Boolean,
        normMode: OnnxNormalizationMode
    ): FloatArray {
        val out = FloatArray(3 * count)

        fun normChannel(v: Float, ch: Int): Float = when (normMode) {
            OnnxNormalizationMode.MINUS_ONE_TO_ONE -> (v / 127.5f) - 1f
            OnnxNormalizationMode.HALF_CENTERED -> (v / 255f) - 0.5f
            OnnxNormalizationMode.ZERO_TO_ONE -> v / 255f
            OnnxNormalizationMode.AUTO,
            OnnxNormalizationMode.IMAGENET -> {
                val f = v / 255f
                when (ch) {
                    0 -> (f - 0.485f) / 0.229f
                    1 -> (f - 0.456f) / 0.224f
                    else -> (f - 0.406f) / 0.225f
                }
            }
        }

        if (isNhwc) {
            for (i in 0 until count) {
                val p = pixels[i]
                val a = Color.alpha(p)
                val r = if (a == 0) 255f else Color.red(p).toFloat()
                val g = if (a == 0) 255f else Color.green(p).toFloat()
                val b = if (a == 0) 255f else Color.blue(p).toFloat()
                val base = i * 3
                out[base] = normChannel(r, 0)
                out[base + 1] = normChannel(g, 1)
                out[base + 2] = normChannel(b, 2)
            }
        } else {
            val gOffset = count
            val bOffset = count * 2
            for (i in 0 until count) {
                val p = pixels[i]
                val a = Color.alpha(p)
                val r = if (a == 0) 255f else Color.red(p).toFloat()
                val g = if (a == 0) 255f else Color.green(p).toFloat()
                val b = if (a == 0) 255f else Color.blue(p).toFloat()
                out[i] = normChannel(r, 0)
                out[gOffset + i] = normChannel(g, 1)
                out[bOffset + i] = normChannel(b, 2)
            }
        }
        return out
    }

    private fun extractBestMaskTensor(
        outputs: OrtSession.Result,
        fallbackW: Int,
        fallbackH: Int
    ): Triple<FloatArray, Int, Int> {
        var bestEntry: Pair<OnnxTensor, TensorInfo>? = null
        var bestScore = -1

        val allEntries = outputs.mapNotNull { entry ->
            val tensor = entry.value as? OnnxTensor ?: return@mapNotNull null
            val info = tensor.info
            Triple(entry.key, tensor, info)
        }

        for ((idx, triple) in allEntries.withIndex()) {
            val (name, tensor, info) = triple
            val shape = info.shape
            var score = 0
            val lname = name.lowercase()
            if (lname == "d0" || lname.contains("matte") || lname.contains("alpha") || lname.contains("mask") || lname.contains("output")) {
                score += 40
            }
            if (shape.size == 4 && shape[1] == 1L && shape[2] == fallbackH.toLong() && shape[3] == fallbackW.toLong()) {
                score += 100
                // BiRefNet multi-scale outputs often place the finest refined map last
                score += idx
            } else if (shape.size == 4 && shape[3] == 1L && shape[1] == fallbackH.toLong() && shape[2] == fallbackW.toLong()) {
                score += 95
            } else if (shape.size == 3 && shape[1] == fallbackH.toLong() && shape[2] == fallbackW.toLong()) {
                score += 90
            } else if (shape.size == 4 && (shape[1] == 1L || shape[1] == 2L)) {
                score += 60
            } else if (shape.size == 2 || shape.size == 3) {
                score += 30
            }
            if (score > bestScore) {
                bestScore = score
                bestEntry = tensor to info
            }
        }

        val (tensor, info) = bestEntry ?: error("Model returned no compatible mask output tensor.")
        val shape = info.shape
        val raw = readTensorAsFloats(tensor, info)

        return when {
            // [1, 2, H, W] -> 2-class (background, foreground) softmax
            shape.size == 4 && shape[1] == 2L -> {
                val h = shape[2].toInt().coerceAtLeast(1)
                val w = shape[3].toInt().coerceAtLeast(1)
                val count = minOf(w * h, raw.size / 2)
                val fg = FloatArray(count)
                for (i in 0 until count) {
                    val bgLogit = raw[i]
                    val fgLogit = raw[count + i]
                    val maxL = maxOf(bgLogit, fgLogit)
                    val eb = exp((bgLogit - maxL).toDouble())
                    val ef = exp((fgLogit - maxL).toDouble())
                    fg[i] = (ef / (eb + ef)).toFloat()
                }
                Triple(fg, w, h)
            }
            shape.size == 4 && shape[3] == 1L -> {
                val h = shape[1].toInt().coerceAtLeast(1)
                val w = shape[2].toInt().coerceAtLeast(1)
                Triple(raw, w, h)
            }
            shape.size == 4 -> {
                val h = shape[2].toInt().coerceAtLeast(1)
                val w = shape[3].toInt().coerceAtLeast(1)
                Triple(raw, w, h)
            }
            shape.size == 3 -> {
                val h = shape[1].toInt().coerceAtLeast(1)
                val w = shape[2].toInt().coerceAtLeast(1)
                Triple(raw, w, h)
            }
            shape.size == 2 -> {
                val h = shape[0].toInt().coerceAtLeast(1)
                val w = shape[1].toInt().coerceAtLeast(1)
                Triple(raw, w, h)
            }
            else -> Triple(raw, fallbackW, fallbackH)
        }
    }

    fun postProcessMaskValues(
        raw: FloatArray,
        width: Int,
        height: Int,
        model: OnnxModelMetadata
    ): FloatArray {
        val count = (width * height).coerceAtMost(raw.size)
        if (count <= 0) return FloatArray(0)

        var minV = Float.POSITIVE_INFINITY
        var maxV = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            val v = raw[i]
            if (v.isFinite()) {
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }
        }

        // If raw outputs are unnormalized logits (outside [0, 1]), apply sigmoid
        val isLogits = (minV < -0.05f || maxV > 1.05f)
        val afterSigmoid = FloatArray(count)
        if (isLogits) {
            for (i in 0 until count) {
                val v = raw[i]
                afterSigmoid[i] = if (v.isFinite()) {
                    val clamped = v.coerceIn(-30f, 30f)
                    (1.0 / (1.0 + exp(-clamped.toDouble()))).toFloat()
                } else 0f
            }
        } else {
            for (i in 0 until count) {
                val v = raw[i]
                afterSigmoid[i] = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
            }
        }

        val lower = model.fileName.lowercase()
        val shouldMinMax = !isLogits && (lower.contains("u2net") || lower.contains("rmbg") || lower.contains("isnet"))
        return MatteCompositor.normalizeMatte(afterSigmoid, width, height, minMaxNormalize = shouldMinMax)
    }

    fun computeMatteQualityScore(alpha: FloatArray, width: Int, height: Int): Float {
        if (alpha.isEmpty() || width <= 1 || height <= 1) return 0f
        var decisiveCount = 0
        var edgeSharpSum = 0f
        var edgeCount = 0
        val count = minOf(alpha.size, width * height)
        for (i in 0 until count) {
            val a = alpha[i]
            if (a <= 0.12f || a >= 0.88f) decisiveCount++
        }
        for (y in 0 until height - 1) {
            val row = y * width
            for (x in 0 until width - 1) {
                val a = alpha[row + x]
                val dx = abs(a - alpha[row + x + 1])
                val dy = abs(a - alpha[row + width + x])
                val grad = maxOf(dx, dy)
                if (grad > 0.08f) {
                    edgeSharpSum += grad
                    edgeCount++
                }
            }
        }
        val decisiveness = decisiveCount.toFloat() / count.toFloat()
        val sharpness = if (edgeCount > 0) (edgeSharpSum / edgeCount).coerceIn(0f, 1f) else 0.5f
        return (decisiveness * 0.65f + sharpness * 0.35f).coerceIn(0f, 1f)
    }

    private fun readTensorAsFloats(tensor: OnnxTensor, info: TensorInfo): FloatArray {
        val total = info.shape.fold(1L) { acc, d -> acc * d.coerceAtLeast(1L) }.toInt().coerceAtLeast(0)
        return when (info.type) {
            OnnxJavaType.FLOAT16 -> {
                val sb = tensor.shortBuffer
                sb.rewind()
                val n = minOf(total, sb.remaining())
                val out = FloatArray(n)
                for (i in 0 until n) {
                    out[i] = float16ToFloat(sb.get())
                }
                out
            }
            OnnxJavaType.UINT8 -> {
                val bb = tensor.byteBuffer
                bb.rewind()
                val n = minOf(total, bb.remaining())
                val out = FloatArray(n)
                for (i in 0 until n) {
                    out[i] = (bb.get().toInt() and 0xFF) / 255f
                }
                out
            }
            else -> {
                val fb = tensor.floatBuffer
                fb.rewind()
                val n = minOf(total, fb.remaining())
                val out = FloatArray(n)
                fb.get(out, 0, n)
                out
            }
        }
    }

    private fun floatToFloat16(value: Float): Short {
        val bits = java.lang.Float.floatToIntBits(value)
        val sign = (bits ushr 16) and 0x8000
        var valBits = (bits and 0x7FFFFFFF) + 0x1000
        if (valBits >= 0x47800000) {
            return if ((bits and 0x7FFFFFFF) >= 0x47800000) {
                if (valBits < 0x7F800000) (sign or 0x7C00).toShort()
                else (sign or 0x7C00 or ((bits and 0x007FFFFF) ushr 13)).toShort()
            } else {
                (sign or 0x7BFF).toShort()
            }
        }
        if (valBits >= 0x38800000) {
            return (sign or ((valBits - 0x38000000) ushr 13)).toShort()
        }
        if (valBits < 0x33000000) {
            return sign.toShort()
        }
        valBits = (bits and 0x7FFFFFFF) ushr 23
        return (sign or (((bits and 0x007FFFFF) or 0x00800000) + (0x800000 ushr (valBits - 102)) ushr (126 - valBits))).toShort()
    }

    private fun float16ToFloat(hbits: Short): Float {
        val bits = hbits.toInt() and 0xFFFF
        var mant = bits and 0x03FF
        var exp = bits and 0x7C00
        if (exp == 0x7C00) {
            exp = 0x3FC00
        } else if (exp != 0) {
            exp += 0x1C000
            if (mant == 0 && exp > 0x1C400) {
                return java.lang.Float.intBitsToFloat(((bits and 0x8000) shl 16) or (exp shl 13) or 0x3FF)
            }
        } else if (mant != 0) {
            exp = 0x1C400
            do {
                mant = mant shl 1
                exp -= 0x400
            } while ((mant and 0x400) == 0)
            mant = mant and 0x3FF
        }
        return java.lang.Float.intBitsToFloat(((bits and 0x8000) shl 16) or ((exp or mant) shl 13))
    }
}
