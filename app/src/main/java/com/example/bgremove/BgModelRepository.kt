package com.example.bgremove

import ai.onnxruntime.OrtEnvironment
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream

class BgModelRepository(private val context: Context) {

    private val modelsDir = File(context.filesDir, "onnx_models")
    private val registryFile = File(modelsDir, "registry.json")
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    private val _models = MutableStateFlow<List<OnnxModelMetadata>>(emptyList())
    val models: StateFlow<List<OnnxModelMetadata>> = _models.asStateFlow()

    companion object {
        private const val MAX_ZIP_ENTRIES = 250
        private const val MAX_SINGLE_ONNX_BYTES = 700L * 1024L * 1024L
        private const val MAX_TOTAL_EXTRACTED_BYTES = 2000L * 1024L * 1024L
    }

    fun hasBuiltInModNetAsset(): Boolean {
        return runCatching {
            val list = context.assets.list("models").orEmpty()
            "modnet_photographic_portrait_matting.onnx" in list
        }.getOrDefault(false)
    }

    fun hasBuiltInSiluetaAsset(): Boolean {
        return runCatching {
            val list = context.assets.list("models").orEmpty()
            "silueta.onnx" in list
        }.getOrDefault(false)
    }

    suspend fun initialize() = withContext(Dispatchers.IO) {
        refreshModels()
    }

    fun refreshModels(): List<OnnxModelMetadata> {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        val stored = loadRegistry().filter { meta ->
            !meta.isBuiltIn && meta.filePath.isNotBlank() && File(meta.filePath).let { it.exists() && it.length() > 64L }
        }
        val builtIn = buildBuiltInList()
        val combined = (builtIn + stored).distinctBy { it.id }
        _models.value = combined
        return combined
    }

    private fun buildBuiltInList(): List<OnnxModelMetadata> {
        val list = mutableListOf<OnnxModelMetadata>()
        if (hasBuiltInModNetAsset()) {
            val assetSize = runCatching {
                context.assets.openFd(BgRemovalModel.MODNET.assetFileName).use { it.length }
            }.getOrElse { 25L * 1024L * 1024L }
            list += OnnxModelMetadata(
                id = "builtin:MODNET",
                displayName = "MODNet (Default)",
                fileName = "modnet_photographic_portrait_matting.onnx",
                filePath = "",
                isBuiltIn = true,
                fileSizeBytes = assetSize,
                role = BgModelRole.SEGMENTATION,
                targetCategory = DetectedSubjectCategory.HUMAN,
                inputSpecSummary = "512×N NCHW",
                inputWidth = 0,
                inputHeight = 0,
                isNhwc = false,
                normalization = OnnxNormalizationMode.MINUS_ONE_TO_ONE,
                addedAtMillis = 0L
            )
        }
        if (hasBuiltInSiluetaAsset()) {
            val siluetaSize = runCatching {
                context.assets.openFd("models/silueta.onnx").use { it.length }
            }.getOrElse { 44L * 1024L * 1024L }
            list += OnnxModelMetadata(
                id = "builtin:SILUETA",
                displayName = "Silueta (Built-in)",
                fileName = "silueta.onnx",
                filePath = "",
                isBuiltIn = true,
                fileSizeBytes = siluetaSize,
                role = BgModelRole.SEGMENTATION,
                targetCategory = DetectedSubjectCategory.PRODUCT_OBJECT,
                inputSpecSummary = "320×320 NCHW",
                inputWidth = 320,
                inputHeight = 320,
                isNhwc = false,
                normalization = OnnxNormalizationMode.IMAGENET,
                addedAtMillis = 0L
            )
        }
        return list
    }

