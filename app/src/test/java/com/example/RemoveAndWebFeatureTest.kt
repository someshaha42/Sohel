package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.bgremove.BackgroundRemover
import com.example.bgremove.BgRemovalModel
import com.example.bgremove.MatteCompositor
import com.example.bgremove.MattePrediction
import com.example.bgremove.SelectedRemoveMediaKind
import com.example.model.ImageLayer
import com.example.ui.StudioViewModel
import com.example.ui.ToolDrawerTab
import com.example.ui.screens.EditorScreen
import com.example.ui.theme.PixelForgeTheme
import com.example.websearch.ImageFormatValidator
import com.example.websearch.ValidatedDownloadedImage
import com.example.websearch.WebImageFormat
import com.example.websearch.WebImageResult
import com.example.websearch.WebImageSearchClient
import com.example.websearch.WebImageSearchRepository
import com.example.websearch.WebSearchEngine
import com.example.websearch.WebSearchPageResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RemoveAndWebFeatureTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun matteCompositorPreservesFullResolutionAndAppliesSoftAlphaEdges() {
        val origW = 400
        val origH = 300
        val source = Bitmap.createBitmap(origW, origH, Bitmap.Config.ARGB_8888)
        for (y in 0 until origH) {
            for (x in 0 until origW) {
                source.setPixel(x, y, Color.argb(255, 220, 90, 40))
            }
        }

        // Matte at 40x30: left half background (0.0), center feather (0.5), right half foreground (1.0)
        val mW = 40
        val mH = 30
        val alpha = FloatArray(mW * mH) { idx ->
            val mx = idx % mW
            when {
                mx < 10 -> 0f
                mx < 20 -> 0.5f
                else -> 1f
            }
        }
        val out = MatteCompositor.applySoftAlphaMaskToOriginal(
            original = source,
            matte = MattePrediction(alpha = alpha, width = mW, height = mH)
        )

        assertEquals(origW, out.width)
        assertEquals(origH, out.height)
        assertEquals(0, Color.alpha(out.getPixel(10, 150)))
        val featherAlpha = Color.alpha(out.getPixel(150, 150))
        assertTrue("Expected semi-transparent soft edge alpha (~128), got $featherAlpha", featherAlpha in 110..145)
        assertEquals(255, Color.alpha(out.getPixel(350, 150)))
        assertEquals(220, Color.red(out.getPixel(350, 150)))

        source.recycle()
        out.recycle()
    }

    @Test
    fun u2NetAndModNetPreprocessorsProduceExpectedShapesAndAlignedDimensions() {
        val bmp = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(128, 255, 0))
        }
        val (u2Buf, u2Dims) = MatteCompositor.preprocessU2NetP(bmp)
        assertEquals(1, u2Dims[0])
        assertEquals(3, u2Dims[1])
        assertEquals(320, u2Dims[2])
        assertEquals(320, u2Dims[3])
        assertEquals(3 * 320 * 320, u2Buf.limit())

        val (modBuf, modW, modH) = MatteCompositor.preprocessModNet(bmp)
        assertEquals(512, modW)
        assertEquals(0, modH % 32)
        assertTrue(modH in 256..320)
        assertEquals(3 * modW * modH, modBuf.limit())
        bmp.recycle()
    }

    @Test
    fun bundledOnnxModelsExistInAssetsWithExpectedMinimumSizes() {
        val assetList = context.assets.list("models")?.toSet().orEmpty()
        assertTrue("u2netp.onnx must exist in assets/models", "u2netp.onnx" in assetList)
        assertTrue(
            "modnet_photographic_portrait_matting.onnx must exist in assets/models",
            "modnet_photographic_portrait_matting.onnx" in assetList
        )
        val u2Size = context.assets.open("models/u2netp.onnx").use { it.readBytes().size }
        val modSize = context.assets.open("models/modnet_photographic_portrait_matting.onnx").use { it.readBytes().size }
        assertTrue("u2netp.onnx expected ~4.57 MB, got $u2Size", u2Size > 4_000_000)
        assertTrue("modnet expected ~25 MB, got $modSize", modSize > 20_000_000)
    }

    @Test
    fun webSearchParsersAndFormatValidatorEnforceFormatAndHttps() {
        val googleJson = """
            {
              "items": [
                {
                  "title": "Mountain Peak",
                  "link": "http://example.com/peak.png",
                  "mime": "image/png",
                  "displayLink": "example.com",
                  "image": { "thumbnailLink": "https://example.com/thumb.png", "width": 1200, "height": 800 }
                },
                {
                  "title": "Wrong Format Jpg",
                  "link": "https://example.com/wrong.jpg",
                  "mime": "image/jpeg",
                  "displayLink": "example.com",
                  "image": { "thumbnailLink": "https://example.com/wrong_thumb.jpg", "width": 800, "height": 600 }
                }
              ],
              "queries": { "nextPage": [{ "startIndex": 11 }] }
            }
        """.trimIndent()
        val parsed = WebImageSearchRepository.parseGoogleCustomSearchJson(
            jsonStr = googleJson,
            format = WebImageFormat.PNG,
            currentPage = 1
        )
        assertEquals(1, parsed.items.size)
        assertEquals("https://example.com/peak.png", parsed.items.first().imageUrl)
        assertEquals(2, parsed.nextPage)

        // Binary PNG validation vs JPEG mismatch check
        val bmp = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
        val pngBytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bmp.recycle()

        val okPng = ImageFormatValidator.validateImageBytes(pngBytes, "image/png", WebImageFormat.PNG)
        assertTrue(okPng.isSuccess)
        assertEquals(32, okPng.getOrNull()?.width)
        assertEquals(24, okPng.getOrNull()?.height)

        val mismatchJpg = ImageFormatValidator.validateImageBytes(pngBytes, "image/png", WebImageFormat.JPEG)
        assertTrue(mismatchJpg.isFailure)

        val invalidHtml = ImageFormatValidator.validateImageBytes("<html>404</html>".toByteArray(), "text/html", WebImageFormat.ALL)
        assertTrue(invalidHtml.isFailure)
    }

    @Test
    fun removeTabShowsPickersHandlesVideoSafelySwitchesModelsAndAddsFullResCutoutLayer() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()

        var capturedModelUsed: BgRemovalModel? = null
        vm.backgroundRemover = object : BackgroundRemover {
            override suspend fun predictForegroundMatte(sourceBitmap: Bitmap, model: BgRemovalModel): MattePrediction {
                capturedModelUsed = model
                return MattePrediction(alpha = FloatArray(16) { 0.8f }, width = 4, height = 4)
            }
        }

        // Create local sample PNG and MP4 files for picking tests
        val tmpDir = File(context.cacheDir, "remove_test_media").apply { mkdirs() }
        val photoFile = File(tmpDir, "portrait_test.png")
        val srcBmp = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(30, 140, 240))
        }
        FileOutputStream(photoFile).use { srcBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        srcBmp.recycle()

        val videoFile = File(tmpDir, "clip_sample.mp4").apply {
            writeBytes(byteArrayOf(0, 0, 0, 24, 0x66, 0x74, 0x79, 0x70))
        }

        var pickAllCalled = 0
        var pickPhotoCalled = 0
        var pickVideoCalled = 0
        var importFileCalled = 0

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {},
                    onPickRemoveAllMedia = { pickAllCalled++ },
                    onPickRemovePhoto = { pickPhotoCalled++ },
                    onPickRemoveVideo = { pickVideoCalled++ },
                    onImportRemoveFromFile = { importFileCalled++ }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("top_tool_remove").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("remove_tool_panel").assertIsDisplayed()

        // Verify ALL, PHOTO, VIDEO, and Import From File triggers
        composeRule.onNodeWithTag("remove_pick_all_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("remove_pick_photo_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("remove_pick_video_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("remove_import_file_button").assertIsDisplayed().performClick()
        assertEquals(1, pickAllCalled)
        assertEquals(1, pickPhotoCalled)
        assertEquals(1, pickVideoCalled)
        assertEquals(1, importFileCalled)

        // Selecting a VIDEO displays clear unsupported message while keeping VIDEO option visible
        composeRule.runOnUiThread { vm.onMediaPickedForRemove(Uri.fromFile(videoFile)) }
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.selectedRemoveMedia.value.kind == SelectedRemoveMediaKind.VIDEO
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("remove_video_unsupported_card").assertIsDisplayed()
        composeRule.onNodeWithTag("remove_pick_video_button").assertIsDisplayed()

        // Selecting a PHOTO reveals REMOVE + AI Model Selector defaulting to U²-NetP
        composeRule.runOnUiThread { vm.onMediaPickedForRemove(Uri.fromFile(photoFile)) }
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.selectedRemoveMedia.value.kind == SelectedRemoveMediaKind.PHOTO
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("remove_execute_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("remove_model_selector_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("U²-NetP").assertIsDisplayed()

        // Switch model to MODNet and verify choice is shown and executed
        composeRule.onNodeWithTag("remove_model_selector_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("remove_model_option_MODNET").performClick()
        composeRule.waitForIdle()
        assertEquals(BgRemovalModel.MODNET, vm.selectedBgRemovalModel.value)
        composeRule.onNodeWithText("MODNet").assertIsDisplayed()

        // Run REMOVE -> preserves full 160x120 resolution and inserts ImageLayer onto canvas
        composeRule.onNodeWithTag("remove_execute_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.document.value.layers.any { it is ImageLayer }
        }
        composeRule.waitForIdle()
        assertEquals(BgRemovalModel.MODNET, capturedModelUsed)
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        val inserted = vm.document.value.layers.last() as ImageLayer
        assertEquals(160, inserted.originalWidth)
        assertEquals(120, inserted.originalHeight)
    }

    @Test
    fun webTabSupportsEnginesFormatsMultiSessionsPreviewImportAndStatePreservation() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()

        val fakePngBmp = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.argb(200, 15, 190, 120))
        }
        val fakePngBytes = ByteArrayOutputStream().also {
            fakePngBmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        fakePngBmp.recycle()

        var lastEngine: WebSearchEngine? = null
        var lastFormat: WebImageFormat? = null
        vm.webImageSearchClient = object : WebImageSearchClient {
            override suspend fun searchImages(
                query: String,
                engine: WebSearchEngine,
                format: WebImageFormat,
                page: Int
            ): Result<WebSearchPageResult> {
                lastEngine = engine
                lastFormat = format
                return Result.success(
                    WebSearchPageResult(
                        items = listOf(
                            WebImageResult(
                                id = "${query}_${engine.id}_${format.id}_$page",
                                title = "$query Result $page",
                                thumbnailUrl = "https://example.com/t_$page.png",
                                imageUrl = "https://example.com/${query}_$page.png",
                                sourceDomain = "example.com",
                                attribution = "Studio Test",
                                width = 64,
                                height = 48,
                                mimeType = "image/png",
                                formatLabel = format.shortLabel
                            )
                        ),
                        nextPage = if (page == 1) 2 else null
                    )
                )
            }

            override suspend fun downloadAndValidateImage(
                item: WebImageResult,
                requestedFormat: WebImageFormat
            ): Result<ValidatedDownloadedImage> {
                return Result.success(
                    ValidatedDownloadedImage(
                        bytes = fakePngBytes,
                        detectedMime = "image/png",
                        fileExtension = "png",
                        width = 64,
                        height = 48
                    )
                )
            }
        }

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("top_tool_web").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("web_search_tool_panel").assertIsDisplayed()

        // Defaults: Google Images & PNG
        composeRule.onNodeWithText("Google Images").assertIsDisplayed()
        composeRule.onNodeWithText("PNG").assertIsDisplayed()

        // Search in Session 1
        composeRule.onNodeWithTag("web_search_input").performTextInput("Nature")
        composeRule.onNodeWithTag("web_search_submit_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            vm.webSessions.value.first().results.isNotEmpty()
        }
        composeRule.waitForIdle()
        assertEquals(WebSearchEngine.GOOGLE, lastEngine)
        assertEquals(WebImageFormat.PNG, lastFormat)
        composeRule.onNodeWithTag("web_results_grid").assertIsDisplayed()
        composeRule.onNodeWithTag("web_result_card_0").assertIsDisplayed()

        // Create Session 2, switch to Bing + ALL Formats, search "Car"
        composeRule.onNodeWithTag("web_new_search_tab_button").performClick()
        composeRule.waitForIdle()
        assertEquals(2, vm.webSessions.value.size)

        composeRule.onNodeWithTag("web_engine_selector").performClick()
        composeRule.onNodeWithTag("web_engine_option_BING").performClick()
        composeRule.onNodeWithTag("web_format_selector").performClick()
        composeRule.onNodeWithTag("web_format_option_ALL").performClick()
        composeRule.onNodeWithTag("web_search_input").performTextInput("Car")
        composeRule.onNodeWithTag("web_search_submit_button").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            vm.webSessions.value[1].results.isNotEmpty()
        }
        composeRule.waitForIdle()
        assertEquals(WebSearchEngine.BING, lastEngine)
        assertEquals(WebImageFormat.ALL, lastFormat)

        // Switching away to REMOVE tab and back to WEB preserves both sessions intact!
        composeRule.onNodeWithTag("top_tool_remove").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("remove_tool_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_web").performClick()
        composeRule.waitForIdle()
        assertEquals(2, vm.webSessions.value.size)

        // Open Preview in Session 2 -> Back restores grid -> Reopen Preview -> DOWNLOAD / IMPORT adds ImageLayer
        composeRule.onNodeWithTag("web_result_card_0").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("web_image_preview_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("web_preview_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("web_results_grid").assertIsDisplayed()

        // Switch back to Session 1 and verify "Nature" results are still preserved
        composeRule.onNodeWithTag("web_session_tab_1").performClick()
        composeRule.waitForIdle()
        assertEquals("Nature", vm.webSessions.value.first().query)
        composeRule.onNodeWithTag("web_result_card_0").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("web_download_import_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.document.value.layers.any { it is ImageLayer }
        }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        val importedLayer = vm.document.value.layers.last() as ImageLayer
        assertEquals(64, importedLayer.originalWidth)
        assertEquals(48, importedLayer.originalHeight)

        // Re-opening WEB tab keeps Session 1 & Session 2 preserved
        composeRule.onNodeWithTag("top_tool_web").performClick()
        composeRule.waitForIdle()
        assertEquals(2, vm.webSessions.value.size)
        assertFalse(vm.webSessions.value[0].results.isEmpty())
    }
}
