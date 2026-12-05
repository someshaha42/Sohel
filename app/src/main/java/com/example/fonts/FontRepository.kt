package com.example.fonts

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class FontRepository(
    private val context: Context,
    val renderEngine: FontRenderEngine
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val importedDir = File(context.filesDir, "imported_fonts")
    private val unwrappedDir = File(context.filesDir, "imported_fonts/unwrapped")
    private val registryFile = File(importedDir, "registry.json")
    private val bundledRegistryFile = File(importedDir, "bundled_registry_v3.json")
    private val emojiClassifierMarkerFile = File(importedDir, "emoji_classifier_v2.flag")

    companion object {
        const val DEFAULT_APP_EMOJI_FONT_ID = "bundled:iOS 26.4 EMOJIS.ttf"
        const val DEFAULT_APP_EMOJI_FILE_NAME = "iOS 26.4 EMOJIS.ttf"
        const val DEFAULT_APP_EMOJI_DISPLAY_NAME = "iOS 26.4 EMOJIS"
        @Volatile
        private var inMemoryBundledCache: List<FontMetadata>? = null
    }
    private val historyFile = File(importedDir, "import_history.json")
    private val archiveExtractor = FontArchiveExtractor(context)

    private val _fonts = MutableStateFlow<List<FontMetadata>>(emptyList())
    val fonts: StateFlow<List<FontMetadata>> = _fonts.asStateFlow()

    private val _selectedFontId = MutableStateFlow("bundled:Roboto.ttf")
    val selectedFontId: StateFlow<String> = _selectedFontId.asStateFlow()

    private val _importProgress = MutableStateFlow(FontImportProgress())
    val importProgress: StateFlow<FontImportProgress> = _importProgress.asStateFlow()

    private val _importHistory = MutableStateFlow<List<ImportHistoryEntry>>(emptyList())
    val importHistory: StateFlow<List<ImportHistoryEntry>> = _importHistory.asStateFlow()

    private var initialized = false

    suspend fun initialize() = withContext(Dispatchers.IO) {
        if (initialized) return@withContext
        importedDir.mkdirs()
        unwrappedDir.mkdirs()

        val bundled = scanBundledFontsDirectory()
        val rawImported = loadImportedRegistry().filter { meta ->
            File(meta.storagePath).exists() &&
                (meta.renderablePath == null || File(meta.renderablePath).exists())
        }
        val imported = if (!emojiClassifierMarkerFile.exists() && rawImported.isNotEmpty()) {
            val refreshed = rawImported.map { meta ->
                val targetFile = File(meta.renderablePath ?: meta.storagePath)
                val bytes = runCatching { targetFile.readBytes() }.getOrNull() ?: return@map meta
                val inspection = TrueTypeTableParser.inspectBytes(bytes, meta.fileName)
                if (inspection.isValid) {
                    meta.copy(
                        classification = inspection.classification,
                        colorTableType = inspection.colorTableType,
                        hasEmojiCoverage = inspection.hasEmojiCoverage,
                        unicodeCoverageCount = inspection.unicodeCoverageCount,
                        bitmapStrikePpem = inspection.bitmapStrikePpem
                    )
                } else {
                    meta
                }
            }
            saveImportedRegistry(refreshed)
            runCatching { emojiClassifierMarkerFile.writeText("v2") }
            refreshed
        } else {
            if (!emojiClassifierMarkerFile.exists()) {
                runCatching { emojiClassifierMarkerFile.writeText("v2") }
            }
            rawImported
        }
        val combined = bundled + imported
        renderEngine.registerFonts(combined)
        _fonts.value = combined

        val defaultId = bundled.firstOrNull { it.isDefaultMandatory }?.id
            ?: bundled.firstOrNull()?.id
            ?: "bundled:Roboto.ttf"
        _selectedFontId.value = defaultId

        _importHistory.value = loadHistory()
        initialized = true
    }

    fun selectFont(fontId: String) {
        if (_fonts.value.any { it.id == fontId }) {
            _selectedFontId.value = fontId
        }
    }

    /**
     * Dynamically scans the dedicated project Fonts folder (`assets/Fonts/`) on every initialization.
     * Any newly added font file dropped into `app/src/main/assets/Fonts/` is discovered automatically
     * on subsequent builds without hardcoding filenames.
     */
    private fun scanBundledFontsDirectory(): List<FontMetadata> {
        inMemoryBundledCache?.let { return it }

        val assetFiles = context.assets.list("Fonts")?.sorted() ?: emptyList()
        val supportedExts = setOf("ttf", "otf", "ttc", "otc", "woff", "woff2")
        val validAssetNames = assetFiles.filter { fileName ->
            fileName.substringAfterLast('.', "").lowercase() in supportedExts
        }

        val cached = loadBundledRegistryCache()
        if (cached.isNotEmpty() && cached.map { it.fileName }.sorted() == validAssetNames) {
            val sortedCached = cached.sortedWith(
                compareByDescending<FontMetadata> { it.isDefaultMandatory }
                    .thenBy { it.displayName.lowercase() }
            )
            inMemoryBundledCache = sortedCached
            return sortedCached
        }

        val results = mutableListOf<FontMetadata>()

        for (fileName in validAssetNames) {
            val assetPath = "Fonts/$fileName"
            val bytes = runCatching {
                context.assets.open(assetPath).use { it.readBytes() }
            }.getOrNull() ?: continue

            val inspection = TrueTypeTableParser.inspectBytes(bytes, fileName)
            val isDefault = fileName.equals("Roboto.ttf", ignoreCase = true) ||
                inspection.displayName.equals("Roboto", ignoreCase = true)
            val isBundledIosEmoji = fileName.equals(DEFAULT_APP_EMOJI_FILE_NAME, ignoreCase = true)
            val resolvedDisplayName = if (isBundledIosEmoji) {
                DEFAULT_APP_EMOJI_DISPLAY_NAME
            } else {
                inspection.displayName
            }

            val summary = when {
                isDefault -> "Built-in default font • Works offline • ${inspection.glyphCount} glyphs"
                isBundledIosEmoji -> "Built-in iOS 26.4 Emoji • ${inspection.colorTableType.label} • ${inspection.glyphCount} glyphs"
                else -> "Bundled in Fonts/ • ${inspection.format.label} • ${inspection.glyphCount} glyphs"
            }

            results.add(
                FontMetadata(
                    id = "bundled:$fileName",
                    displayName = resolvedDisplayName,
                    fileName = fileName,
                    source = FontSource.BUNDLED,
                    format = inspection.format,
                    classification = inspection.classification,
                    colorTableType = inspection.colorTableType,
                    tableTags = inspection.tableTags,
                    glyphCount = inspection.glyphCount,
                    unicodeCoverageCount = inspection.unicodeCoverageCount,
                    hasEmojiCoverage = inspection.hasEmojiCoverage,
                    bitmapStrikePpem = inspection.bitmapStrikePpem,
                    sha256Hash = inspection.sha256,
                    fileSizeBytes = bytes.size.toLong(),
                    storagePath = assetPath,
                    isDefaultMandatory = isDefault,
                    compatibilityWarnings = inspection.warnings,
                    isValid = inspection.isValid,
                    statusSummary = summary
                )
            )
        }

        // Ensure mandatory default Roboto appears first
        val sorted = results.sortedWith(
            compareByDescending<FontMetadata> { it.isDefaultMandatory }
                .thenBy { it.displayName.lowercase() }
        )
        inMemoryBundledCache = sorted
        saveBundledRegistryCache(sorted)
        return sorted
    }

    suspend fun importFontUris(uris: List<Uri>) = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext
        _importProgress.value = FontImportProgress(
            isImporting = true,
            currentFile = "Preparing...",
            processed = 0,
            total = uris.size
        )

        val results = mutableListOf<FontImportItemResult>()
        val existingHashes = _fonts.value.map { it.sha256Hash }.toMutableSet()
        var lastEmitMs = 0L

        uris.forEachIndexed { idx, uri ->
            val name = queryDisplayName(uri) ?: "font_${idx + 1}.ttf"
            val now = System.currentTimeMillis()
            if (idx == 0 || idx == uris.lastIndex || now - lastEmitMs >= 100L) {
                lastEmitMs = now
                _importProgress.value = _importProgress.value.copy(
                    currentFile = name,
                    processed = idx
                )
            }
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()

            if (bytes == null) {
                results.add(FontImportItemResult(name, FontImportStatus.INVALID, "Could not read selected file."))
            } else {
                val res = validateAndStoreFont(bytes, name, existingHashes)
                if (res.fontMetadata != null) existingHashes.add(res.fontMetadata.sha256Hash)
                results.add(res)
            }
        }

        finalizeImportBatch("Direct File Picker (${uris.size} selected)", results)
    }

    suspend fun importArchiveUri(uri: Uri) = withContext(Dispatchers.IO) {
        val archiveName = queryDisplayName(uri) ?: "fonts_archive.zip"
        _importProgress.value = FontImportProgress(
            isImporting = true,
            currentFile = "Inspecting $archiveName...",
            processed = 0,
            total = 1
        )

        val tempArchive = File(context.cacheDir, "import_src_${UUID.randomUUID()}_$archiveName")
        val results = mutableListOf<FontImportItemResult>()
        val existingHashes = _fonts.value.map { it.sha256Hash }.toMutableSet()

        try {
            context.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(tempArchive).use { out ->
                    inp.copyTo(out, 64 * 1024)
                }
            } ?: run {
                _importProgress.value = FontImportProgress(
                    isImporting = false,
                    summaryMessage = "Could not open archive $archiveName."
                )
                return@withContext
            }

            archiveExtractor.extractAndProcess(tempArchive, archiveName) { outcome ->
                if (outcome.errorMessage != null && outcome.candidates.isEmpty()) {
                    results.add(
                        FontImportItemResult(
                            archiveName,
                            FontImportStatus.INVALID,
                            outcome.errorMessage
                        )
                    )
                } else {
                    val total = outcome.candidates.size
                    var lastEmitMs = 0L
                    outcome.candidates.forEachIndexed { idx, candidate ->
                        val now = System.currentTimeMillis()
                        if (idx == 0 || idx == total - 1 || now - lastEmitMs >= 100L) {
                            lastEmitMs = now
                            _importProgress.value = _importProgress.value.copy(
                                currentFile = candidate.relativePath,
                                processed = idx,
                                total = total.coerceAtLeast(1)
                            )
                        }
                        val bytes = runCatching { candidate.file.readBytes() }.getOrNull()
                        if (bytes == null) {
                            results.add(
                                FontImportItemResult(
                                    candidate.relativePath,
                                    FontImportStatus.INVALID,
                                    "Unreadable extracted file."
                                )
                            )
                        } else {
                            val res = validateAndStoreFont(bytes, candidate.file.name, existingHashes)
                            if (res.fontMetadata != null) existingHashes.add(res.fontMetadata.sha256Hash)
                            results.add(res)
                        }
                    }
                    if (outcome.skippedNonFonts > 0) {
                        results.add(
                            FontImportItemResult(
                                "${outcome.skippedNonFonts} unrelated file(s)",
                                FontImportStatus.UNSUPPORTED,
                                "Ignored non-font files inside archive."
                            )
                        )
                    }
                }
            }
        } finally {
            runCatching { tempArchive.delete() }
        }

        finalizeImportBatch("Archive: $archiveName", results)
    }

    suspend fun importAnyFontOrArchiveUris(uris: List<Uri>) = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext
        _importProgress.value = FontImportProgress(
            isImporting = true,
            currentFile = "Inspecting ${uris.size} selected item(s)...",
            processed = 0,
            total = uris.size
        )

        val results = mutableListOf<FontImportItemResult>()
        val existingHashes = _fonts.value.map { it.sha256Hash }.toMutableSet()

        uris.forEachIndexed { idx, uri ->
            val rawName = queryDisplayName(uri) ?: "font_${idx + 1}"
            _importProgress.value = _importProgress.value.copy(
                currentFile = rawName,
                processed = idx,
                total = uris.size.coerceAtLeast(1)
            )

            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()

            if (bytes == null || bytes.isEmpty()) {
                results.add(FontImportItemResult(rawName, FontImportStatus.INVALID, "Could not read selected file."))
                return@forEachIndexed
            }

            val detectedArchiveExt = detectArchiveExtension(rawName, bytes)
            if (detectedArchiveExt != null) {
                val effectiveArchiveName = if (rawName.lowercase().endsWith(detectedArchiveExt)) {
                    rawName
                } else {
                    "$rawName$detectedArchiveExt"
                }
                val tempArchive = File(context.cacheDir, "import_any_${UUID.randomUUID()}_$effectiveArchiveName")
                try {
                    tempArchive.writeBytes(bytes)
                    archiveExtractor.extractAndProcess(tempArchive, effectiveArchiveName) { outcome ->
                        if (outcome.errorMessage != null && outcome.candidates.isEmpty()) {
                            results.add(
                                FontImportItemResult(
                                    rawName,
                                    FontImportStatus.INVALID,
                                    outcome.errorMessage
                                )
                            )
                        } else {
                            outcome.candidates.forEach { candidate ->
                                val fontBytes = runCatching { candidate.file.readBytes() }.getOrNull()
                                if (fontBytes == null) {
                                    results.add(
                                        FontImportItemResult(
                                            candidate.relativePath,
                                            FontImportStatus.INVALID,
                                            "Unreadable extracted file."
                                        )
                                    )
                                } else {
                                    val res = validateAndStoreFont(fontBytes, candidate.file.name, existingHashes)
                                    if (res.fontMetadata != null) existingHashes.add(res.fontMetadata.sha256Hash)
                                    results.add(res)
                                }
                            }
                            if (outcome.skippedNonFonts > 0) {
                                results.add(
                                    FontImportItemResult(
                                        "${outcome.skippedNonFonts} unrelated file(s)",
                                        FontImportStatus.UNSUPPORTED,
                                        "Ignored non-font files inside archive."
                                    )
                                )
                            }
                        }
                    }
                } finally {
                    runCatching { tempArchive.delete() }
                }
            } else {
                val res = validateAndStoreFont(bytes, rawName, existingHashes)
                if (res.fontMetadata != null) existingHashes.add(res.fontMetadata.sha256Hash)
                results.add(res)
            }
        }

        finalizeImportBatch("Unified Import (${uris.size} selected)", results)
    }

    private fun detectArchiveExtension(fileName: String, bytes: ByteArray): String? {
        val lower = fileName.lowercase()
        val knownArchiveExts = listOf(
            ".tar.gz", ".tgz", ".tar.bz2", ".tbz2", ".tar.xz", ".txz",
            ".zip", ".rar", ".7z", ".tar", ".gz", ".gzip", ".bz2", ".bzip2", ".xz"
        )
        knownArchiveExts.firstOrNull { lower.endsWith(it) }?.let { return it }

        if (bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            ((bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()) ||
                (bytes[2] == 0x05.toByte() && bytes[3] == 0x06.toByte()))
        ) {
            return ".zip"
        }
        if (bytes.size >= 4 &&
            bytes[0] == 0x52.toByte() && bytes[1] == 0x61.toByte() &&
            bytes[2] == 0x72.toByte() && bytes[3] == 0x21.toByte()
        ) {
            return ".rar"
        }
        if (bytes.size >= 6 &&
            bytes[0] == 0x37.toByte() && bytes[1] == 0x7A.toByte() &&
            bytes[2] == 0xBC.toByte() && bytes[3] == 0xAF.toByte() &&
            bytes[4] == 0x27.toByte() && bytes[5] == 0x1C.toByte()
        ) {
            return ".7z"
        }
        if (bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()) {
            return ".gz"
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0x42.toByte() && bytes[1] == 0x5A.toByte() && bytes[2] == 0x68.toByte()
        ) {
            return ".bz2"
        }
        if (bytes.size >= 6 &&
            bytes[0] == 0xFD.toByte() && bytes[1] == 0x37.toByte() &&
            bytes[2] == 0x7A.toByte() && bytes[3] == 0x58.toByte() &&
            bytes[4] == 0x5A.toByte() && bytes[5] == 0x00.toByte()
        ) {
            return ".xz"
        }
        if (bytes.size >= 262 &&
            bytes[257] == 'u'.code.toByte() && bytes[258] == 's'.code.toByte() &&
            bytes[259] == 't'.code.toByte() && bytes[260] == 'a'.code.toByte() &&
            bytes[261] == 'r'.code.toByte()
        ) {
            return ".tar"
        }
        return null
    }

    private fun validateAndStoreFont(
        bytes: ByteArray,
        originalName: String,
        existingHashes: Set<String>
    ): FontImportItemResult {
        val inspection = TrueTypeTableParser.inspectBytes(bytes, originalName)
        if (!inspection.isValid) {
            return FontImportItemResult(
                fileName = originalName,
                status = if (inspection.format == FontFormat.WOFF2) FontImportStatus.UNSUPPORTED else FontImportStatus.INVALID,
                message = inspection.errorReason ?: "Invalid or unsupported font."
            )
        }
        if (inspection.sha256 in existingHashes) {
            return FontImportItemResult(
                fileName = originalName,
                status = FontImportStatus.DUPLICATE,
                message = "Already in Font Library (${inspection.displayName})."
            )
        }

        val id = "imported:${inspection.sha256.take(12)}_${UUID.randomUUID().toString().take(6)}"
        val safeName = originalName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val storedFile = File(importedDir, "${inspection.sha256.take(12)}_$safeName")
        storedFile.writeBytes(bytes)

        // If WOFF1 was unwrapped into SFNT bytes, store clean unwrapped SFNT for Android native Typeface rendering
        var renderablePath: String? = storedFile.absolutePath
        if (inspection.unwrappedSfntBytes != null) {
            val unwrappedFile = File(unwrappedDir, "${inspection.sha256.take(12)}.ttf")
            unwrappedFile.writeBytes(inspection.unwrappedSfntBytes)
            renderablePath = unwrappedFile.absolutePath
        }

        val summary = buildString {
            append("${inspection.classification.badgeName} • ${inspection.format.label} • ${inspection.glyphCount} glyphs")
            if (inspection.bitmapStrikePpem.isNotEmpty()) {
                append(" • ${inspection.bitmapStrikePpem.max()}px strike")
            }
        }

        val meta = FontMetadata(
            id = id,
            displayName = inspection.displayName,
            fileName = originalName,
            source = FontSource.IMPORTED,
            format = inspection.format,
            classification = inspection.classification,
            colorTableType = inspection.colorTableType,
            tableTags = inspection.tableTags,
            glyphCount = inspection.glyphCount,
            unicodeCoverageCount = inspection.unicodeCoverageCount,
            hasEmojiCoverage = inspection.hasEmojiCoverage,
            bitmapStrikePpem = inspection.bitmapStrikePpem,
            sha256Hash = inspection.sha256,
            fileSizeBytes = bytes.size.toLong(),
            storagePath = storedFile.absolutePath,
            renderablePath = renderablePath,
            isDefaultMandatory = false,
            compatibilityWarnings = inspection.warnings,
            isValid = true,
            statusSummary = summary
        )
        return FontImportItemResult(
            fileName = originalName,
            status = FontImportStatus.IMPORTED,
            message = "Imported ${meta.displayName} (${meta.classification.badgeName})",
            fontMetadata = meta
        )
    }

    private fun finalizeImportBatch(sourceLabel: String, results: List<FontImportItemResult>) {
        val newlyImported = results.mapNotNull { it.fontMetadata }
        if (newlyImported.isNotEmpty()) {
            val current = _fonts.value.toMutableList()
            current.addAll(newlyImported)
            renderEngine.registerFonts(newlyImported)
            _fonts.value = current
            saveImportedRegistry(current.filter { it.source == FontSource.IMPORTED })
            _selectedFontId.value = newlyImported.first().id
        }

        val importedCount = newlyImported.size
        val dupCount = results.count { it.status == FontImportStatus.DUPLICATE }
        val failCount = results.count { it.status == FontImportStatus.INVALID || it.status == FontImportStatus.UNSUPPORTED }

        val entry = ImportHistoryEntry(
            id = UUID.randomUUID().toString(),
            sourceLabel = sourceLabel,
            timestampMillis = System.currentTimeMillis(),
            importedCount = importedCount,
            duplicateCount = dupCount,
            failedCount = failCount,
            details = results.take(12).map { "${it.fileName}: ${it.message}" }
        )
        val updatedHistory = (listOf(entry) + _importHistory.value).take(25)
        _importHistory.value = updatedHistory
        saveHistory(updatedHistory)

        val summary = "Imported: $importedCount • Duplicates skipped: $dupCount • Failed/Ignored: $failCount"
        _importProgress.value = FontImportProgress(
            isImporting = false,
            processed = results.size,
            total = results.size,
            results = results,
            summaryMessage = summary
        )
    }

    fun clearImportProgressMessage() {
        _importProgress.value = FontImportProgress()
    }

    suspend fun deleteImportedFont(fontId: String): Boolean = withContext(Dispatchers.IO) {
        val target = _fonts.value.firstOrNull { it.id == fontId } ?: return@withContext false
        if (target.isDefaultMandatory || target.source == FontSource.BUNDLED) return@withContext false

        runCatching { File(target.storagePath).delete() }
        target.renderablePath?.let { path ->
            if (path != target.storagePath) runCatching { File(path).delete() }
        }
        renderEngine.evictFont(fontId)

        val remaining = _fonts.value.filterNot { it.id == fontId }
        _fonts.value = remaining
        saveImportedRegistry(remaining.filter { it.source == FontSource.IMPORTED })
        if (_selectedFontId.value == fontId) {
            _selectedFontId.value = remaining.firstOrNull { it.isDefaultMandatory }?.id
                ?: remaining.firstOrNull()?.id
                ?: "bundled:Roboto.ttf"
        }
        true
    }

    private fun loadImportedRegistry(): List<FontMetadata> {
        if (!registryFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<FontMetadata>>(registryFile.readText())
        }.getOrElse { emptyList() }
    }

    private fun saveImportedRegistry(imported: List<FontMetadata>) {
        runCatching {
            registryFile.writeText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(FontMetadata.serializer()), imported))
        }
    }

    private fun loadBundledRegistryCache(): List<FontMetadata> {
        if (!bundledRegistryFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<FontMetadata>>(bundledRegistryFile.readText())
        }.getOrElse { emptyList() }
    }

    private fun saveBundledRegistryCache(bundled: List<FontMetadata>) {
        runCatching {
            bundledRegistryFile.writeText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(FontMetadata.serializer()), bundled))
        }
    }

    private fun loadHistory(): List<ImportHistoryEntry> {
        if (!historyFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<ImportHistoryEntry>>(historyFile.readText())
        }.getOrElse { emptyList() }
    }

    private fun saveHistory(entries: List<ImportHistoryEntry>) {
        runCatching {
            historyFile.writeText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(ImportHistoryEntry.serializer()), entries))
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                }
        }.getOrNull()?.takeIf { it.isNotBlank() }
        return queried ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }
}
