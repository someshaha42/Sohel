package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.bgremove.BgModelRepository
import com.example.bgremove.BgModelRole
import com.example.bgremove.DetectedSubjectCategory
import com.example.bgremove.DynamicOnnxEngine
import com.example.bgremove.OnnxModelMetadata
import com.example.bgremove.OnnxNormalizationMode
import com.example.model.ImageLayer
import com.example.ui.StudioViewModel
import com.example.ui.ToolDrawerTab
import com.example.ui.screens.EditorScreen
import com.example.ui.theme.PixelForgeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BgRemoveDynamicTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun zipImporterExtractsMultipleOnnxModelsAndSkipsNonOnnxFiles(): Unit = runBlocking {
        val tmpZip = File(context.cacheDir, "models_bundle_${System.nanoTime()}.zip")
        ZipOutputStream(FileOutputStream(tmpZip)).use { zos ->
            zos.putNextEntry(ZipEntry("models/yolov8n.onnx"))
            zos.write(ByteArray(256) { 0x11 })
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("nested/u2net_human_seg.onnx"))
            zos.write(ByteArray(512) { 0x22 })
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("nested/isnet-anime.onnx"))
            zos.write(ByteArray(512) { 0x33 })
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("README.txt"))
            zos.write("ignore me".toByteArray())
            zos.closeEntry()
        }

        val repo = BgModelRepository(context)
        val outcome = repo.importZipFileDirectly(tmpZip, env = null)
        assertEquals(3, outcome.imported.size)
        assertEquals(1, outcome.skippedCount)

        val models = repo.models.value
        val yolo = models.first { it.fileName == "yolov8n.onnx" }
        val human = models.first { it.fileName == "u2net_human_seg.onnx" }
        val anime = models.first { it.fileName == "isnet-anime.onnx" }

        assertEquals(BgModelRole.DETECTOR, yolo.role)
        assertEquals(BgModelRole.SEGMENTATION, human.role)
        assertEquals(DetectedSubjectCategory.HUMAN, human.targetCategory)
        assertEquals(DetectedSubjectCategory.ANIME, anime.targetCategory)
        assertEquals("builtin:MODNET", models.first().id)

        tmpZip.delete()
    }

    @Test
    fun bundledYolov8nModNetAndSiluetaExistOfflineInAssets() {
        val assetList = context.assets.list("models")?.toSet().orEmpty()
        assertTrue("yolov8n.onnx must be bundled in assets/models", "yolov8n.onnx" in assetList)
        assertTrue(
            "modnet_photographic_portrait_matting.onnx must be bundled in assets/models",
            "modnet_photographic_portrait_matting.onnx" in assetList
        )
        assertTrue("silueta.onnx must be bundled in assets/models", "silueta.onnx" in assetList)
        val yoloSize = context.assets.open("models/yolov8n.onnx").use { it.readBytes().size }
        val siluetaSize = context.assets.open("models/silueta.onnx").use { it.readBytes().size }
        assertTrue("yolov8n.onnx expected > 10 MB, got $yoloSize", yoloSize > 10_000_000)
        assertTrue("silueta.onnx expected > 40 MB, got $siluetaSize", siluetaSize > 40_000_000)
    }

    @Test
    fun smartRoutingSelectsBestModelForDetectedSubject() {
        val segModels = listOf(
            OnnxModelMetadata(
                id = "builtin:MODNET",
                displayName = "MODNet (Default)",
                fileName = "modnet_photographic_portrait_matting.onnx",
                isBuiltIn = true,
                role = BgModelRole.SEGMENTATION,
                targetCategory = DetectedSubjectCategory.HUMAN
            ),
            OnnxModelMetadata(
                id = "imported:u2net_human_seg.onnx",
                displayName = "u2net_human_seg.onnx",
                fileName = "u2net_human_seg.onnx",
                role = BgModelRole.SEGMENTATION,
                targetCategory = DetectedSubjectCategory.HUMAN
            ),
            OnnxModelMetadata(
                id = "imported:isnet-anime.onnx",
                displayName = "isnet-anime.onnx",
                fileName = "isnet-anime.onnx",
                role = BgModelRole.SEGMENTATION,
                targetCategory = DetectedSubjectCategory.ANIME
            ),
            OnnxModelMetadata(
                id = "imported:birefnet.onnx",
                displayName = "birefnet.onnx",
                fileName = "birefnet.onnx",
                role = BgModelRole.SEGMENTATION,
                targetCategory = DetectedSubjectCategory.PRODUCT_OBJECT
            )
        )

        assertEquals(
            "u2net_human_seg.onnx",
            DynamicOnnxEngine.pickBestSegmentationModel(DetectedSubjectCategory.HUMAN, segModels)?.fileName
        )
        assertEquals(
            "isnet-anime.onnx",
            DynamicOnnxEngine.pickBestSegmentationModel(DetectedSubjectCategory.ANIME, segModels)?.fileName
        )
        assertEquals(
            "birefnet.onnx",
            DynamicOnnxEngine.pickBestSegmentationModel(DetectedSubjectCategory.PRODUCT_OBJECT, segModels)?.fileName
        )
    }

    @Test
    fun dynamicPreAndPostProcessorHandlesYoloAndLogits() {
        // YOLOv8 [1, 84, 2] format: 4 box coords + 80 classes; anchor 1 has high confidence on class 0 (person)
        val channels = 84
        val anchors = 2
        val yoloOut = FloatArray(channels * anchors)
        yoloOut[4 * anchors + 1] = 0.91f // class 0 = person
        val parsed = DynamicOnnxEngine.parseYoloTopDetection(yoloOut, longArrayOf(1L, 84L, 2L))
        assertEquals("person", parsed?.first)
        assertEquals(0.91f, parsed?.second ?: 0f, 0.001f)

        // Raw logits (-5f -> ~0, +5f -> ~1) should automatically undergo sigmoid
        val logits = floatArrayOf(-5f, 5f, 0f, 4f)
        val model = OnnxModelMetadata(
            id = "imported:birefnet.onnx",
            displayName = "birefnet.onnx",
            fileName = "birefnet.onnx",
            normalization = OnnxNormalizationMode.IMAGENET
        )
        val processed = DynamicOnnxEngine.postProcessMaskValues(logits, 2, 2, model)
        assertTrue(processed[0] < 0.02f)
        assertTrue(processed[1] > 0.98f)
        assertEquals(0.5f, processed[2], 0.02f)
    }

    @Test
    fun clickingRemoveOpensBottomOptionsWithDefaultModNetAndHidesYoloDetector(): Unit = runBlocking {
        val vm = StudioViewModel(context as android.app.Application)
        vm.createNewProject()

        // Import both an anime remover and a detector onnx; detector must stay completely hidden from UI
        val tmpAnime = File(context.cacheDir, "isnet-anime.onnx").apply {
            writeBytes(ByteArray(256) { 0x44 })
        }
        val tmpDetector = File(context.cacheDir, "yolov8n.onnx").apply {
            writeBytes(ByteArray(256) { 0x55 })
        }
        vm.bgModelRepository.importFromUris(listOf(Uri.fromFile(tmpAnime), Uri.fromFile(tmpDetector)))
        kotlinx.coroutines.delay(50)

        // Default selection must remain built-in MODNet
        assertEquals("builtin:MODNET", vm.selectedBgModelId.value)

        val photoFile = File(context.cacheDir, "sample_layer_${System.nanoTime()}.png")
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(80, 120, 200))
        }
        FileOutputStream(photoFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        val imgLayer = ImageLayer(
            name = "Sample",
            uriString = photoFile.absolutePath,
            originalWidth = 64,
            originalHeight = 64
        )
        val field = StudioViewModel::class.java.getDeclaredField("_document").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val docFlow = field.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<com.example.model.ProjectDocument>
        docFlow.value = docFlow.value.copy(layers = listOf(imgLayer), selectedLayerId = imgLayer.id)

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {},
                    onImportBgModelsClick = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("top_tool_remove").performClick()
        composeRule.waitForIdle()

        assertEquals(ToolDrawerTab.REMOVE, vm.activeToolDrawer.value)
        // Bottom contextual dock must hide while top-tab drawer is open
        composeRule.onNodeWithTag("bottom_dock_area").assertDoesNotExist()
        composeRule.onNodeWithTag("bg_remove_options_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("bg_remove_import_button").assertIsDisplayed()
        composeRule.onNodeWithTag("bg_remove_process_button").assertIsDisplayed()
        composeRule.onNodeWithTag("bg_remove_active_model_label").assertIsDisplayed()
        composeRule.onNodeWithText("MODNet (Default)").assertIsDisplayed()
        composeRule.onNodeWithTag("bg_remove_model_list")
            .performScrollToNode(hasTestTag("bg_model_item_builtin:SILUETA"))
        composeRule.onNodeWithText("Silueta (Built-in)").assertIsDisplayed()
        // yolov8n detector must never appear in UI
        composeRule.onNodeWithText("yolov8n.onnx").assertDoesNotExist()
        composeRule.onNodeWithTag("bg_model_item_imported:yolov8n.onnx").assertDoesNotExist()

        // Scroll LazyColumn to imported model and switch manually
        composeRule.onNodeWithTag("bg_remove_model_list")
            .performScrollToNode(hasTestTag("bg_model_item_imported:isnet-anime.onnx"))
        composeRule.onNodeWithTag("bg_model_item_imported:isnet-anime.onnx")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals("imported:isnet-anime.onnx", vm.selectedBgModelId.value)

        // Closing top-tab drawer restores bottom contextual dock; opening Position hides it again
        composeRule.onNodeWithTag("bg_remove_close_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_dock_area").assertIsDisplayed()

        composeRule.onNodeWithTag("top_tool_position").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("position_tool_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_dock_area").assertDoesNotExist()

        tmpAnime.delete()
        tmpDetector.delete()
        photoFile.delete()
    }
}
