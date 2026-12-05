package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.bgremove.BgModelRepository
import com.example.bgremove.BgModelRole
import com.example.bgremove.DetectedObjectBox
import com.example.bgremove.DetectedSubjectCategory
import com.example.bgremove.DynamicOnnxEngine
import com.example.bgremove.MatteCompositor
import com.example.bgremove.NormalizedRect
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
    fun bundledYolov8nAndModNetExistOfflineAndSiluetaRemoved() {
        val assetList = context.assets.list("models")?.toSet().orEmpty()
        assertTrue("yolov8n.onnx must be bundled in assets/models", "yolov8n.onnx" in assetList)
        assertTrue(
            "modnet_photographic_portrait_matting.onnx must be bundled in assets/models",
            "modnet_photographic_portrait_matting.onnx" in assetList
        )
        assertTrue("silueta.onnx must be removed from assets/models", "silueta.onnx" !in assetList)
        val yoloSize = context.assets.open("models/yolov8n.onnx").use { it.readBytes().size }
        val modNetSize = context.assets.open("models/modnet_photographic_portrait_matting.onnx").use { it.readBytes().size }
        assertTrue("yolov8n.onnx expected > 10 MB, got $yoloSize", yoloSize > 10_000_000)
        assertTrue("modnet expected > 20 MB, got $modNetSize", modNetSize > 20_000_000)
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
    fun parseYoloDetectionsUnletterboxesAndAppliesNms() {
        // Original image 800x400 letterboxed into 640x640 -> scale=0.8, padLeft=0, padTop=160
        // Box centered in letterbox (320, 320), size (320, 160) => original normalized [0.25..0.75, 0.25..0.75]
        val anchors = 2
        val yoloOut = FloatArray(84 * anchors)
        // Anchor 0: person 0.90
        yoloOut[0 * anchors + 0] = 320f
        yoloOut[1 * anchors + 0] = 320f
        yoloOut[2 * anchors + 0] = 320f
        yoloOut[3 * anchors + 0] = 160f
        yoloOut[4 * anchors + 0] = 0.90f
        // Anchor 1: overlapping lower-confidence duplicate -> should be suppressed by NMS
        yoloOut[0 * anchors + 1] = 324f
        yoloOut[1 * anchors + 1] = 322f
        yoloOut[2 * anchors + 1] = 318f
        yoloOut[3 * anchors + 1] = 158f
        yoloOut[4 * anchors + 1] = 0.70f

        val dets = DynamicOnnxEngine.parseYoloDetections(
            floats = yoloOut,
            shape = longArrayOf(1L, 84L, 2L),
            srcW = 800,
            srcH = 400,
            targetW = 640,
            targetH = 640,
            scale = 0.8f,
            padLeft = 0,
            padTop = 160
        )
        assertEquals(1, dets.size)
        assertEquals("person", dets[0].label)
        assertEquals(0.25f, dets[0].box.left, 0.02f)
        assertEquals(0.25f, dets[0].box.top, 0.02f)
        assertEquals(0.75f, dets[0].box.right, 0.02f)
        assertEquals(0.75f, dets[0].box.bottom, 0.02f)
    }

    @Test
    fun roiFusionAndColorGuidedFilterSnapEdgesToObjectBoundary() {
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        // Crisp red square foreground in [16..47, 16..47] on white background
        for (y in 0 until size) {
            for (x in 0 until size) {
                val isFg = x in 16..47 && y in 16..47
                bmp.setPixel(x, y, if (isFg) Color.rgb(210, 30, 30) else Color.WHITE)
            }
        }
        // Weak half-cut global matte (diluted at boundary) + sharper ROI matte inside padded box
        val global = FloatArray(size * size) { idx ->
            val x = idx % size
            val y = idx / size
            when {
                x in 20..43 && y in 20..43 -> 0.85f
                x in 14..49 && y in 14..49 -> 0.45f
                else -> 0.1f
            }
        }
        val roi = FloatArray(32 * 32) { idx ->
            val x = idx % 32
            val y = idx / 32
            if (x in 6..25 && y in 6..25) 0.98f else 0.02f
        }
        val roiBox = NormalizedRect(10f / 64f, 10f / 64f, 54f / 64f, 54f / 64f)
        val detBox = DetectedObjectBox("bottle", 0.92f, NormalizedRect(0.25f, 0.25f, 0.75f, 0.75f), DetectedSubjectCategory.PRODUCT_OBJECT)

        val fused = MatteCompositor.fuseGlobalAndRoiMatte(
            globalAlpha = global,
            globalW = size,
            globalH = size,
            roiAlpha = roi,
            roiW = 32,
            roiH = 32,
            roiBox = roiBox,
            detectedBoxes = listOf(detBox),
            targetW = size,
            targetH = size
        )
        val refined = MatteCompositor.refineMatteWithImageGuidance(bmp, fused, size, size, radius = 3, eps = 0.002f)

        // Core inside square must be solid foreground, far corner must be clean background
        assertTrue("Center pixel should be foreground", refined[32 * size + 32] > 0.9f)
        assertTrue("Edge pixel inside boundary should stay preserved", refined[18 * size + 18] > 0.55f)
        assertTrue("Outer background corner must be cleanly zero", refined[2 * size + 2] < 0.08f)
        bmp.recycle()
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
        composeRule.onNodeWithTag("bg_model_item_builtin:SILUETA").assertDoesNotExist()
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

        // BG Remove panel has Eraser refine button (replacing old close button)
        assertEquals(0, composeRule.onAllNodesWithTag("bg_remove_close_button").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("bg_remove_eraser_button").assertIsDisplayed()

        // Closing top-tab drawer via Position or canvas tap restores/switches cleanly
        composeRule.onNodeWithTag("top_tool_position").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("position_tool_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_dock_area").assertDoesNotExist()

        tmpAnime.delete()
        tmpDetector.delete()
        photoFile.delete()
    }
}