    suspend fun importFromUris(uris: List<Uri>): ImportModelsResult = withContext(Dispatchers.IO) {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        val imported = mutableListOf<OnnxModelMetadata>()
        var skipped = 0
        var lastError: String? = null

        val env = runCatching { OrtEnvironment.getEnvironment() }.getOrNull()

        for (uri in uris) {
            val displayName = resolveDisplayName(uri) ?: "model_${UUID.randomUUID()}.onnx"
            val lower = displayName.lowercase()
            val tmpCopy = File(context.cacheDir, "onnx_import_${UUID.randomUUID()}_$displayName")
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tmpCopy).use { out ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: run {
                    skipped++
                    continue
                }

                if (tmpCopy.length() <= 16L) {
                    skipped++
                    continue
                }

                val isZip = lower.endsWith(".zip") || hasZipMagic(tmpCopy)
                if (isZip) {
                    val outcome = importZipArchive(tmpCopy, env)
                    imported.addAll(outcome.imported)
                    skipped += outcome.skippedCount
                    if (outcome.errorMessage != null) lastError = outcome.errorMessage
                } else if (lower.endsWith(".onnx") || !isZip) {
                    if (!lower.endsWith(".onnx")) {
                        // Still try inspecting if user picked an unnamed file, otherwise skip
                        if (env == null) {
                            skipped++
                            continue
                        }
                    }
                    val targetName = sanitizeFileName(
                        if (lower.endsWith(".onnx")) displayName else "$displayName.onnx"
                    )
                    val destFile = File(modelsDir, targetName)
                    copyFileOverwrite(tmpCopy, destFile)
                    val meta = inspectOrFallback(env, destFile)
                    if (meta != null) {
                        imported.add(meta)
                    } else {
                        runCatching { destFile.delete() }
                        skipped++
                        lastError = "$displayName is not a valid ONNX model."
                    }
                }
            } catch (t: Throwable) {
                lastError = t.message ?: "Failed to import $displayName"
                skipped++
            } finally {
                runCatching { tmpCopy.delete() }
            }
        }

        if (imported.isNotEmpty()) {
            val current = loadRegistry().filter { meta ->
                !meta.isBuiltIn && File(meta.filePath).exists()
            }.toMutableList()
            for (item in imported) {
                current.removeAll { it.id == item.id || it.fileName == item.fileName }
                current.add(0, item)
            }
            saveRegistry(current)
        }

