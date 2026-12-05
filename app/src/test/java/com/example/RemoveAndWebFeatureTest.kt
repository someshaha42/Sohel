package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.bgremove.BackgroundRemover
import com.example.bgremove.BgRemovalModel
import com.example.bgremove.MatteCompositor
import com.example.bgremove.MattePrediction
import com.example.model.ImageLayer
import com.example.model.TextLayer
import com.example.ui.StudioViewModel
import com.example.ui.screens.EditorScreen
import com.example.ui.theme.PixelForgeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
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
    fun modNetPreprocessorProducesExpectedShapesAndAlignedDimensions() {
        val bmp = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(128, 255, 0))
        }
        val (modBuf, modW, modH) = MatteCompositor.preprocessModNet(bmp)
        assertEquals(512, modW)
        assertEquals(0, modH % 32)
        assertTrue(modH in 256..320)
        assertEquals(3 * modW * modH, modBuf.limit())
        bmp.recycle()
    }

    @Test
    fun modNetModelExistsInAssetsAndU2NetIsRemoved() {
        val assetList = context.assets.list("models")?.toSet().orEmpty()
        assertFalse("u2netp.onnx must be removed from assets/models", "u2netp.onnx" in assetList)
        assertTrue(
            "modnet_photographic_portrait_matting.onnx must exist in assets/models",
            "modnet_photographic_portrait_matting.onnx" in assetList
        )
        val modSize = context.assets.open("models/modnet_photographic_portrait_matting.onnx").use { it.readBytes().size }
        assertTrue("modnet expected ~25 MB, got $modSize", modSize > 20_000_000)
    }

    @Test
    fun webTabIsCompletelyRemovedFromTopBar() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()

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

        // Verify REMOVE tool is displayed in top bar and WEB tab is completely absent
        composeRule.onNodeWithTag("top_tool_remove").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_web").assertDoesNotExist()
        composeRule.onNodeWithTag("web_search_tool_panel").assertDoesNotExist()
        composeRule.onNodeWithTag("remove_tool_panel").assertDoesNotExist()
    }

    @Test
    fun directBackgroundRemovalOnSelectedCanvasObjectOperatesImmediatelyWithoutPickers() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()

        var capturedModelUsed: BgRemovalModel? = null
        vm.backgroundRemover = object : BackgroundRemover {
            override suspend fun predictForegroundMatte(sourceBitmap: Bitmap, model: BgRemovalModel): MattePrediction {
                capturedModelUsed = model
                return MattePrediction(alpha = FloatArray(16) { 0.9f }, width = 4, height = 4)
            }
        }

        // Create a local sample image layer
        val tmpDir = File(context.cacheDir, "remove_direct_test").apply { mkdirs() }
        val photoFile = File(tmpDir, "canvas_obj.png")
        val srcBmp = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(40, 160, 220))
        }
        FileOutputStream(photoFile).use { srcBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        srcBmp.recycle()

        val initialImageLayer = ImageLayer(
            name = "TestObject",
            uriString = photoFile.absolutePath,
            originalWidth = 120,
            originalHeight = 90
        )
        vm.commitChangeDirectForTest { doc ->
            doc.copy(
                layers = listOf(initialImageLayer),
                selectedLayerId = null,
                selectionOrder = emptyList()
            )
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

        // 1. When no object is selected, clicking REMOVE prompts to select an image first
        composeRule.onNodeWithTag("top_tool_remove").performClick()
        composeRule.waitForIdle()
        assertEquals("Please select an image on the canvas first", vm.statusBanner.value)
        composeRule.onNodeWithTag("remove_tool_panel").assertDoesNotExist()

        // 2. When a text layer is selected, informs the user to select an image
        val textLayer = TextLayer(text = "Hello")
        vm.commitChangeDirectForTest { doc ->
            doc.copy(
                layers = listOf(initialImageLayer, textLayer),
                selectedLayerId = textLayer.id,
                selectionOrder = listOf(textLayer.id)
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("top_tool_remove").performClick()
        composeRule.waitForIdle()
        assertEquals("Selected object is not an image. Please select an image layer.", vm.statusBanner.value)

        // 3. When the image layer is selected, clicking REMOVE immediately performs background removal on canvas object!
        // No pickers, no confirmation dialog, no separate removal screen!
        vm.selectLayer(initialImageLayer.id)
        composeRule.waitForIdle()
        assertEquals(initialImageLayer.id, vm.document.value.selectedLayerId)

        composeRule.onNodeWithTag("top_tool_remove").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            !vm.isRemovingBackground.value
        }
        composeRule.waitForIdle()

        assertEquals(BgRemovalModel.MODNET, capturedModelUsed)
        // Verify no separate removal screen was opened
        composeRule.onNodeWithTag("remove_tool_panel").assertDoesNotExist()

        // The image layer on canvas was updated in-place with background removed
        val updatedLayer = vm.document.value.layers.first { it.id == initialImageLayer.id } as ImageLayer
        assertTrue(updatedLayer.uriString != initialImageLayer.uriString)
        assertEquals(120, updatedLayer.originalWidth)
        assertEquals(90, updatedLayer.originalHeight)
        assertTrue(vm.statusBanner.value.startsWith("Background removed"))

        // Undo restores the original layer uri
        assertTrue(vm.canUndo.value)
        vm.undo()
        val reverted = vm.document.value.layers.first { it.id == initialImageLayer.id } as ImageLayer
        assertEquals(initialImageLayer.uriString, reverted.uriString)
    }

    private fun StudioViewModel.commitChangeDirectForTest(transform: (com.example.model.ProjectDocument) -> com.example.model.ProjectDocument) {
        val next = transform(document.value)
        val field = StudioViewModel::class.java.getDeclaredField("_document").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(this) as kotlinx.coroutines.flow.MutableStateFlow<com.example.model.ProjectDocument>
        flow.value = next
    }
}
