package com.example.websearch

import android.graphics.BitmapFactory
import java.util.UUID

enum class WebSearchEngine(
    val id: String,
    val displayName: String,
    val shortName: String
) {
    GOOGLE("GOOGLE", "Google Images", "Google"),
    BING("BING", "Microsoft Bing Images", "Bing"),
    YAHOO("YAHOO", "Yahoo Images", "Yahoo")
}

enum class WebImageFormat(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val acceptedMimes: Set<String>,
    val fileExtensions: Set<String>
) {
    PNG(
        id = "PNG",
        displayName = "PNG",
        shortLabel = "PNG",
        acceptedMimes = setOf("image/png"),
        fileExtensions = setOf("png")
    ),
    JPEG(
        id = "JPEG",
        displayName = "JPG / JPEG",
        shortLabel = "JPG",
        acceptedMimes = setOf("image/jpeg", "image/jpg"),
        fileExtensions = setOf("jpg", "jpeg")
    ),
    WEBP(
        id = "WEBP",
        displayName = "WEBP",
        shortLabel = "WEBP",
        acceptedMimes = setOf("image/webp"),
        fileExtensions = setOf("webp")
    ),
    ALL(
        id = "ALL",
        displayName = "All Supported Formats",
        shortLabel = "ALL",
        acceptedMimes = setOf("image/png", "image/jpeg", "image/jpg", "image/webp"),
        fileExtensions = setOf("png", "jpg", "jpeg", "webp")
    );

    fun matchesMimeOrUrl(mimeType: String?, url: String): Boolean {
        if (this == ALL) return true
        val normMime = mimeType?.lowercase()?.substringBefore(';')?.trim().orEmpty()
        if (normMime.isNotEmpty()) {
            return normMime in acceptedMimes
        }
        val cleanUrl = url.substringBefore('?').substringBefore('#').lowercase()
        val ext = cleanUrl.substringAfterLast('.', "")
        if (ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "svg")) {
            return ext in fileExtensions
        }
        return true
    }
}

data class WebImageResult(
    val id: String,
    val title: String,
    val thumbnailUrl: String,
    val imageUrl: String,
    val sourceDomain: String,
    val attribution: String = "",
    val licenseName: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val mimeType: String = "",
    val formatLabel: String = "",
    val providerLabel: String = ""
)

data class WebSearchPageResult(
    val items: List<WebImageResult>,
    val nextPage: Int?,
    val providerNotice: String? = null
)

data class WebSearchSession(
    val id: String = UUID.randomUUID().toString(),
    val indexNumber: Int = 1,
    val query: String = "",
    val engine: WebSearchEngine = WebSearchEngine.GOOGLE,
    val format: WebImageFormat = WebImageFormat.PNG,
    val results: List<WebImageResult> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val noticeMessage: String? = null,
    val nextPage: Int = 1,
    val hasMore: Boolean = false,
    val scrollIndex: Int = 0,
    val scrollOffset: Int = 0,
    val previewItem: WebImageResult? = null,
    val isDownloadingImport: Boolean = false,
    val importError: String? = null
) {
    fun displayTabTitle(): String {
        val q = query.trim()
        return if (q.isEmpty()) "Search $indexNumber" else "Search $indexNumber: ${q.take(14)}"
    }
}

data class ValidatedDownloadedImage(
    val bytes: ByteArray,
    val detectedMime: String,
    val fileExtension: String,
    val width: Int,
    val height: Int
)

object ImageFormatValidator {

    fun detectMimeFromMagicBytes(bytes: ByteArray): String? {
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()
        ) {
            return "image/png"
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        ) {
            return "image/jpeg"
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return "image/webp"
        }
        return null
    }

    fun extensionForMime(mime: String): String = when (mime.lowercase()) {
        "image/png" -> "png"
        "image/jpeg", "image/jpg" -> "jpg"
        "image/webp" -> "webp"
        else -> "png"
    }

    fun validateImageBytes(
        bytes: ByteArray,
        headerMime: String?,
        requestedFormat: WebImageFormat
    ): Result<ValidatedDownloadedImage> {
        if (bytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Downloaded image is empty."))
        }
        val magicMime = detectMimeFromMagicBytes(bytes)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return Result.failure(IllegalArgumentException("The selected file is not a valid image."))
        }
        val detectedMime = (magicMime
            ?: bounds.outMimeType
            ?: headerMime?.substringBefore(';')?.trim())
            ?.lowercase()
            .orEmpty()

        val supportedMimes = setOf("image/png", "image/jpeg", "image/jpg", "image/webp")
        if (detectedMime !in supportedMimes) {
            return Result.failure(
                IllegalArgumentException("Unsupported image format (${detectedMime.ifBlank { "unknown" }}). Please pick a PNG, JPG, or WEBP image.")
            )
        }

        if (requestedFormat != WebImageFormat.ALL && detectedMime !in requestedFormat.acceptedMimes) {
            val actualLabel = extensionForMime(detectedMime).uppercase()
            return Result.failure(
                IllegalArgumentException(
                    "Image is $actualLabel, which does not match ${requestedFormat.displayName}. Switch format to $actualLabel or All Formats."
                )
            )
        }

        return Result.success(
            ValidatedDownloadedImage(
                bytes = bytes,
                detectedMime = detectedMime,
                fileExtension = extensionForMime(detectedMime),
                width = bounds.outWidth,
                height = bounds.outHeight
            )
        )
    }
}
