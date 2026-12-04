package com.example.websearch

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

interface WebImageSearchClient {
    suspend fun searchImages(
        query: String,
        engine: WebSearchEngine,
        format: WebImageFormat,
        page: Int
    ): Result<WebSearchPageResult>

    suspend fun downloadAndValidateImage(
        item: WebImageResult,
        requestedFormat: WebImageFormat
    ): Result<ValidatedDownloadedImage>
}

class WebImageSearchRepository(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val googleApiKeyProvider: () -> String = { BuildConfig.GOOGLE_CSE_API_KEY },
    private val googleCxProvider: () -> String = { BuildConfig.GOOGLE_CSE_CX },
    private val bingApiKeyProvider: () -> String = { BuildConfig.BING_SEARCH_API_KEY }
) : WebImageSearchClient {

    override suspend fun searchImages(
        query: String,
        engine: WebSearchEngine,
        format: WebImageFormat,
        page: Int
    ): Result<WebSearchPageResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Enter search keywords first."))
        }
        val safePage = page.coerceAtLeast(1)

        when (engine) {
            WebSearchEngine.GOOGLE -> {
                val apiKey = googleApiKeyProvider().trim()
                val cx = googleCxProvider().trim()
                if (isConfiguredSecret(apiKey) && isConfiguredSecret(cx)) {
                    val googleRes = searchGoogleCustomSearch(trimmed, format, safePage, apiKey, cx)
                    if (googleRes.isSuccess) return@withContext googleRes
                    val err = googleRes.exceptionOrNull()?.message.orEmpty()
                    // Fall back gracefully only if API key lacks permission/quota, surfacing notice
                    val fallback = searchCompliantOpenCatalogs(trimmed, format, safePage, engine)
                    return@withContext fallback.map {
                        it.copy(
                            providerNotice = "Google CSE unavailable ($err); showing Wikimedia & Openverse catalog results."
                        )
                    }
                }
                searchCompliantOpenCatalogs(trimmed, format, safePage, engine).map {
                    it.copy(
                        providerNotice = "Google Images catalog mode (add GOOGLE_CSE_API_KEY & GOOGLE_CSE_CX in Secrets for Google CSE)."
                    )
                }
            }

            WebSearchEngine.BING -> {
                val bingKey = bingApiKeyProvider().trim()
                if (isConfiguredSecret(bingKey)) {
                    val bingRes = searchBingImages(trimmed, format, safePage, bingKey)
                    if (bingRes.isSuccess) return@withContext bingRes
                    val err = bingRes.exceptionOrNull()?.message.orEmpty()
                    val fallback = searchCompliantOpenCatalogs(trimmed, format, safePage, engine)
                    return@withContext fallback.map {
                        it.copy(
                            providerNotice = "Bing API unavailable ($err); showing Wikimedia & Openverse catalog results."
                        )
                    }
                }
                searchCompliantOpenCatalogs(trimmed, format, safePage, engine).map {
                    it.copy(
                        providerNotice = "Bing Images catalog mode (add BING_SEARCH_API_KEY in Secrets for Bing Image Search API)."
                    )
                }
            }

            WebSearchEngine.YAHOO -> {
                searchCompliantOpenCatalogs(trimmed, format, safePage, engine).map {
                    it.copy(
                        providerNotice = "Yahoo Images mode (compliant Wikimedia Commons & Openverse catalog)."
                    )
                }
            }
        }
    }

    override suspend fun downloadAndValidateImage(
        item: WebImageResult,
        requestedFormat: WebImageFormat
    ): Result<ValidatedDownloadedImage> = withContext(Dispatchers.IO) {
        val httpsUrl = normalizeHttpsUrl(item.imageUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Only secure HTTPS image URLs are supported."))

        val req = Request.Builder()
            .url(httpsUrl)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "image/png,image/jpeg,image/webp,image/*;q=0.8")
            .build()

        try {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException("Download failed (HTTP ${resp.code})."))
                }
                val body = resp.body ?: return@withContext Result.failure(IOException("Empty response body."))
                val bytes = body.bytes()
                if (bytes.size > MAX_IMAGE_DOWNLOAD_BYTES) {
                    return@withContext Result.failure(IllegalArgumentException("Image exceeds 40 MB safety limit."))
                }
                val contentType = resp.header("Content-Type")
                ImageFormatValidator.validateImageBytes(
                    bytes = bytes,
                    headerMime = contentType,
                    requestedFormat = requestedFormat
                )
            }
        } catch (e: Exception) {
            Result.failure(IOException(e.message ?: "Unable to download image."))
        }
    }

    private fun searchGoogleCustomSearch(
        query: String,
        format: WebImageFormat,
        page: Int,
        apiKey: String,
        cx: String
    ): Result<WebSearchPageResult> {
        val startIdx = ((page - 1) * 10 + 1).coerceIn(1, 91)
        val urlBuilder = "https://www.googleapis.com/customsearch/v1".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("key", apiKey)
            .addQueryParameter("cx", cx)
            .addQueryParameter("q", query)
            .addQueryParameter("searchType", "image")
            .addQueryParameter("safe", "active")
            .addQueryParameter("num", "10")
            .addQueryParameter("start", startIdx.toString())

        when (format) {
            WebImageFormat.PNG -> urlBuilder.addQueryParameter("fileType", "png")
            WebImageFormat.JPEG -> urlBuilder.addQueryParameter("fileType", "jpg")
            WebImageFormat.WEBP -> urlBuilder.addQueryParameter("fileType", "webp")
            WebImageFormat.ALL -> Unit
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", USER_AGENT)
            .build()

        return executeJsonRequest(request) { jsonStr ->
            parseGoogleCustomSearchJson(jsonStr, format, page)
        }
    }

    private fun searchBingImages(
        query: String,
        format: WebImageFormat,
        page: Int,
        apiKey: String
    ): Result<WebSearchPageResult> {
        val count = 20
        val offset = (page - 1) * count
        val effectiveQuery = when (format) {
            WebImageFormat.PNG -> "$query ext:png"
            WebImageFormat.JPEG -> "$query ext:jpg"
            WebImageFormat.WEBP -> "$query ext:webp"
            WebImageFormat.ALL -> query
        }
        val url = "https://api.bing.microsoft.com/v7.0/images/search".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("q", effectiveQuery)
            .addQueryParameter("count", count.toString())
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("safeSearch", "Moderate")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("Ocp-Apim-Subscription-Key", apiKey)
            .header("User-Agent", USER_AGENT)
            .build()

        return executeJsonRequest(request) { jsonStr ->
            parseBingSearchJson(jsonStr, format, page, count)
        }
    }

    private fun searchCompliantOpenCatalogs(
        query: String,
        format: WebImageFormat,
        page: Int,
        engine: WebSearchEngine
    ): Result<WebSearchPageResult> {
        val openverseResult = searchOpenverse(query, format, page)
        val wikimediaResult = searchWikimediaCommons(query, format, page)

        val ovItems = openverseResult.getOrNull()?.items.orEmpty()
        val wmItems = wikimediaResult.getOrNull()?.items.orEmpty()

        val combined = when (engine) {
            WebSearchEngine.GOOGLE -> interleaveLists(ovItems, wmItems)
            WebSearchEngine.BING -> interleaveLists(wmItems, ovItems)
            WebSearchEngine.YAHOO -> interleaveLists(ovItems.reversed(), wmItems)
        }.distinctBy { it.imageUrl }

        if (combined.isEmpty()) {
            val failure = openverseResult.exceptionOrNull() ?: wikimediaResult.exceptionOrNull()
            if (failure != null) {
                return Result.failure(failure)
            }
            return Result.success(WebSearchPageResult(items = emptyList(), nextPage = null))
        }

        val hasNext = openverseResult.getOrNull()?.nextPage != null || wikimediaResult.getOrNull()?.nextPage != null
        return Result.success(
            WebSearchPageResult(
                items = combined,
                nextPage = if (hasNext) page + 1 else null
            )
        )
    }

    private fun searchOpenverse(
        query: String,
        format: WebImageFormat,
        page: Int
    ): Result<WebSearchPageResult> {
        val urlBuilder = "https://api.openverse.org/v1/images/".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("page_size", "20")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("mature", "false")

        when (format) {
            WebImageFormat.PNG -> urlBuilder.addQueryParameter("extension", "png")
            WebImageFormat.JPEG -> urlBuilder.addQueryParameter("extension", "jpg,jpeg")
            WebImageFormat.WEBP -> urlBuilder.addQueryParameter("extension", "webp")
            WebImageFormat.ALL -> Unit
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        return executeJsonRequest(request) { jsonStr ->
            parseOpenverseJson(jsonStr, format, page)
        }
    }

    private fun searchWikimediaCommons(
        query: String,
        format: WebImageFormat,
        page: Int
    ): Result<WebSearchPageResult> {
        val limit = 20
        val offset = (page - 1) * limit
        val formatQuery = when (format) {
            WebImageFormat.PNG -> "$query filemime:image/png"
            WebImageFormat.JPEG -> "$query filemime:image/jpeg"
            WebImageFormat.WEBP -> "$query filemime:image/webp"
            WebImageFormat.ALL -> "$query filetype:bitmap"
        }

        val url = "https://commons.wikimedia.org/w/api.php".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("format", "json")
            .addQueryParameter("generator", "search")
            .addQueryParameter("gsrnamespace", "6")
            .addQueryParameter("gsrsearch", formatQuery)
            .addQueryParameter("gsrlimit", limit.toString())
            .addQueryParameter("gsroffset", offset.toString())
            .addQueryParameter("prop", "imageinfo")
            .addQueryParameter("iiprop", "url|size|mime|extmetadata")
            .addQueryParameter("iiurlwidth", "480")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()

        return executeJsonRequest(request) { jsonStr ->
            parseWikimediaJson(jsonStr, format, page)
        }
    }

    private inline fun executeJsonRequest(
        request: Request,
        parser: (String) -> WebSearchPageResult
    ): Result<WebSearchPageResult> {
        return try {
            httpClient.newCall(request).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = extractJsonErrorMessage(bodyStr) ?: "HTTP ${resp.code}"
                    return Result.failure(IOException(errMsg))
                }
                Result.success(parser(bodyStr))
            }
        } catch (e: Exception) {
            Result.failure(IOException(e.message ?: "Network error"))
        }
    }

    private fun extractJsonErrorMessage(body: String): String? {
        return runCatching {
            val root = JSONObject(body)
            root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: root.optString("detail").takeIf { it.isNotBlank() }
                ?: root.optString("message").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun interleaveLists(first: List<WebImageResult>, second: List<WebImageResult>): List<WebImageResult> {
        val out = ArrayList<WebImageResult>(first.size + second.size)
        val maxSize = maxOf(first.size, second.size)
        for (i in 0 until maxSize) {
            if (i < first.size) out.add(first[i])
            if (i < second.size) out.add(second[i])
        }
        return out
    }

    companion object {
        private const val USER_AGENT = "PixelForgeStudio/1.0 (Android; compliant image search)"
        private const val MAX_IMAGE_DOWNLOAD_BYTES = 40 * 1024 * 1024

        internal fun isConfiguredSecret(value: String): Boolean {
            val v = value.trim()
            return v.isNotEmpty() &&
                !v.startsWith("YOUR_", ignoreCase = true) &&
                !v.endsWith("_DEFAULT_VALUE", ignoreCase = true)
        }

        internal fun normalizeHttpsUrl(rawUrl: String?): String? {
            val trimmed = rawUrl?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val upgraded = when {
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
                trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
                trimmed.startsWith("//") -> "https:$trimmed"
                else -> return null
            }
            return upgraded.takeIf { it.toHttpUrlOrNull() != null }
        }

        private fun extractDomain(url: String): String {
            return runCatching { URI(url).host?.removePrefix("www.").orEmpty() }.getOrDefault("")
        }

        private fun inferFormatLabel(mimeType: String?, url: String): String {
            val m = mimeType?.lowercase().orEmpty()
            return when {
                "png" in m -> "PNG"
                "webp" in m -> "WEBP"
                "jpeg" in m || "jpg" in m -> "JPG"
                else -> {
                    val ext = url.substringBefore('?').substringAfterLast('.', "").lowercase()
                    when (ext) {
                        "png" -> "PNG"
                        "webp" -> "WEBP"
                        "jpg", "jpeg" -> "JPG"
                        else -> "IMG"
                    }
                }
            }
        }

        internal fun parseGoogleCustomSearchJson(
            jsonStr: String,
            format: WebImageFormat,
            currentPage: Int
        ): WebSearchPageResult {
            val root = JSONObject(jsonStr)
            val itemsArr = root.optJSONArray("items") ?: JSONArray()
            val results = mutableListOf<WebImageResult>()
            for (i in 0 until itemsArr.length()) {
                val obj = itemsArr.optJSONObject(i) ?: continue
                val fullUrl = normalizeHttpsUrl(obj.optString("link")) ?: continue
                val imageObj = obj.optJSONObject("image")
                val thumbUrl = normalizeHttpsUrl(imageObj?.optString("thumbnailLink")) ?: fullUrl
                val mime = obj.optString("mime").trim()
                if (!format.matchesMimeOrUrl(mime, fullUrl)) continue
                val w = imageObj?.optInt("width", 0) ?: 0
                val h = imageObj?.optInt("height", 0) ?: 0
                val domain = obj.optString("displayLink").ifBlank { extractDomain(fullUrl) }
                results.add(
                    WebImageResult(
                        id = "gcse_${fullUrl.hashCode()}_$i",
                        title = obj.optString("title").ifBlank { "Image" },
                        thumbnailUrl = thumbUrl,
                        imageUrl = fullUrl,
                        sourceDomain = domain,
                        attribution = domain,
                        width = w,
                        height = h,
                        mimeType = mime,
                        formatLabel = inferFormatLabel(mime, fullUrl),
                        providerLabel = "Google Images"
                    )
                )
            }
            val nextStart = root.optJSONObject("queries")?.optJSONArray("nextPage")?.optJSONObject(0)
            val hasNext = nextStart != null && currentPage < 10
            return WebSearchPageResult(
                items = results,
                nextPage = if (hasNext) currentPage + 1 else null
            )
        }

        internal fun parseBingSearchJson(
            jsonStr: String,
            format: WebImageFormat,
            currentPage: Int,
            pageSize: Int
        ): WebSearchPageResult {
            val root = JSONObject(jsonStr)
            val arr = root.optJSONArray("value") ?: JSONArray()
            val results = mutableListOf<WebImageResult>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val fullUrl = normalizeHttpsUrl(obj.optString("contentUrl")) ?: continue
                val thumbUrl = normalizeHttpsUrl(obj.optString("thumbnailUrl")) ?: fullUrl
                val encoding = obj.optString("encodingFormat").trim().lowercase()
                val mime = when (encoding) {
                    "png" -> "image/png"
                    "jpeg", "jpg" -> "image/jpeg"
                    "webp" -> "image/webp"
                    else -> ""
                }
                if (!format.matchesMimeOrUrl(mime, fullUrl)) continue
                val hostUrl = obj.optString("hostPageDisplayUrl").ifBlank { fullUrl }
                val domain = extractDomain(normalizeHttpsUrl(hostUrl) ?: fullUrl)
                results.add(
                    WebImageResult(
                        id = "bing_${fullUrl.hashCode()}_$i",
                        title = obj.optString("name").ifBlank { "Image" },
                        thumbnailUrl = thumbUrl,
                        imageUrl = fullUrl,
                        sourceDomain = domain,
                        attribution = domain,
                        width = obj.optInt("width", 0),
                        height = obj.optInt("height", 0),
                        mimeType = mime,
                        formatLabel = inferFormatLabel(mime, fullUrl),
                        providerLabel = "Bing Images"
                    )
                )
            }
            val totalMatches = root.optInt("totalEstimatedMatches", 0)
            val hasNext = arr.length() >= pageSize && (currentPage * pageSize) < totalMatches
            return WebSearchPageResult(
                items = results,
                nextPage = if (hasNext) currentPage + 1 else null
            )
        }

        internal fun parseOpenverseJson(
            jsonStr: String,
            format: WebImageFormat,
            currentPage: Int
        ): WebSearchPageResult {
            val root = JSONObject(jsonStr)
            val arr = root.optJSONArray("results") ?: JSONArray()
            val results = mutableListOf<WebImageResult>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val fullUrl = normalizeHttpsUrl(obj.optString("url")) ?: continue
                val thumbUrl = normalizeHttpsUrl(obj.optString("thumbnail")) ?: fullUrl
                val filetype = obj.optString("filetype").trim().lowercase()
                val mime = when (filetype) {
                    "png" -> "image/png"
                    "jpg", "jpeg" -> "image/jpeg"
                    "webp" -> "image/webp"
                    else -> ""
                }
                if (!format.matchesMimeOrUrl(mime, fullUrl)) continue
                val domain = extractDomain(fullUrl).ifBlank { obj.optString("source", "openverse") }
                val creator = obj.optString("creator").trim()
                val license = obj.optString("license").uppercase().trim()
                results.add(
                    WebImageResult(
                        id = "ov_${obj.optString("id").ifBlank { fullUrl.hashCode().toString() }}",
                        title = obj.optString("title").ifBlank { "Open Image" },
                        thumbnailUrl = thumbUrl,
                        imageUrl = fullUrl,
                        sourceDomain = domain,
                        attribution = if (creator.isNotEmpty()) "$creator ($domain)" else domain,
                        licenseName = license,
                        width = obj.optInt("width", 0),
                        height = obj.optInt("height", 0),
                        mimeType = mime,
                        formatLabel = inferFormatLabel(mime, fullUrl),
                        providerLabel = "Openverse"
                    )
                )
            }
            val pageCount = root.optInt("page_count", currentPage)
            val hasNext = currentPage < pageCount && arr.length() > 0
            return WebSearchPageResult(
                items = results,
                nextPage = if (hasNext) currentPage + 1 else null
            )
        }

        internal fun parseWikimediaJson(
            jsonStr: String,
            format: WebImageFormat,
            currentPage: Int
        ): WebSearchPageResult {
            val root = JSONObject(jsonStr)
            val pagesObj = root.optJSONObject("query")?.optJSONObject("pages") ?: return WebSearchPageResult(emptyList(), null)
            val results = mutableListOf<WebImageResult>()
            val keys = pagesObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val pageObj = pagesObj.optJSONObject(key) ?: continue
                val iiArr = pageObj.optJSONArray("imageinfo") ?: continue
                val info = iiArr.optJSONObject(0) ?: continue
                val fullUrl = normalizeHttpsUrl(info.optString("url")) ?: continue
                val thumbUrl = normalizeHttpsUrl(info.optString("thumburl")) ?: fullUrl
                val mime = info.optString("mime").trim().lowercase()
                if (mime !in setOf("image/png", "image/jpeg", "image/jpg", "image/webp")) continue
                if (!format.matchesMimeOrUrl(mime, fullUrl)) continue

                val meta = info.optJSONObject("extmetadata")
                val license = meta?.optJSONObject("LicenseShortName")?.optString("value").orEmpty()
                val rawArtist = meta?.optJSONObject("Artist")?.optString("value").orEmpty()
                    .replace(Regex("<[^>]*>"), "")
                    .trim()
                    .take(40)
                val title = pageObj.optString("title")
                    .removePrefix("File:")
                    .substringBeforeLast('.')
                    .ifBlank { "Wikimedia Image" }

                results.add(
                    WebImageResult(
                        id = "wm_${key}",
                        title = title,
                        thumbnailUrl = thumbUrl,
                        imageUrl = fullUrl,
                        sourceDomain = "commons.wikimedia.org",
                        attribution = if (rawArtist.isNotEmpty()) "$rawArtist (Wikimedia Commons)" else "Wikimedia Commons",
                        licenseName = license,
                        width = info.optInt("width", 0),
                        height = info.optInt("height", 0),
                        mimeType = mime,
                        formatLabel = inferFormatLabel(mime, fullUrl),
                        providerLabel = "Wikimedia Commons"
                    )
                )
            }
            val hasNext = root.optJSONObject("continue") != null && results.isNotEmpty()
            return WebSearchPageResult(
                items = results,
                nextPage = if (hasNext) currentPage + 1 else null
            )
        }
    }
}