        refreshModels()
        ImportModelsResult(
            imported = imported,
            skippedCount = skipped,
            errorMessage = if (imported.isEmpty()) lastError else null
        )
    }

    fun importZipFileDirectly(zipFile: File, env: OrtEnvironment? = runCatching { OrtEnvironment.getEnvironment() }.getOrNull()): ImportModelsResult {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        val outcome = importZipArchive(zipFile, env)
        if (outcome.imported.isNotEmpty()) {
            val current = loadRegistry().filter { !it.isBuiltIn && File(it.filePath).exists() }.toMutableList()
            for (item in outcome.imported) {
                current.removeAll { it.id == item.id || it.fileName == item.fileName }
                current.add(0, item)
            }
            saveRegistry(current)
            refreshModels()
        }
        return outcome
    }

    private fun importZipArchive(zipFile: File, env: OrtEnvironment?): ImportModelsResult {
        val imported = mutableListOf<OnnxModelMetadata>()
        var skipped = 0
        var errorMsg: String? = null
        val tempExtractDir = File(context.cacheDir, "onnx_zip_${UUID.randomUUID()}").apply { mkdirs() }
        val canonicalRoot = tempExtractDir.canonicalPath

        try {
            var entriesSeen = 0
            var totalBytes = 0L
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) continue
                    entriesSeen++
                    if (entriesSeen > MAX_ZIP_ENTRIES) {
                        throw IllegalStateException("ZIP archive exceeds $MAX_ZIP_ENTRIES entries limit.")
                    }
                    val entryName = entry.name.replace('\\', '/').trimStart('/')
                    if (entryName.startsWith("__MACOSX/") || entryName.contains("/._")) {
                        skipped++
                        continue
                    }
                    val ext = entryName.substringAfterLast('.', "").lowercase()
                    if (ext != "onnx") {
                        skipped++
                        continue
                    }

                    val safeTemp = File(tempExtractDir, entryName)
                    if (!safeTemp.canonicalPath.startsWith(canonicalRoot + File.separator)) {
                        throw SecurityException("Blocked unsafe ZIP path: $entryName")
                    }
                    safeTemp.parentFile?.mkdirs()

                    val buffer = ByteArray(32 * 1024)
                    var fileBytes = 0L
                    FileOutputStream(safeTemp).use { fos ->
                        while (true) {
                            val r = zis.read(buffer)
                            if (r <= 0) break
                            fileBytes += r
                            totalBytes += r
                            if (fileBytes > MAX_SINGLE_ONNX_BYTES) {
                                throw IllegalStateException("ONNX file in ZIP exceeds size limit.")
                            }
                            if (totalBytes > MAX_TOTAL_EXTRACTED_BYTES) {
                                throw IllegalStateException("ZIP decompressed size exceeds limit.")
                            }
                            fos.write(buffer, 0, r)
                        }
                    }

                    val leafName = sanitizeFileName(safeTemp.name)
                    val destFile = File(modelsDir, leafName)
                    copyFileOverwrite(safeTemp, destFile)
                    val meta = inspectOrFallback(env, destFile)
                    if (meta != null) {
                        imported.add(meta)
                    } else {
                        runCatching { destFile.delete() }
                        skipped++
                    }
                }
            }
        } catch (t: Throwable) {
            errorMsg = t.message ?: "Failed to extract ONNX models from ZIP"
        } finally {
            runCatching { tempExtractDir.deleteRecursively() }
        }

        return ImportModelsResult(imported = imported, skippedCount = skipped, errorMessage = errorMsg)
    }

    private fun inspectOrFallback(env: OrtEnvironment?, file: File): OnnxModelMetadata? {
        if (!file.exists() || file.length() <= 64L) return null
        if (env != null) {
            val inspected = runCatching {
                DynamicOnnxEngine.inspectModelFile(env, file)
            }.getOrNull()
            if (inspected != null) return inspected
            // If OrtEnvironment threw because model failed to load, check whether it's an invalid file
            // vs unsupported opset on current device; only reject clearly corrupt/non-protobuf files.
        }
        val lower = file.name.lowercase()
        val role = if (lower.contains("yolo") || lower.contains("detect") || lower.contains("det_")) {
            BgModelRole.DETECTOR
        } else {
            BgModelRole.SEGMENTATION
        }
        val category = when {
            lower.contains("anime") || lower.contains("cartoon") -> DetectedSubjectCategory.ANIME
            lower.contains("human") || lower.contains("portrait") || lower.contains("modnet") -> DetectedSubjectCategory.HUMAN
            lower.contains("birefnet") || lower.contains("rmbg") -> DetectedSubjectCategory.PRODUCT_OBJECT
            else -> DetectedSubjectCategory.GENERAL
        }
        return OnnxModelMetadata(
            id = "imported:${file.name}",
            displayName = file.name,
            fileName = file.name,
            filePath = file.absolutePath,
            isBuiltIn = false,
            fileSizeBytes = file.length(),
            role = role,
            targetCategory = category,
            inputSpecSummary = if (role == BgModelRole.DETECTOR) "640×640 Detector" else "Dynamic",
            normalization = OnnxNormalizationMode.AUTO,
            addedAtMillis = System.currentTimeMillis()
        )
    }

    suspend fun updateNormalization(modelId: String, mode: OnnxNormalizationMode) = withContext(Dispatchers.IO) {
        val current = loadRegistry().map { meta ->
            if (meta.id == modelId) meta.copy(normalization = mode) else meta
        }
        saveRegistry(current)
        refreshModels()
    }

    suspend fun deleteImportedModel(modelId: String): Boolean = withContext(Dispatchers.IO) {
        val current = loadRegistry().toMutableList()
        val target = current.firstOrNull { it.id == modelId } ?: return@withContext false
        if (target.isBuiltIn) return@withContext false
        runCatching { File(target.filePath).delete() }
        current.removeAll { it.id == modelId }
        saveRegistry(current)
        refreshModels()
        true
    }

    private fun loadRegistry(): List<OnnxModelMetadata> {
        if (!registryFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<OnnxModelMetadata>>(registryFile.readText())
        }.getOrDefault(emptyList())
    }

    private fun saveRegistry(list: List<OnnxModelMetadata>) {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        runCatching {
            registryFile.writeText(json.encodeToString(list))
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.lastPathSegment
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun hasZipMagic(file: File): Boolean {
        return runCatching {
            FileInputStream(file).use { fis ->
                val b0 = fis.read()
                val b1 = fis.read()
                b0 == 0x50 && b1 == 0x4B
            }
        }.getOrDefault(false)
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return if (cleaned.isBlank()) "model_${UUID.randomUUID()}.onnx" else cleaned
    }

    private fun copyFileOverwrite(src: File, dst: File) {
        dst.parentFile?.mkdirs()
        val tmp = File(dst.parentFile, "${dst.name}.tmp")
        FileInputStream(src).use { input ->
            FileOutputStream(tmp).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        if (dst.exists()) dst.delete()
        if (!tmp.renameTo(dst)) {
            tmp.copyTo(dst, overwrite = true)
            tmp.delete()
        }
    }
}
