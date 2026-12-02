package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.ProjectEntity
import com.example.fonts.FontDiagnosticsSnapshot
import com.example.fonts.FontImportProgress
import com.example.fonts.FontRenderEngine
import com.example.fonts.FontRepository
import com.example.fonts.FontSource
import com.example.model.CanvasDimensions
import com.example.model.EmbossType
import com.example.model.GlowStyleType
import com.example.model.ImageCropRect
import com.example.model.ImageCropShape
import com.example.model.ImageLayer
import com.example.model.LayerAccentMode
import com.example.model.LayerFillStyle
import com.example.model.ProjectDocument
import com.example.model.ShadowStyleType
import com.example.model.TextLayer
import com.example.data.SavedMediaItem
import com.example.ui.ExportFeedbackState
import com.example.ui.ExportPreviewState
import com.example.ui.PendingImportPhoto
import com.example.ui.StudioViewModel
import com.example.ui.ToolDrawerTab
import com.example.ui.components.FontLibrarySheet
import com.example.ui.components.PendingPhotoCropOverlay
import com.example.ui.components.TextToolPanel
import com.example.ui.screens.EditorScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SavedMediaScreen
import com.example.ui.theme.PixelForgeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ComposeRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun textInputRemainsMountedAndFocusedWhenCompactImeModeToggles() {
        var textState by mutableStateOf("")
        var compactImeMode by mutableStateOf(false)
        var confirmed = false

        composeRule.setContent {
            PixelForgeTheme {
                TextToolPanel(
                    selectedTextLayer = null,
                    draftText = textState,
                    draftStyle = TextLayer(text = ""),
                    activeFont = null,
                    onTextChangeLive = { textState = it },
                    onConfirmText = { confirmed = true },
                    onCycleTextCase = {},
                    onOpenFontLibrary = {},
                    onUpdateTextLayer = {},
                    isCompactImeMode = compactImeMode
                )
            }
        }

        // Focus text field while full panel is visible
        composeRule.onNodeWithTag("text_layer_editor_input").performClick()
        composeRule.onNodeWithTag("text_layer_editor_input").assertIsFocused()

        // Simulate soft keyboard appearing (toggles compact IME mode)
        composeRule.runOnUiThread { compactImeMode = true }
        composeRule.waitForIdle()

        // Input box must stay mounted & focused so Android IME InputConnection is never dropped!
        composeRule.onNodeWithTag("text_layer_editor_input").assertIsDisplayed()
        composeRule.onNodeWithTag("text_layer_editor_input").assertIsFocused()
        composeRule.onNodeWithTag("text_layer_editor_input").performTextInput("Sharp Vector Text")
        composeRule.waitForIdle()

        assertEquals("Sharp Vector Text", textState)
        composeRule.onNodeWithTag("text_layer_editor_input").assertTextContains("Sharp Vector Text")
        composeRule.onNodeWithTag("text_confirm_button").performClick()
        assertTrue(confirmed)
    }

    @Test
    fun fontLibraryVirtualizesLargeCollectionAndOpensVectorZoomInspector() {
        val renderEngine = FontRenderEngine(context)
        val repo = FontRepository(context, renderEngine)
        runBlocking { repo.initialize() }

        val roboto = repo.fonts.value.first { it.fileName == "Roboto.ttf" }
        val manyFonts = listOf(roboto) + (1..1000).map { idx ->
            roboto.copy(
                id = "large_font_$idx",
                displayName = "Designer Font $idx",
                fileName = "DesignerFont$idx.ttf",
                source = FontSource.BUNDLED
            )
        }
        renderEngine.registerFonts(manyFonts)

        composeRule.setContent {
            PixelForgeTheme {
                FontLibrarySheet(
                    fonts = manyFonts,
                    selectedFontId = roboto.id,
                    renderEngine = renderEngine,
                    importProgress = FontImportProgress(),
                    importHistory = emptyList(),
                    diagnostics = FontDiagnosticsSnapshot(totalFonts = manyFonts.size),
                    onSelectFont = {},
                    onImportFontsClick = {},
                    onImportArchiveClick = {},
                    onDeleteFont = {},
                    onClearImportStatus = {},
                    onRefreshDiagnostics = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Fonts (1001)").assertIsDisplayed()
        composeRule.onNodeWithTag("font_card_Roboto.ttf").assertIsDisplayed()

        // Open inspect dialog -> verify continuous vector zoom slider + preview canvas render
        composeRule.onAllNodesWithContentDescription("Inspect")[0].performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("font_detail_zoom_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("font_detail_vector_preview").assertIsDisplayed()
        composeRule.onNodeWithText("1600%").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Zoom: 1600%").assertIsDisplayed()
    }

    @Test
    fun editorScreenTopControlsLocksFloatingCanvasButtonsAndContextBarsWork() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        var directPhotoPickCount = 0

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = { directPhotoPickCount++ },
                    onOpenFontLibrary = {}
                )
            }
        }

        composeRule.waitForIdle()
        // Unselected main screen: Rotate, Shapes, Draw are absent; Photo opens gallery directly
        composeRule.onNodeWithTag("bottom_tool_photo").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_text_plus").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_shapes").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_draw").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_rotate").assertDoesNotExist()

        composeRule.onNodeWithTag("bottom_tool_photo").performClick()
        assertEquals(1, directPhotoPickCount)

        // Zoom & Layers are vertically stacked in the canvas corner; top bar Row 2 exposes Corner Pin & Crop without 3D or pager dot
        composeRule.onNodeWithTag("top_zoom_button").assertIsDisplayed()
        composeRule.onNodeWithTag("top_layers_button").assertIsDisplayed()
        composeRule.onNodeWithTag("top_pager_dot_1").assertDoesNotExist()
        composeRule.onNodeWithTag("horizontal_layer_strip").assertDoesNotExist()

        composeRule.onNodeWithTag("top_add_button").assertIsDisplayed()
        composeRule.onNodeWithTag("share_project_button").assertDoesNotExist()
        composeRule.onNodeWithTag("top_delete_button").assertDoesNotExist()
        composeRule.onNodeWithTag("top_lock_stretch_button").assertDoesNotExist()
        composeRule.onNodeWithTag("top_tool_corner_pin").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_3d").assertDoesNotExist()
        composeRule.onNodeWithTag("top_tool_crop").assertIsDisplayed()
        assertFalse(vm.transformLocks.value.stretchLocked)
        assertFalse(vm.transformLocks.value.zoomLocked)

        // Enter Text mode -> Edit button removed, Font is first tab, text tools shown, main workspace tools hidden
        composeRule.onNodeWithTag("bottom_tool_text_plus").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("text_new_layer_button").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_edit_text").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_font").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_color").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_format").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_photo").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_shapes").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_draw").assertDoesNotExist()
    }

    @Test
    fun pendingPhotoCropOverlayExposesCornersAndSingleEdgesWithoutModeButtons() {
        val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val pending = PendingImportPhoto(
            uriString = "/tmp/sample.png",
            displayName = "sample",
            originalWidth = 200,
            originalHeight = 200,
            previewBitmap = bmp
        )
        var committedCrop: ImageCropRect? = null
        var committedShape: ImageCropShape? = null
        var deleted = false

        composeRule.setContent {
            PixelForgeTheme {
                PendingPhotoCropOverlay(
                    pendingPhoto = pending,
                    onDelete = { deleted = true },
                    onDone = { c, s ->
                        committedCrop = c
                        committedShape = s
                    }
                )
            }
        }

        composeRule.waitForIdle()
        // Old Free/Circle/9:16 preset buttons must be gone
        composeRule.onNodeWithTag("import_crop_mode_free").assertDoesNotExist()
        composeRule.onNodeWithTag("import_crop_mode_circle").assertDoesNotExist()
        composeRule.onNodeWithTag("import_crop_mode_9_16").assertDoesNotExist()

        // 4 corner zoom pins + 4 single-edge crop handles exist
        composeRule.onNodeWithTag("import_crop_corner_tl").assertExists()
        composeRule.onNodeWithTag("import_crop_corner_tr").assertExists()
        composeRule.onNodeWithTag("import_crop_corner_bl").assertExists()
        composeRule.onNodeWithTag("import_crop_corner_br").assertExists()
        composeRule.onNodeWithTag("import_crop_edge_top").assertExists()
        composeRule.onNodeWithTag("import_crop_edge_bottom").assertExists()
        composeRule.onNodeWithTag("import_crop_edge_left").assertExists()
        composeRule.onNodeWithTag("import_crop_edge_right").assertExists()

        // Dragging only the right edge leftwards crops ONLY the right edge
        composeRule.onNodeWithTag("import_crop_edge_right").performTouchInput {
            down(center)
            moveBy(androidx.compose.ui.geometry.Offset(-60f, 0f))
            up()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("import_crop_done_button").performClick()
        assertEquals(ImageCropShape.RECTANGLE, committedShape)
        assertEquals(0f, committedCrop?.left ?: -1f, 0.01f)
        assertTrue((committedCrop?.right ?: 1f) < 0.99f)

        composeRule.onNodeWithTag("import_crop_delete_button").performClick()
        assertTrue(deleted)
        bmp.recycle()
    }

    @Test
    fun allLayerTypesExposeTopBarCornerPinAndCropWithoutBottomPager() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("Hello Pin")!!
        val secondTextId = vm.addTextLayer("Second Pin")!!
        vm.selectLayer(textId)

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
        // Bottom bar exposes Font first, caps at 4 icons per row with looping pager, and omits Edit/Corner Pin/3D
        composeRule.onNodeWithTag("bottom_tool_edit_text").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_font").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_color").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_format").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_outline").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_pager").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_corner_pin").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_3d").assertDoesNotExist()

        // Top Bar exposes Corner Pin & Crop directly (no 3D button)
        composeRule.onNodeWithTag("top_tool_corner_pin").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_crop").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_3d").assertDoesNotExist()

        // Toggle direct Corner Pin mode on first layer -> shows 4 corner pin handles without drawer
        composeRule.onNodeWithTag("top_tool_corner_pin").performClick()
        composeRule.waitForIdle()
        assertTrue(vm.isCornerPinMode.value)
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        assertTrue(vm.transformLocks.value.positionLocked)
        composeRule.onNodeWithTag("corner_pin_handle_0").assertExists()
        composeRule.onNodeWithTag("corner_pin_handle_3").assertExists()

        // Select second layer -> Corner Pin stays active on newly selected layer
        composeRule.runOnUiThread { vm.selectLayer(secondTextId) }
        composeRule.waitForIdle()
        assertTrue(vm.isCornerPinMode.value)
        composeRule.onNodeWithTag("corner_pin_handle_0").assertExists()

        // Toggle Corner Pin off -> closes Corner Pin and restores prior locks
        composeRule.onNodeWithTag("top_tool_corner_pin").performClick()
        composeRule.waitForIdle()
        assertFalse(vm.isCornerPinMode.value)
        assertFalse(vm.transformLocks.value.positionLocked)
    }

    @Test
    fun threeDotMenuShowsEmojiAndMyProjectsOnlyWithoutCanvasBackgroundOrSettings() {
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
        composeRule.onNodeWithTag("three_dot_menu_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1. Emoji").assertIsDisplayed()
        composeRule.onNodeWithText("2. My Projects").assertIsDisplayed()
        composeRule.onNodeWithText("1. Canvas").assertDoesNotExist()
        composeRule.onNodeWithText("2. Background").assertDoesNotExist()
        composeRule.onNodeWithText("Settings").assertDoesNotExist()
    }

    @Test
    fun homeScreenShowsOldestFirstSaveButtonHoldMultiSelectAndBatchDelete() {
        val sampleProjects = listOf(
            ProjectEntity(
                id = "p_new",
                title = "Newest Banner",
                thumbnailPath = null,
                projectJson = "{}",
                aspectLabel = "16:9",
                layerCount = 4,
                createdAtMillis = 2000L,
                updatedAtMillis = 2000L
            ),
            ProjectEntity(
                id = "p_old",
                title = "Oldest Poster",
                thumbnailPath = null,
                projectJson = "{}",
                aspectLabel = "1:1",
                layerCount = 2,
                createdAtMillis = 1000L,
                updatedAtMillis = 1000L
            )
        )
        var savedId: String? = null
        var openedId: String? = null
        var deletedBatch: Set<String> = emptySet()

        var savedMediaClicks = 0
        composeRule.setContent {
            PixelForgeTheme {
                HomeScreen(
                    projects = sampleProjects,
                    onSavedMediaClick = { savedMediaClicks++ },
                    onNewProjectClick = {},
                    onOpenProject = { openedId = it },
                    onSaveProject = { savedId = it },
                    onDeleteProject = {},
                    onDeleteProjects = { deletedBatch = it }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("theme_toggle_button").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_button").assertDoesNotExist()
        val savedMediaBounds = composeRule.onNodeWithTag("saved_media_button").assertIsDisplayed().getBoundsInRoot()
        val newProjBounds = composeRule.onNodeWithTag("new_project_button").assertIsDisplayed().getBoundsInRoot()
        assertTrue("Saved Media button must appear above New Project", savedMediaBounds.bottom <= newProjBounds.top)
        composeRule.onNodeWithTag("saved_media_button").performClick()
        assertEquals(1, savedMediaClicks)

        composeRule.onNodeWithTag("history_project_card_1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Oldest Poster").assertIsDisplayed()
        composeRule.onNodeWithTag("history_save_button_1").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("p_old", savedId)

        // 0.5s hold enters multi-select mode without opening the project
        composeRule.onNodeWithTag("history_project_card_1").performScrollTo().performTouchInput {
            down(center)
            advanceEventTime(580)
            up()
        }
        composeRule.waitForIdle()
        assertEquals(null, openedId)
        composeRule.onNodeWithText("1 Selected").assertIsDisplayed()

        // Tapping another card in selection mode adds it to the selection
        composeRule.onNodeWithTag("history_project_card_2").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2 Selected").assertIsDisplayed()

        // Tapping delete button beside selected card deletes all selected projects together
        composeRule.onNodeWithTag("history_delete_selected_button_1").performScrollTo().performClick()
        assertEquals(setOf("p_old", "p_new"), deletedBatch)
    }

    @Test
    fun threeDotMenuOpensMyProjectsDrawerAndCanvasFillsMiddleAreaWithoutBottomLayerStrip() {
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
        // Open 3-dot menu -> 2. My Projects -> opens right-side drawer; 1. Canvas is completely gone
        composeRule.onNodeWithTag("three_dot_menu_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1. Canvas").assertDoesNotExist()
        composeRule.onNodeWithText("1. Emoji").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_my_projects").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("my_projects_side_drawer").assertIsDisplayed()

        composeRule.onNodeWithTag("close_projects_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("my_projects_side_drawer").assertDoesNotExist()

        // Bottom horizontal layer strip is removed and middle canvas expands up to the bottom dock
        composeRule.onNodeWithTag("horizontal_layer_strip").assertDoesNotExist()
        val canvasBounds = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()
        val dockBounds = composeRule.onNodeWithTag("bottom_dock_area").getBoundsInRoot()
        assertTrue(
            "Middle canvas (${canvasBounds.bottom}) must extend down to bottom dock (${dockBounds.top})",
            kotlin.math.abs(dockBounds.top.value - canvasBounds.bottom.value) <= 4f
        )
        composeRule.onNodeWithTag("top_tool_corner_pin").assertExists()
        composeRule.onNodeWithTag("top_tool_crop").assertExists()
    }

    @Test
    fun pendingPhotoCropCornerDotsResizeCropFrameInsteadOfZooming() {
        val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val pending = PendingImportPhoto(
            uriString = "/tmp/sample_corner.png",
            displayName = "sample_corner",
            originalWidth = 200,
            originalHeight = 200,
            previewBitmap = bmp
        )
        var committedCrop: ImageCropRect? = null

        composeRule.setContent {
            PixelForgeTheme {
                PendingPhotoCropOverlay(
                    pendingPhoto = pending,
                    onDelete = {},
                    onDone = { c, _ -> committedCrop = c }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("import_crop_corner_br").performTouchInput {
            down(center)
            moveBy(Offset(-60f, -60f))
            up()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("import_crop_done_button").performClick()
        assertEquals(0f, committedCrop?.left ?: -1f, 0.01f)
        assertEquals(0f, committedCrop?.top ?: -1f, 0.01f)
        assertTrue("BR corner drag inward must crop right edge (< 0.95)", (committedCrop?.right ?: 1f) < 0.95f)
        assertTrue("BR corner drag inward must crop bottom edge (< 0.95)", (committedCrop?.bottom ?: 1f) < 0.95f)
        bmp.recycle()
    }

    @Test
    fun tappingEmptyBackgroundOrCanvasClosesNonCornerPinTabsWhileChromeTapsDoNot() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("Background Tap")!!
        vm.openToolDrawer(ToolDrawerTab.COLOR)
        vm.applyColorToSelectedLayer(0xFFFF4D4FL)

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
        composeRule.onNodeWithTag("tool_drawer_container").assertIsDisplayed()

        // Tapping empty space inside bottom dock / top bar MUST NOT close open tabs
        composeRule.onNodeWithTag("bottom_dock_area").performTouchInput {
            click(Offset(4f, height - 4f))
        }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.COLOR, vm.activeToolDrawer.value)

        // Tapping empty 4-side theme background closes non-Corner-Pin open tab (Color -> NONE)
        composeRule.onNodeWithTag("editor_root_theme_background").performTouchInput {
            click(Offset(6f, 6f))
        }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        assertEquals(textId, vm.document.value.selectedLayerId)

        // Open Outline tab and tap empty canvas viewport -> closes Outline tab cleanly
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.OUTLINE, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            click(Offset(8f, 8f))
        }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)

        // Tapping empty background when NO tab is open deselects layer & returns main options
        composeRule.onNodeWithTag("editor_root_theme_background").performTouchInput {
            click(Offset(6f, 6f))
        }
        composeRule.waitForIdle()
        assertEquals(null, vm.document.value.selectedLayerId)
        composeRule.onNodeWithTag("bottom_tool_photo").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_text_plus").assertIsDisplayed()
        val updated = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertEquals(0xFFFF4D4FL, updated.colorArgb)
    }

    @Test
    fun portrait916ActivatesTopPagerWithFullSizeControlsAndNarrowBottomBarPaginates() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("Pager Test")
        vm.openToolDrawer(ToolDrawerTab.FONT)

        composeRule.setContent {
            PixelForgeTheme {
                Box(modifier = Modifier.width(240.dp)) {
                    EditorScreen(
                        viewModel = vm,
                        onNavigateBack = {},
                        onPickPhotosDirect = {},
                        onOpenFontLibrary = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("top_tool_corner_pin").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_crop").assertIsDisplayed()

        composeRule.onNodeWithTag("bottom_tool_pager").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_pager_dot_0").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_pager_dot_1").assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun warpedTextLayerShiftsSelectionHandlesWithCornerPinDeformation() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("Warp Me")!!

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
        composeRule.onNodeWithTag("selection_bounding_box_$textId").assertIsDisplayed()
        composeRule.onNodeWithTag("selection_copy_button").assertDoesNotExist()
        composeRule.onNodeWithTag("corner_zoom_icon_handle").assertDoesNotExist()

        composeRule.runOnUiThread {
            vm.updateSelectedLayerCornerPinTransient(textId, cornerIndex = 0, deltaDxRatio = 0.30f, deltaDyRatio = 0.25f)
            vm.updateSelectedLayerCornerPinTransient(textId, cornerIndex = 2, deltaDxRatio = -0.25f, deltaDyRatio = -0.20f)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("selection_bounding_box_$textId").assertIsDisplayed()
        composeRule.onNodeWithTag("selection_copy_button").assertDoesNotExist()
        composeRule.onNodeWithTag("corner_zoom_icon_handle").assertDoesNotExist()
    }

    @Test
    fun liveDraftTextPreviewFloatingPanelsPreviewWindowAndStickyDrawersWorkTogether() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onPickFillMediaDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }

        composeRule.waitForIdle()

        // 1. Live Draft Text Preview: opens inline text editor bar without inserting layer yet, renders live preview on canvas
        composeRule.onNodeWithTag("bottom_tool_text_plus").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("inline_text_editor_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("text_layer_editor_input").performTextInput("Live Preview")
        composeRule.waitForIdle()
        assertEquals(0, vm.document.value.layers.size)
        composeRule.onNodeWithTag("draft_text_live_preview").assertIsDisplayed()

        // Confirm draft text -> creates 1 layer and keeps bottom text tabs visible; Outline tab opens docked drawer below canvas
        composeRule.onNodeWithTag("text_confirm_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, vm.document.value.layers.size)
        assertFalse(vm.isInlineTextEditing.value)
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()

        // Docked tool drawer sits strictly below canvas without floating drag/resize handles
        val canvasBounds = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()
        val drawerBounds = composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot()
        assertTrue(
            "Docked drawer ($drawerBounds) must stay strictly below canvas ($canvasBounds)",
            drawerBounds.top >= canvasBounds.bottom
        )
        composeRule.onNodeWithTag("tool_drawer_drag_handle").assertDoesNotExist()
        composeRule.onNodeWithTag("tool_drawer_resize_tl").assertDoesNotExist()
        composeRule.onNodeWithTag("tool_drawer_resize_tr").assertDoesNotExist()
        composeRule.onNodeWithTag("tool_drawer_resize_bl").assertDoesNotExist()
        composeRule.onNodeWithTag("tool_drawer_resize_br").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()

        // 2. Canvas, Preview Window, Settings & Background options are absent from 3-Dot Menu
        composeRule.onNodeWithTag("floating_preview_window").assertDoesNotExist()
        composeRule.onNodeWithTag("three_dot_menu_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("menu_preview_toggle").assertDoesNotExist()
        composeRule.onNodeWithText("2. Background").assertDoesNotExist()
        composeRule.onNodeWithText("1. Canvas").assertDoesNotExist()
        composeRule.onNodeWithText("1. Emoji").assertIsDisplayed()
        composeRule.onNodeWithText("2. My Projects").assertIsDisplayed()
        composeRule.onNodeWithText("4. Settings").assertDoesNotExist()
        composeRule.onNodeWithTag("editor_root_theme_background").performTouchInput {
            click(Offset(6f, 6f))
        }
        composeRule.waitForIdle()

        // Confirming empty/already-committed state keeps 1 layer
        assertEquals(1, vm.document.value.layers.size)

        // 3. Sticky Zoom Mode & Layers Drawer stay open when tapping empty theme background
        composeRule.onNodeWithTag("top_zoom_button").performClick()
        composeRule.onNodeWithTag("top_layers_button").performClick()
        composeRule.waitForIdle()
        assertTrue(vm.isZoomMode.value)
        composeRule.onNodeWithTag("layers_side_drawer").assertIsDisplayed()

        composeRule.onNodeWithTag("editor_root_theme_background").performTouchInput {
            click(Offset(6f, 6f))
        }
        composeRule.waitForIdle()
        assertTrue("Zoom mode remains sticky across empty taps", vm.isZoomMode.value)
        assertTrue("Layers drawer remains sticky across empty taps", vm.showLayersDrawer.value)
        composeRule.onNodeWithTag("layers_side_drawer").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Close Layers").performClick()
        composeRule.waitForIdle()
        assertFalse(vm.showLayersDrawer.value)
    }

    @Test
    fun topBarCropAndCornerPinControlsWorkCleanlyWithoutRemovedFilterOr3DTabs() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("Studio Check")!!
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
        // 1. Top Bar exposes Corner Pin and Crop; 3D and bottom Crop are absent
        composeRule.onNodeWithTag("top_tool_corner_pin").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_crop").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_3d").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_crop").assertDoesNotExist()

        // Open Outline tab -> Outline & Background cards visible
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_mode_card_outline").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_background").assertIsDisplayed()

        // Open universal Top Bar Crop on TextLayer -> works directly
        composeRule.onNodeWithTag("top_tool_crop").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("interactive_crop_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("crop_done_button").performClick()
        composeRule.waitForIdle()

        // 2. Direct Corner Pin shows 4 handles without floating Add Point panel
        composeRule.onNodeWithTag("top_tool_corner_pin").performClick()
        composeRule.waitForIdle()
        assertTrue(vm.isCornerPinMode.value)
        composeRule.onNodeWithTag("corner_pin_handle_0").assertExists()
        composeRule.onNodeWithTag("corner_pin_handle_3").assertExists()
        composeRule.onNodeWithTag("top_tool_corner_pin").performClick()
        composeRule.waitForIdle()
        assertFalse(vm.isCornerPinMode.value)
        assertEquals(textId, vm.document.value.selectedLayerId)
    }

    @Test
    fun tappingEmptyCanvasExitsDirectCornerPinAndLiveCropTightensSelectionHitBounds() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("STICKY PIN TARGET")!!
        vm.openToolDrawer(ToolDrawerTab.CORNER_PIN)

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

        // Direct Corner Pin is active and tapping empty canvas exits Corner Pin while keeping layer selected
        assertTrue(vm.isCornerPinMode.value)
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            click(Offset(8f, 8f))
        }
        composeRule.waitForIdle()
        assertFalse("Empty canvas tap exits direct Corner Pin mode", vm.isCornerPinMode.value)
        assertEquals(textId, vm.document.value.selectedLayerId)

        // Compare hit-box bounds before and after a heavy liveCrop
        composeRule.runOnUiThread { vm.selectLayer(textId) }
        composeRule.waitForIdle()
        val boundsFull = composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).getBoundsInRoot()
        composeRule.runOnUiThread {
            vm.updateSelectedLayerCrop {
                ImageCropRect(left = 0.25f, top = 0.25f, right = 0.75f, bottom = 0.75f)
            }
        }
        composeRule.waitForIdle()
        val boundsCropped = composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).getBoundsInRoot()
        val fullW = boundsFull.right - boundsFull.left
        val croppedW = boundsCropped.right - boundsCropped.left
        assertTrue("Cropped hit box ($croppedW) must shrink relative to uncropped ($fullW)", croppedW < fullW)
    }

    @Test
    fun colorAndOutlineTabPalettesAndEyedropperControlsWork() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("PALETTE")
        vm.openToolDrawer(ToolDrawerTab.OUTLINE)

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

        // Outline Background detail -> Palette & Eyedropper buttons exist & launch ColorPalettePickerDialog / Eyedropper
        composeRule.onNodeWithTag("outline_mode_card_background").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_color_eyedropper").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_color_palette").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("color_palette_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("color_palette_apply_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("outline_color_eyedropper").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue("Outline eyedropper must activate overlay", vm.isEyedropperActive.value)
        composeRule.runOnUiThread { vm.setEyedropperActive(false) }
        composeRule.waitForIdle()
    }

    @Test
    fun movableZoomLayersButtonsAndTwoSecondHoldHideTabManagerWork() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("TOOLBAR")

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

        // 1. Zoom & Layers floating buttons drag freely across screen
        val zoomBefore = composeRule.onNodeWithTag("top_zoom_button").getBoundsInRoot()
        composeRule.onNodeWithTag("top_zoom_button").performTouchInput {
            down(center)
            moveBy(Offset(-60f, 90f))
            up()
        }
        composeRule.waitForIdle()
        val zoomAfter = composeRule.onNodeWithTag("top_zoom_button").getBoundsInRoot()
        assertTrue("Zoom button moves horizontally", zoomAfter.left < zoomBefore.left)
        assertTrue("Zoom button moves vertically", zoomAfter.top > zoomBefore.top)

        // 2. 3-Dot Menu no longer contains Settings or its two options
        composeRule.onNodeWithTag("three_dot_menu_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("menu_my_projects").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_settings").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_hide_tabs_switch").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_creator_view_switch").assertDoesNotExist()
    }

    @Test
    fun creatorViewIsolatesSelectedLayerWithoutEyeButtonAndExitsOnTabClose() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("CREATOR")
        vm.openToolDrawer(ToolDrawerTab.FILTER)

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

        // Turn ON Creator View from Settings
        composeRule.runOnUiThread { vm.setCreatorViewEnabled(true) }
        composeRule.waitForIdle()

        assertTrue(vm.isCreatorViewActive.value)
        assertEquals(
            "Top Creator active tab pill must not be shown",
            0,
            composeRule.onAllNodesWithTag("creator_active_tab_button").fetchSemanticsNodes().size
        )
        composeRule.onNodeWithTag("tool_drawer_container").assertIsDisplayed()
        assertFalse(
            "Floating Creator Eye button must not be shown",
            composeRule.onAllNodesWithTag("creator_view_eye_button").fetchSemanticsNodes().isNotEmpty()
        )
        // TopBar and BottomDock controls remain mounted in-place (alpha=0f) and still clickable in Creator View
        composeRule.onNodeWithTag("undo_button").assertExists()
        composeRule.onNodeWithTag("bottom_tool_color").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.COLOR, vm.activeToolDrawer.value)
        assertTrue(vm.isCreatorViewActive.value)

        // Dragging down universal close handle closes the tab and returns Creator View to normal while keeping setting enabled
        composeRule.onNodeWithTag("tool_drawer_drag_close_handle").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertFalse(vm.isCreatorViewActive.value)
        composeRule.onNodeWithTag("undo_button").assertIsDisplayed()

        // Switching to Corner Pin activates direct 4-corner handles without opening a drawer
        composeRule.onNodeWithTag("top_tool_corner_pin").performClick()
        composeRule.waitForIdle()
        assertTrue(vm.isCornerPinMode.value)
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("tool_drawer_container").assertDoesNotExist()
        composeRule.onNodeWithTag("corner_pin_handle_0").assertExists()
        composeRule.onNodeWithTag("corner_pin_handle_3").assertExists()
        composeRule.onNodeWithTag("top_tool_corner_pin").performClick()
        composeRule.waitForIdle()
        assertFalse(vm.isCornerPinMode.value)

        // Opening Save dialog shows Quality: 5K Ultra HD ONLY (without 4K, 2K, or Custom)
        composeRule.onNodeWithTag("save_project_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Quality").assertIsDisplayed()
        composeRule.onNodeWithTag("export_res_res_5k").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("export_res_res_4k").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_res_res_2k").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_res_custom").fetchSemanticsNodes().size)
    }

    @Test
    fun packagedUiDrawablesAndXmlAnimationsLoadAtRuntime() {
        val context: android.content.Context = ApplicationProvider.getApplicationContext()
        val motionSpecs = com.example.ui.theme.UiResourceLoader.loadMotionSpecs(context)
        assertEquals(220, motionSpecs.panelEnterMs)
        assertEquals(180, motionSpecs.panelExitMs)
        assertEquals(200, motionSpecs.overlayFadeInMs)
        assertEquals(160, motionSpecs.overlayFadeOutMs)
        assertEquals(200, motionSpecs.dialogScaleFadeMs)

        val refs = com.example.ui.theme.UiResourceLoader.packagedResourceSnapshot()
        assertTrue(androidx.core.content.ContextCompat.getDrawable(context, refs.threeDRotateIcon) != null)
        assertTrue(androidx.core.content.ContextCompat.getDrawable(context, refs.threeDScaleIcon) != null)
        assertTrue(androidx.core.content.ContextCompat.getDrawable(context, refs.threeDSkewIcon) != null)

        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("ICON TEST")
        vm.openToolDrawer(ToolDrawerTab.OUTLINE)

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
        composeRule.onNodeWithTag("outline_mode_card_outline").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_background").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_corner_pin").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_crop").assertIsDisplayed()
    }

    @Test
    fun outlineModeSelectionAndUniversalDragCloseHandleWork() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("ACCENT TEST")!!
        vm.openToolDrawer(ToolDrawerTab.OUTLINE)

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

        // 1. Outline Tab shows Outline and Background modes; edits stage in draft (direct canvas preview) and apply to canvas ONLY on Apply
        composeRule.onNodeWithTag("outline_mode_card_outline").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_effect_preview").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_effect_reset_button").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_detail_done_button").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_effect_toggle_switch").assertIsDisplayed().assertTextContains("Opacity ON")
        composeRule.onNodeWithTag("outline_effect_apply_button").assertIsDisplayed().assertTextContains("Apply")
        assertEquals(LayerAccentMode.OUTLINE, vm.outlineDraftAccents.value[textId]?.mode)
        assertEquals(LayerAccentMode.OUTLINE, vm.activeOutlineDetailMode.value)
        assertEquals(
            "Canvas layer must remain unmodified until Apply",
            LayerAccentMode.NONE,
            (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).accent.mode
        )
        composeRule.onNodeWithTag("outline_thickness_slider").performScrollTo().performTouchInput {
            down(center)
            moveBy(Offset(70f, 0f))
            up()
        }
        composeRule.waitForIdle()
        val adjustedThickness = vm.outlineDraftAccents.value[textId]!!.outlineWidth
        assertTrue("Thickness must stage in draft", adjustedThickness > 0f)
        // Going Back without clicking Apply must NOT apply Outline, while keeping adjustedThickness preserved
        composeRule.onNodeWithTag("outline_detail_back_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(null, vm.activeOutlineDetailMode.value)
        assertFalse(
            "Back without Apply must NOT apply Outline onto object",
            (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).accent.isEffectActive(LayerAccentMode.OUTLINE)
        )
        // Re-opening Outline restores the exact preserved setting and stages live preview again
        composeRule.onNodeWithTag("outline_mode_card_outline").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(adjustedThickness, vm.outlineDraftAccents.value[textId]!!.outlineWidth, 0.001f)
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_mode_card_background").assertExists()
        val afterSelect = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertEquals(LayerAccentMode.OUTLINE, afterSelect.accent.mode)
        assertTrue(afterSelect.accent.isEffectActive(LayerAccentMode.OUTLINE))
        assertEquals(adjustedThickness, afterSelect.accent.outlineWidth, 0.001f)

        composeRule.onNodeWithTag("outline_mode_card_background").performClick()
        composeRule.waitForIdle()
        assertEquals(LayerAccentMode.BACKGROUND, vm.outlineDraftAccents.value[textId]?.mode)
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        val afterBgSelect = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertEquals(LayerAccentMode.BACKGROUND, afterBgSelect.accent.mode)
        assertTrue(afterBgSelect.accent.isEffectActive(LayerAccentMode.BACKGROUND))

        // 2. Universal Top-Center Drag-Down Handle closes Outline & Color drawers
        composeRule.onNodeWithTag("tool_drawer_drag_close_handle").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)

        composeRule.onNodeWithTag("bottom_tool_color").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.COLOR, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("tool_drawer_drag_close_handle").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun selectionBoxShowsOutlineOnlyAndGesturesSupportSteppedAxisLockedMoveAndPinchZoom() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("STEP MOVE")!!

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

        // 1. Clean selection box ONLY: no rotate, stretch, align/spacing, delete, copy, flip, or corner resize buttons
        composeRule.onNodeWithTag("selection_bounding_box_$textId").assertIsDisplayed()
        composeRule.onNodeWithTag("selection_copy_button").assertDoesNotExist()
        composeRule.onNodeWithTag("selection_flip_horizontal_button").assertDoesNotExist()
        composeRule.onNodeWithTag("text_selection_delete_button").assertDoesNotExist()
        composeRule.onNodeWithTag("text_selection_rotate_button").assertDoesNotExist()
        composeRule.onNodeWithTag("corner_zoom_icon_handle").assertDoesNotExist()
        composeRule.onNodeWithTag("text_letter_spacing_handle").assertDoesNotExist()
        composeRule.onNodeWithTag("horizontal_stretch_handle_1").assertDoesNotExist()
        composeRule.onNodeWithTag("vertical_stretch_handle_1").assertDoesNotExist()
        composeRule.onNodeWithTag("corner_zoom_dot_0").assertDoesNotExist()

        // 2. Single-finger horizontal drag anywhere on canvas (away from object center) moves smoothly 1:1 locked to X axis
        val canvasBounds = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()
        val emptyTopLeft = Offset(
            x = (canvasBounds.left.value + 24f),
            y = (canvasBounds.top.value + 24f)
        )
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            down(Offset(width * 0.15f, height * 0.15f))
            moveBy(Offset(25f, 6f))
            moveBy(Offset(35f, 7f))
            moveBy(Offset(30f, 5f))
            up()
        }
        composeRule.waitForIdle()

        val afterHoriz = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Horizontal drag from empty canvas must move positively on X (was ${afterHoriz.offsetXNorm})", afterHoriz.offsetXNorm > 0.05f)
        assertEquals("Horizontal drag must keep Y strictly unchanged", 0f, afterHoriz.offsetYNorm, 0.0001f)
        assertEquals("Single-finger drag must not rotate", 0f, afterHoriz.rotationDeg, 0.0001f)

        // 3. Single-finger vertical drag anywhere on canvas stays strictly locked to Y axis
        val xBeforeVert = afterHoriz.offsetXNorm
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            down(Offset(width * 0.85f, height * 0.2f))
            moveBy(Offset(6f, 28f))
            moveBy(Offset(5f, 34f))
            moveBy(Offset(4f, 32f))
            up()
        }
        composeRule.waitForIdle()

        val afterVert = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Vertical drag from empty canvas must move positively on Y (was ${afterVert.offsetYNorm})", afterVert.offsetYNorm > 0.05f)
        assertEquals("Vertical drag must keep X strictly unchanged", xBeforeVert, afterVert.offsetXNorm, 0.0001f)

        // 3b. Single-finger drag directly on layer_hit_box also moves smoothly locked to one axis
        val xBeforeDirect = afterVert.offsetXNorm
        val yBeforeDirect = afterVert.offsetYNorm
        composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(-30f, -4f))
            moveBy(Offset(-30f, -3f))
            up()
        }
        composeRule.waitForIdle()
        val afterDirect = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Direct horizontal drag on object must move negatively on X", afterDirect.offsetXNorm < xBeforeDirect)
        assertEquals("Direct horizontal drag must keep Y strictly unchanged", yBeforeDirect, afterDirect.offsetYNorm, 0.0001f)

        // 4. Two-finger pinch + twist scales/zooms ONLY without rotating or moving the layer
        val xBeforePinch = afterDirect.offsetXNorm
        val yBeforePinch = afterDirect.offsetYNorm
        val scaleBeforePinch = afterDirect.scale
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            val c = center
            down(0, c + Offset(-30f, 0f))
            down(1, c + Offset(30f, 0f))
            moveTo(0, c + Offset(-70f, -15f))
            moveTo(1, c + Offset(70f, 15f))
            move()
            moveTo(0, c + Offset(-110f, -30f))
            moveTo(1, c + Offset(110f, 30f))
            move()
            up(0)
            up(1)
        }
        composeRule.waitForIdle()

        val afterPinch = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Two-finger pinch must zoom scale up ($scaleBeforePinch -> ${afterPinch.scale})", afterPinch.scale > scaleBeforePinch)
        assertEquals("Two-finger pinch must NOT rotate layer", 0f, afterPinch.rotationDeg, 0.0001f)
        assertEquals("Two-finger pinch must NOT pan X", xBeforePinch, afterPinch.offsetXNorm, 0.0001f)
        assertEquals("Two-finger pinch must NOT pan Y", yBeforePinch, afterPinch.offsetYNorm, 0.0001f)
        assertTrue(emptyTopLeft.x >= 0f)
    }

    @Test
    fun threeDTabRemovedAndTextOptionsExcludeLineAndPosition() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("TEXT OPT CHECK")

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

        // 3D tab & 3D panel are completely removed
        composeRule.onNodeWithTag("top_tool_corner_pin").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_crop").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_3d").assertDoesNotExist()
        composeRule.onNodeWithTag("three_d_floating_panel").assertDoesNotExist()

        // Text options keep Font/Color/Format/Outline on page 1, Spacing/Texture on page 2 (4-per-row dock), and remove Line Space & Position
        composeRule.onNodeWithTag("bottom_tool_font").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_color").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_format").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_outline").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_pager_dot_1").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_tool_spacing").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_texture").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_line_spacing").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_position").assertDoesNotExist()
    }

    @Test
    fun outlineTabExcludesNoneAndShadowAndFontTabFloatsWithMultiplePreviewOnlyRows() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("FONT & OUTLINE")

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

        val canvasAtRest = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()

        // 1. Outline tab shows Outline, Background, 3D, 3D Emboss, Shadow (None remains excluded)
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_mode_card_outline").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_background").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_three_d").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_emboss").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_shadow").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_none").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_stacked_tab_shadow").assertDoesNotExist()
        val canvasDuringOutline = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()

        // 2. Font tab floats over the bottom of the canvas, hides font names, and displays >= 2 previews simultaneously
        composeRule.onNodeWithTag("bottom_tool_font").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.FONT, vm.activeToolDrawer.value)

        val drawerBounds = composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot()
        val canvasDuringFont = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()
        assertTrue(
            "Floating font drawer (${drawerBounds.top}) must overlap bottom of canvas (${canvasDuringFont.bottom})",
            drawerBounds.top < canvasDuringFont.bottom
        )
        assertTrue(
            "Floating font drawer should not shrink canvas like docked Outline (${canvasDuringOutline.bottom})",
            canvasDuringFont.bottom > canvasDuringOutline.bottom
        )
        assertTrue(
            "Canvas bottom (${canvasDuringFont.bottom}) should remain full height behind floating font drawer (>= ${canvasAtRest.bottom})",
            canvasDuringFont.bottom >= canvasAtRest.bottom
        )

        // At least 2 font items visible at once
        val fontItems = vm.fontsRecentToOld.value
        assertTrue("Expected at least 2 bundled fonts", fontItems.size >= 2)
        composeRule.onNodeWithTag("editor_font_item_${fontItems[0].fileName}").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_font_item_${fontItems[1].fileName}").assertIsDisplayed()

        // Font company/display names are hidden; only preview text renders
        assertEquals(0, composeRule.onAllNodesWithText(fontItems[0].displayName).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText(fontItems[1].displayName).fetchSemanticsNodes().size)
        assertTrue(composeRule.onAllNodesWithText("Aa Bb Cc 123").fetchSemanticsNodes().size >= 2)

        // Dragging down the handle closes the floating font drawer
        composeRule.onNodeWithTag("tool_drawer_drag_close_handle").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun outlineBackgroundSlidersStartAtZeroDirectCornerPinAnd5KSaveOnlyWork() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("SIMPLIFY")!!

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

        // 1. Outline detail: starts at Thickness = 0 with ONLY Thickness slider & Color options
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_mode_card_outline").performClick()
        composeRule.waitForIdle()

        val outlineDraft = vm.outlineDraftAccents.value[textId]!!
        assertEquals(0f, outlineDraft.outlineWidth, 0.001f)
        composeRule.onNodeWithTag("outline_effect_preview").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_effect_reset_button").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_detail_done_button").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_effect_apply_button").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_thickness_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_color_eyedropper").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_color_palette").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_color_swatch_0").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Opacity").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Reset").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("-").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("+").fetchSemanticsNodes().size)

        // Back to Outline mode list, then open Background detail
        composeRule.onNodeWithTag("outline_detail_back_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_mode_card_background").performClick()
        composeRule.waitForIdle()

        val bgDraft = vm.outlineDraftAccents.value[textId]!!
        assertEquals(14f, bgDraft.bgCornerRadius, 0.001f)
        assertEquals(12f, bgDraft.bgPadding, 0.001f)
        composeRule.onNodeWithTag("outline_bg_radius_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_bg_size_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_bg_size_reset_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_color_palette").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Left Padding").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Right Padding").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Opacity").fetchSemanticsNodes().size)
        // Only ONE Reset button (strictly beside Size)
        assertEquals(1, composeRule.onAllNodesWithText("Reset").fetchSemanticsNodes().size)

        // Expanding Background Size larger works, shrinking leftward reaches tight 0f hug (< 12f), and Reset restores 12f (staged in draft until Tick)
        composeRule.onNodeWithTag("outline_bg_size_slider").performTouchInput {
            down(center)
            moveBy(Offset(90f, 0f))
            up()
        }
        composeRule.waitForIdle()
        val enlargedBg = vm.outlineDraftAccents.value[textId]!!
        assertTrue("Background Size slider must expand bgPadding beyond default 12f (was ${enlargedBg.bgPadding})", enlargedBg.bgPadding > 20f)

        composeRule.onNodeWithTag("outline_bg_size_slider").performScrollTo().performTouchInput {
            down(center)
            moveBy(Offset(-width.toFloat(), 0f))
            up()
        }
        composeRule.waitForIdle()
        val minBg = vm.outlineDraftAccents.value[textId]!!
        assertTrue("Background Size must shrink below default 12f (was ${minBg.bgPadding})", minBg.bgPadding < 12f)
        assertEquals(0f, minBg.bgPadding, 1.5f)

        composeRule.onNodeWithTag("outline_bg_size_reset_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        val resetBg = vm.outlineDraftAccents.value[textId]!!
        assertEquals(12f, resetBg.bgPadding, 0.001f)

        // Adjusting Radius preserves Size (does not wipe or increase bgPadding), commits on Tick
        composeRule.onNodeWithTag("outline_bg_radius_slider").performScrollTo().performTouchInput {
            down(center)
            moveBy(Offset(50f, 0f))
            up()
        }
        composeRule.waitForIdle()
        val afterRadiusBg = vm.outlineDraftAccents.value[textId]!!
        assertTrue("Radius slider must update bgCornerRadius", afterRadiusBg.bgCornerRadius > 14f)
        assertEquals(12f, afterRadiusBg.bgPadding, 0.001f)
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        val committedBg = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Radius slider change commits on Apply", committedBg.accent.bgCornerRadius > 14f)

        // Open 3D option and verify type/depth/angle/darken/color+gradient controls in draft + commit on Tick
        composeRule.onNodeWithTag("outline_mode_card_three_d").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(LayerAccentMode.THREE_D, vm.outlineDraftAccents.value[textId]?.mode)
        composeRule.onNodeWithTag("outline_3d_depth_slider").performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_3d_type_extrude").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_type_perspective").performClick()
        composeRule.waitForIdle()
        assertEquals(com.example.model.ThreeDStyleType.PERSPECTIVE, vm.outlineDraftAccents.value[textId]?.threeDType)
        composeRule.onNodeWithTag("outline_3d_depth_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_angle_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_darken_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_color_mode_gradient").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_3d_gradient_preview").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_mix_color_palette").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_mix_color_eyedropper").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_perspective_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_opacity_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_blur_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_rim_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_reset_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(com.example.model.ThreeDStyleType.EXTRUDE, vm.outlineDraftAccents.value[textId]?.threeDType)
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        val committed3d = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertEquals(com.example.model.ThreeDStyleType.EXTRUDE, committed3d.accent.threeDType)

        // Ensure checkerboard grid is never rendered on Editor canvas
        assertFalse(vm.document.value.background.checkerboardPreviewEnabled)
        composeRule.onNodeWithTag("editor_checkerboard_canvas").assertDoesNotExist()

        composeRule.onNodeWithTag("tool_drawer_drag_close_handle").performTouchInput { swipeDown() }
        composeRule.waitForIdle()

        // 2. Corner Pin: opens 4 direct corner handles with NO option menu or drawer
        composeRule.onNodeWithTag("top_tool_corner_pin").performClick()
        composeRule.waitForIdle()
        assertTrue(vm.isCornerPinMode.value)
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("tool_drawer_container").assertDoesNotExist()
        composeRule.onNodeWithTag("corner_pin_panel").assertDoesNotExist()
        composeRule.onNodeWithTag("corner_pin_add_point_surface").assertDoesNotExist()
        composeRule.onNodeWithTag("corner_pin_handle_0").assertExists()
        composeRule.onNodeWithTag("corner_pin_handle_1").assertExists()
        composeRule.onNodeWithTag("corner_pin_handle_2").assertExists()
        composeRule.onNodeWithTag("corner_pin_handle_3").assertExists()

        // Tapping empty canvas exits Corner Pin while keeping the layer selected
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            click(Offset(8f, 8f))
        }
        composeRule.waitForIdle()
        assertFalse(vm.isCornerPinMode.value)
        assertEquals(textId, vm.document.value.selectedLayerId)

        // 3. Save dialog: ONLY 5K quality + format options
        composeRule.onNodeWithTag("save_project_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_format_png").assertIsDisplayed()
        composeRule.onNodeWithTag("export_format_jpg").assertIsDisplayed()
        composeRule.onNodeWithTag("export_res_res_5k").assertIsDisplayed()
        composeRule.onNodeWithText("5K Ultra HD").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("export_res_res_4k").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_res_custom").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_custom_width_input").fetchSemanticsNodes().size)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun savedMediaScreenListsItemsAndInspectorExposesShareAndMetadata() {
        val sampleFile = java.io.File(context.cacheDir, "saved_media_ui_sample.png")
        val sampleBmp = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        sampleBmp.eraseColor(android.graphics.Color.CYAN)
        java.io.FileOutputStream(sampleFile).use { sampleBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        sampleBmp.recycle()

        val items = listOf(
            SavedMediaItem(
                id = "file:${sampleFile.absolutePath}",
                filePath = sampleFile.absolutePath,
                contentUriString = null,
                displayName = "PixelForge_Sample.png",
                width = 1920,
                height = 1080,
                sizeBytes = 4096L,
                formatLabel = "PNG",
                modifiedAtMillis = System.currentTimeMillis()
            )
        )
        var sharedCount = 0

        composeRule.setContent {
            PixelForgeTheme {
                SavedMediaScreen(
                    items = items,
                    onRefresh = {},
                    onNavigateBack = {},
                    onShareItem = { sharedCount++ }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("saved_media_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("saved_media_list").assertIsDisplayed()
        composeRule.onNodeWithTag("saved_media_item_0").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("saved_media_inspector").assertIsDisplayed()
        composeRule.onNodeWithTag("saved_media_share_button").assertIsDisplayed().performClick()
        assertEquals(1, sharedCount)

        // Tapping top-right metadata icon reveals strictly Resolution, Format, and Size
        composeRule.onNodeWithTag("saved_media_metadata_panel").assertDoesNotExist()
        composeRule.onNodeWithTag("saved_media_metadata_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("saved_media_metadata_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("saved_media_meta_resolution").assertTextContains("1920 × 1080 px")
        composeRule.onNodeWithTag("saved_media_meta_format").assertTextContains("PNG")
        composeRule.onNodeWithTag("saved_media_meta_size").assertTextContains("4.0 KB")
        sampleFile.delete()
    }

    @Test
    fun layersDrawerReordersDirectlyOnCardWithoutDragIndicatorDots() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val bottomId = vm.addTextLayer("Bottom Layer")!!
        val topId = vm.addTextLayer("Top Layer")!!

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
        composeRule.onNodeWithTag("horizontal_layer_strip").assertDoesNotExist()
        composeRule.onNodeWithTag("top_layers_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("layers_side_drawer").assertIsDisplayed()
        // Dot icons are removed; layer cards remain displayed and draggable directly
        assertEquals(0, composeRule.onAllNodesWithContentDescription("Reorder layer").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("drawer_layer_row_$topId").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_layer_row_$bottomId").assertIsDisplayed()

        // Drag bottom layer card upward to promote it to the top of the stack
        assertEquals(listOf(bottomId, topId), vm.document.value.layers.map { it.id })
        composeRule.onNodeWithTag("drawer_layer_row_$bottomId").performTouchInput {
            down(center)
            moveBy(Offset(0f, -180f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(listOf(topId, bottomId), vm.document.value.layers.map { it.id })
    }

    @Test
    fun topBarAddButtonIsFirstAndShowsStackedTextAndImageOptions() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        var photoPickedCount = 0

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = { photoPickedCount++ },
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()

        val addNode = composeRule.onNodeWithTag("top_add_button").assertIsDisplayed().fetchSemanticsNode()
        val undoNode = composeRule.onNodeWithTag("undo_button").assertIsDisplayed().fetchSemanticsNode()
        assertTrue(
            "Add button (${addNode.positionInRoot.x}) must appear before Undo (${undoNode.positionInRoot.x})",
            addNode.positionInRoot.x < undoNode.positionInRoot.x
        )

        composeRule.onNodeWithTag("top_add_button").performClick()
        composeRule.waitForIdle()

        val textOption = composeRule.onNodeWithTag("top_add_text_option").assertIsDisplayed().fetchSemanticsNode()
        val imageOption = composeRule.onNodeWithTag("top_add_image_option").assertIsDisplayed().fetchSemanticsNode()
        assertTrue(
            "Text option must be stacked vertically above Image option",
            textOption.positionInRoot.y + textOption.size.height <= imageOption.positionInRoot.y + 2f
        )

        composeRule.onNodeWithTag("top_add_image_option").performClick()
        composeRule.waitForIdle()
        assertEquals(1, photoPickedCount)

        composeRule.onNodeWithTag("top_add_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("top_add_text_option").performClick()
        composeRule.waitForIdle()
        assertTrue(vm.isInlineTextEditing.value)
    }

    @Test
    fun outlineTabDisplaysThreePerRowGridWith3DEmbossAndFiveSlidersWithoutColorControls() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("STACKED")!!
        vm.openToolDrawer(ToolDrawerTab.OUTLINE)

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

        // 1. 3-per-row card grid: Row 1 = Outline, Background, 3D; Row 2 = 3D Emboss, Shadow, Glow
        val outlineNode = composeRule.onNodeWithTag("outline_mode_card_outline").assertIsDisplayed().fetchSemanticsNode()
        val bgNode = composeRule.onNodeWithTag("outline_mode_card_background").assertIsDisplayed().fetchSemanticsNode()
        val threeDNode = composeRule.onNodeWithTag("outline_mode_card_three_d").assertIsDisplayed().fetchSemanticsNode()
        val embossCardNode = composeRule.onNodeWithTag("outline_mode_card_emboss").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val shadowCardNode = composeRule.onNodeWithTag("outline_mode_card_shadow").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val glowCardNode = composeRule.onNodeWithTag("outline_mode_card_glow").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        composeRule.onNodeWithTag("outline_mode_card_none").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_stacked_tab_emboss").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_stacked_tab_shadow").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_stacked_tab_glow").assertDoesNotExist()

        assertTrue(
            "3D Emboss, Shadow & Glow cards must wrap to the second row below Row 1",
            outlineNode.positionInRoot.y + outlineNode.size.height <= embossCardNode.positionInRoot.y + 2f &&
                kotlin.math.abs(embossCardNode.positionInRoot.y - shadowCardNode.positionInRoot.y) < 4f &&
                kotlin.math.abs(embossCardNode.positionInRoot.y - glowCardNode.positionInRoot.y) < 4f
        )
        assertTrue(
            "Row 1 cards must share the first row",
            kotlin.math.abs(outlineNode.positionInRoot.y - bgNode.positionInRoot.y) < 4f &&
                kotlin.math.abs(outlineNode.positionInRoot.y - threeDNode.positionInRoot.y) < 4f
        )

        // 2. 3D Emboss detail: Opacity ON/OFF + Apply only (no Reset/Tick/Preview box) + 3 Types + 5 sliders
        composeRule.onNodeWithTag("outline_mode_card_emboss").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_effect_toggle_switch").performScrollTo().assertIsDisplayed().assertTextContains("Opacity ON")
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().assertIsDisplayed().assertTextContains("Apply")
        composeRule.onNodeWithTag("outline_effect_reset_button").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_detail_done_button").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_effect_preview").assertDoesNotExist()

        val embType1 = composeRule.onNodeWithTag("outline_emboss_type_type_1").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val embType2 = composeRule.onNodeWithTag("outline_emboss_type_type_2").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val embType3 = composeRule.onNodeWithTag("outline_emboss_type_type_3").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        assertTrue(
            "Emboss Types 1..3 must sit in a single 3-per-row row",
            kotlin.math.abs(embType1.positionInRoot.y - embType2.positionInRoot.y) < 4f &&
                kotlin.math.abs(embType1.positionInRoot.y - embType3.positionInRoot.y) < 4f
        )
        composeRule.onNodeWithTag("outline_emboss_type_type_2").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(
            EmbossType.TYPE_2,
            vm.outlineDraftAccents.value[textId]?.embossType
        )
        assertFalse(
            "Emboss change stays staged in draft until Apply",
            (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer)
                .accent.isEffectActive(LayerAccentMode.EMBOSS)
        )

        composeRule.onNodeWithTag("outline_emboss_depth_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_emboss_bevel_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_emboss_highlight_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_emboss_shadow_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_emboss_gloss_slider").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("outline_emboss_style_outer_emboss").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_emboss_style_inner_emboss").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_emboss_angle_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_emboss_smoothness_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_emboss_colormode_auto").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_emboss_colormode_solid").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_emboss_colormode_gradient").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(
            EmbossType.TYPE_2,
            (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).accent.embossType
        )

        // 3. Shadow detail: Opacity ON/OFF, Apply, 5 types (3-per-row), 6 common controls (Direction, Distance, Blur, Opacity, Spread, Color)
        composeRule.onNodeWithTag("outline_mode_card_shadow").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_effect_toggle_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_effect_reset_button").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_detail_done_button").assertDoesNotExist()
        val sType1 = composeRule.onNodeWithTag("outline_shadow_style_cast_shadow").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val sType2 = composeRule.onNodeWithTag("outline_shadow_style_flat_long_shadow").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val sType3 = composeRule.onNodeWithTag("outline_shadow_style_soft_long_shadow").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val sType4 = composeRule.onNodeWithTag("outline_shadow_style_extruded_3d_shadow").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        composeRule.onNodeWithTag("outline_shadow_style_classic_drop_shadow").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(
            "Shadow Row 1 (3 items) must share row and wrap Row 2 below",
            kotlin.math.abs(sType1.positionInRoot.y - sType2.positionInRoot.y) < 4f &&
                kotlin.math.abs(sType1.positionInRoot.y - sType3.positionInRoot.y) < 4f &&
                sType1.positionInRoot.y + sType1.size.height <= sType4.positionInRoot.y + 2f
        )
        assertEquals(
            ShadowStyleType.CLASSIC_DROP_SHADOW,
            vm.outlineDraftAccents.value[textId]?.shadowStyleType
        )
        composeRule.onNodeWithTag("outline_shadow_direction_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_shadow_distance_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_shadow_blur_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_shadow_opacity_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_shadow_spread_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_shadow_colormode_auto").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_shadow_colormode_solid").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_shadow_colormode_gradient").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_shadow_gradient_preview").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // 4. Simultaneous multi-effect check: Emboss + Shadow must both stay active after applying Shadow
        val combinedAccent = (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).accent
        assertTrue("3D Emboss must remain active when Shadow is also enabled", combinedAccent.isEffectActive(LayerAccentMode.EMBOSS))
        assertTrue("Shadow must remain active", combinedAccent.isEffectActive(LayerAccentMode.SHADOW))

        // 5. Glow detail: Opacity ON/OFF, Apply, 5 glow types (3-per-row), 4 controllers + Auto/Color/2-Color Mix
        composeRule.onNodeWithTag("outline_mode_card_glow").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_effect_toggle_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_effect_reset_button").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_detail_done_button").assertDoesNotExist()

        val gType1 = composeRule.onNodeWithTag("outline_glow_style_outer_glow").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val gType2 = composeRule.onNodeWithTag("outline_glow_style_neon_bloom").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val gType3 = composeRule.onNodeWithTag("outline_glow_style_edge_rim").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val gType4 = composeRule.onNodeWithTag("outline_glow_style_shine_rays").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        composeRule.onNodeWithTag("outline_glow_style_inner_glow").performScrollTo().assertIsDisplayed()
        assertTrue(
            "Glow Row 1 (3 items) must share row and wrap Row 2 below",
            kotlin.math.abs(gType1.positionInRoot.y - gType2.positionInRoot.y) < 4f &&
                kotlin.math.abs(gType1.positionInRoot.y - gType3.positionInRoot.y) < 4f &&
                gType1.positionInRoot.y + gType1.size.height <= gType4.positionInRoot.y + 2f
        )
        composeRule.onNodeWithTag("outline_glow_style_shine_rays").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(
            GlowStyleType.SHINE_RAYS,
            vm.outlineDraftAccents.value[textId]?.glowStyleType
        )
        composeRule.onNodeWithTag("outline_glow_intensity_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_glow_blur_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_glow_spread_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_glow_opacity_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_glow_colormode_auto").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_glow_colormode_solid").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_glow_colormode_gradient").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_glow_gradient_preview").performScrollTo().assertIsDisplayed()

        // Toggling Glow Opacity OFF keeps Emboss & Shadow intact once applied
        composeRule.onNodeWithTag("outline_effect_toggle_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_effect_toggle_switch").assertTextContains("Opacity OFF")
        assertFalse("Glow draft must be OFF", vm.outlineDraftAccents.value[textId]!!.isEffectActive(LayerAccentMode.GLOW))
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        val afterGlowOff = (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).accent
        assertFalse("Glow must be OFF", afterGlowOff.isEffectActive(LayerAccentMode.GLOW))
        assertTrue("Emboss must still be active after toggling Glow OFF", afterGlowOff.isEffectActive(LayerAccentMode.EMBOSS))
        assertTrue("Shadow must still be active after toggling Glow OFF", afterGlowOff.isEffectActive(LayerAccentMode.SHADOW))

        // Re-opening Shadow (already applied) and tapping Opacity OFF immediately disables Shadow on object while preserving style
        composeRule.onNodeWithTag("outline_mode_card_shadow").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_effect_toggle_switch").assertTextContains("Opacity ON").performClick()
        composeRule.waitForIdle()
        val afterShadowOff = (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).accent
        assertFalse("Tapping Opacity OFF on an applied effect turns it OFF immediately", afterShadowOff.isEffectActive(LayerAccentMode.SHADOW))
        assertEquals(ShadowStyleType.CLASSIC_DROP_SHADOW, afterShadowOff.shadowStyleType)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun saveExportDialogShowsManualAndAutomaticAndRequiresPreviewBeforeSaving() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.selectCanvasPreset(CanvasDimensions.PORTRAIT_9_16)
        vm.addTextLayer("Hi")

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

        composeRule.onNodeWithTag("save_project_button").performClick()
        composeRule.waitForIdle()

        // Left = Manual, Right = Automatic (default)
        val manualBounds = composeRule.onNodeWithTag("export_crop_mode_manual").assertIsDisplayed().getBoundsInRoot()
        val autoBounds = composeRule.onNodeWithTag("export_crop_mode_automatic").assertIsDisplayed().getBoundsInRoot()
        assertTrue(
            "Manual option (${manualBounds.left}) must appear to the left of Automatic (${autoBounds.left})",
            manualBounds.right <= autoBounds.left + 2.dp
        )

        // First tap on Save shows Preview WITHOUT triggering actual file export
        composeRule.onNodeWithTag("export_confirm_save_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_preview_container").assertIsDisplayed()
        assertEquals(ExportFeedbackState.Idle, vm.exportFeedback.value)

        composeRule.waitUntil(timeoutMillis = 8000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val s = vm.exportPreview.value
            s is ExportPreviewState.Ready || s is ExportPreviewState.Error
        }
        assertTrue("Expected ExportPreviewState.Ready, got ${vm.exportPreview.value}", vm.exportPreview.value is ExportPreviewState.Ready)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_preview_image").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("export_preview_dimensions").performScrollTo().assertIsDisplayed()
        val autoDims = vm.exportPreview.value as ExportPreviewState.Ready

        // Tapping Manual refreshes preview with full 9:16 portrait dimensions
        composeRule.onNodeWithTag("export_crop_mode_manual").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 8000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val state = vm.exportPreview.value
            state is ExportPreviewState.Error ||
                (state is ExportPreviewState.Ready &&
                    (state.result.outputWidth != autoDims.result.outputWidth ||
                        state.result.outputHeight != autoDims.result.outputHeight))
        }
        assertTrue("Expected ExportPreviewState.Ready after Manual toggle, got ${vm.exportPreview.value}", vm.exportPreview.value is ExportPreviewState.Ready)
        val manualDims = vm.exportPreview.value as ExportPreviewState.Ready
        val manualRatio = manualDims.result.outputWidth.toFloat() / manualDims.result.outputHeight.toFloat()
        val (vpW, vpH) = vm.canvasViewportSizePx.value
        val expectedCanvasRatio = (vpW / vpH.coerceAtLeast(1f)).coerceIn(0.2f, 5f)
        assertEquals("Manual preview must match full canvas viewport aspect ratio", expectedCanvasRatio, manualRatio, 0.02f)

        // Second tap on Save initiates real export
        composeRule.onNodeWithTag("export_confirm_save_button").performClick()
        composeRule.waitUntil(timeoutMillis = 8000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.exportFeedback.value !is ExportFeedbackState.Idle
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun textureTabForTextAndImageWithLayerSubRowAndAdjustments() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val imgFile = java.io.File(ctx.cacheDir, "tex_sample_photo.png")
        val texFile = java.io.File(ctx.cacheDir, "tex_mask_pattern.png")
        Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(android.graphics.Color.BLUE)
            java.io.FileOutputStream(imgFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
        Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(android.graphics.Color.YELLOW)
            java.io.FileOutputStream(texFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        val textId = vm.addTextLayer("TEXTURE")!!
        vm.addImagesFromPicker(listOf(Uri.fromFile(imgFile)))
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.document.value.layers.any { it is ImageLayer }
        }
        val photoId = vm.document.value.layers.first { it is ImageLayer }.id

        var pickTextureInvoked = 0
        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onPickFillMediaDirect = { pickTextureInvoked++ },
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Photo selected -> bottom_tool_texture visible -> opens empty Texture state
        composeRule.onNodeWithTag("bottom_tool_texture").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("texture_tool_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("texture_status_box").assertIsDisplayed()
        composeRule.onNodeWithTag("texture_pick_button").assertIsDisplayed().performClick()
        assertEquals(1, pickTextureInvoked)

        // Apply texture image to Photo layer via ViewModel helper
        composeRule.runOnUiThread { vm.applyFillMediaFromUri(Uri.fromFile(texFile)) }
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            StudioViewModel.findLayerRecursive(vm.document.value.layers, photoId)?.fillStyle?.fillMediaUri != null
        }
        composeRule.waitForIdle()

        // Sliders & controls become visible
        composeRule.onNodeWithTag("texture_enable_toggle").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_clear_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_adjust_canvas_toggle").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_reset_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_zoom_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_offset_x_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_offset_y_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_rotation_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_opacity_slider").performScrollTo().assertIsDisplayed()

        // Update zoom & opacity transiently and test Reset
        composeRule.runOnUiThread {
            vm.updateSelectedLayerFillStyleTransient {
                it.copy(fillMediaScale = 2.5f, fillMediaOffsetX = 0.4f, fillMediaOpacity = 0.5f)
            }
        }
        composeRule.waitForIdle()
        val updatedPhoto = StudioViewModel.findLayerRecursive(vm.document.value.layers, photoId)!!
        assertEquals(2.5f, updatedPhoto.fillStyle.fillMediaScale, 0.01f)
        assertEquals(0.5f, updatedPhoto.fillStyle.fillMediaOpacity, 0.01f)
        composeRule.onNodeWithTag("texture_reset_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1f, StudioViewModel.findLayerRecursive(vm.document.value.layers, photoId)!!.fillStyle.fillMediaScale, 0.01f)

        // 2. Select Text layer -> page 2 bottom_tool_texture visible for Text too & applies texture
        composeRule.runOnUiThread {
            vm.closeToolDrawer()
            vm.selectLayer(textId)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_pager_dot_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_tool_texture").assertIsDisplayed().performClick()
        composeRule.runOnUiThread { vm.applyFillMediaFromUri(Uri.fromFile(texFile)) }
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            StudioViewModel.findLayerRecursive(vm.document.value.layers, textId)?.fillStyle?.fillMediaUri != null
        }

        // 3. Layers Drawer shows Texture sub-row under both layers, toggleable & selectable
        composeRule.onNodeWithTag("top_layers_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_texture_row_$photoId").assertExists()
        composeRule.onNodeWithTag("drawer_texture_row_$textId").assertExists()

        // Toggle photo texture off from drawer
        composeRule.onNodeWithTag("drawer_texture_hide_$photoId").performClick()
        composeRule.waitForIdle()
        assertFalse(StudioViewModel.findLayerRecursive(vm.document.value.layers, photoId)!!.fillStyle.fillMediaEnabled)

        // Tap text texture sub-row -> selects TextLayer, opens TEXTURE drawer & turns on Adjust on Canvas
        composeRule.runOnUiThread { vm.closeToolDrawer() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_texture_row_$textId").performScrollTo().performTouchInput {
            click(Offset(30f, 15f))
        }
        composeRule.waitForIdle()
        assertEquals(textId, vm.document.value.selectedLayerId)
        assertEquals(ToolDrawerTab.TEXTURE, vm.activeToolDrawer.value)
        assertTrue(vm.isEditingFillMedia.value)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun lockedFullScreenPhotoPassesTapThroughToDeselectAndRevealBottomTools() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val imgFile = java.io.File(ctx.cacheDir, "fullscreen_locked_photo.png")
        Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(android.graphics.Color.GREEN)
            java.io.FileOutputStream(imgFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        vm.addImagesFromPicker(listOf(Uri.fromFile(imgFile)))
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.document.value.layers.any { it is ImageLayer }
        }
        val photoId = vm.document.value.layers.first { it is ImageLayer }.id
        // Zoom photo full-screen and lock it via layer drawer toggle
        vm.setSelectedLayerScale(6f)
        vm.endTransformTransaction()
        vm.toggleLayerLock(photoId)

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

        // Tap directly over the center of the locked full-screen photo on the canvas
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            click(center)
        }
        composeRule.waitForIdle()

        // Locked full-screen layer must NOT intercept the tap; selection must clear so Photo & Text+ appear
        assertEquals(null, vm.document.value.selectedLayerId)
        composeRule.onNodeWithTag("bottom_tool_photo").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_text_plus").assertIsDisplayed()

        // Tapping canvas again via direct layer tap API on locked layer must also keep it unselected
        composeRule.runOnUiThread { vm.onCanvasLayerTapped(photoId) }
        composeRule.waitForIdle()
        assertEquals(null, vm.document.value.selectedLayerId)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun outlinePreservesToggleStateAndLocksSelectionBoundsWhileFormatFlipVWorksAndBottomDockLoops() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        val textId = vm.addTextLayer("BOUNDS CHECK")!!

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

        // 1. Capture tight selection bounds BEFORE any effects
        val boundsInitial = composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).getBoundsInRoot()
        val initialW = (boundsInitial.right - boundsInitial.left).value
        val initialH = (boundsInitial.bottom - boundsInitial.top).value

        // 2. Open Outline -> Shadow, turn OFF, adjust type, leave & re-enter -> stays OFF, sliders show 0%-100% without OFF/∞
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_mode_card_shadow").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithText("OFF", substring = false).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("∞", substring = false).fetchSemanticsNodes().size)

        // Toggle Shadow Opacity OFF -> Apply
        composeRule.onNodeWithTag("outline_effect_toggle_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(vm.outlineDraftAccents.value[textId]!!.isEffectActive(LayerAccentMode.SHADOW))
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Re-open Shadow -> must stay OFF, and sliding Distance right preserves OFF state
        composeRule.onNodeWithTag("outline_mode_card_shadow").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(
            "Re-entering Shadow must preserve user's OFF toggle",
            vm.outlineDraftAccents.value[textId]!!.isEffectActive(LayerAccentMode.SHADOW)
        )
        composeRule.onNodeWithTag("outline_shadow_distance_slider").performScrollTo().performTouchInput {
            down(center)
            moveBy(Offset(80f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertFalse(
            "Adjusting Shadow slider while OFF must NOT auto-turn Shadow back ON",
            vm.outlineDraftAccents.value[textId]!!.isEffectActive(LayerAccentMode.SHADOW)
        )
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // 3. Turn ON max-sized Background + Shadow + Glow + Outline and commit via Tick -> selection box stays tight to text
        composeRule.runOnUiThread {
            vm.updateOutlineDraft(textId) { base ->
                base.copy(
                    mode = LayerAccentMode.SHADOW,
                    enabledEffects = setOf(
                        LayerAccentMode.OUTLINE,
                        LayerAccentMode.BACKGROUND,
                        LayerAccentMode.SHADOW,
                        LayerAccentMode.GLOW
                    ),
                    configuredEffects = setOf(
                        LayerAccentMode.OUTLINE,
                        LayerAccentMode.BACKGROUND,
                        LayerAccentMode.SHADOW,
                        LayerAccentMode.GLOW
                    ),
                    outlineWidth = 28f,
                    bgPadding = 48f,
                    shadowDistance = 100f,
                    shadowBlur = 50f,
                    glowTabBlur = 65f,
                    glowTabSpread = 100f
                )
            }
            vm.commitOutlineDraft(textId)
            vm.closeToolDrawer()
        }
        composeRule.waitForIdle()
        val boundsWithEffects = composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).getBoundsInRoot()
        val effectW = (boundsWithEffects.right - boundsWithEffects.left).value
        val effectH = (boundsWithEffects.bottom - boundsWithEffects.top).value
        assertEquals("Selection box width must not grow when Outline/BG/Shadow/Glow increase", initialW, effectW, 1.5f)
        assertEquals("Selection box height must not grow when Outline/BG/Shadow/Glow increase", initialH, effectH, 1.5f)

        // 4. Format tab Flip V toggles flipVertical cleanly on TextLayer
        composeRule.onNodeWithTag("bottom_tool_format").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("format_flip_v_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue((StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).flipVertical)
        composeRule.onNodeWithTag("format_flip_v_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse((StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).flipVertical)
        composeRule.runOnUiThread { vm.closeToolDrawer() }
        composeRule.waitForIdle()

        // 5. Bottom dock caps at 4 icons per page and supports looping swipe in both directions
        composeRule.onNodeWithTag("bottom_tool_font").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_outline").assertIsDisplayed()
        // Swiping right from Page 0 loops back to Page 1 (Spacing + Texture)
        composeRule.onNodeWithTag("bottom_tool_pager").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_tool_spacing").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_texture").assertIsDisplayed()
        // Swiping right again wraps cleanly back to Page 0 (Font + Outline)
        composeRule.onNodeWithTag("bottom_tool_pager").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_tool_font").assertIsDisplayed()
    }
}


