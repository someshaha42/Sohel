package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.glassSurface
import com.example.websearch.WebImageFormat
import com.example.websearch.WebImageResult
import com.example.websearch.WebSearchEngine
import com.example.websearch.WebSearchSession
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun WebSearchToolPanel(
    sessions: List<WebSearchSession>,
    activeSessionId: String,
    onSelectSession: (String) -> Unit,
    onCreateNewSession: () -> Unit,
    onCloseSession: (String) -> Unit,
    onQueryChange: (sessionId: String, query: String) -> Unit,
    onSelectEngine: (WebSearchEngine) -> Unit,
    onSelectFormat: (WebImageFormat) -> Unit,
    onExecuteSearch: () -> Unit,
    onLoadMore: () -> Unit,
    onScrollChanged: (sessionId: String, index: Int, offset: Int) -> Unit,
    onOpenPreview: (WebImageResult) -> Unit,
    onClosePreview: () -> Unit,
    onDownloadAndImport: () -> Unit,
    onClosePanel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val styleColors = StudioStyleTheme.colors
    val activeSession = sessions.firstOrNull { it.id == activeSessionId } ?: sessions.firstOrNull()
        ?: return
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    var showEngineMenu by remember { mutableStateOf(false) }
    var showFormatMenu by remember { mutableStateOf(false) }

    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .glassSurface(shape = RoundedCornerShape(22.dp), strong = true)
            .testTag("web_search_tool_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Multi-Search Session Tab Bar + Close WEB button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LazyRow(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("web_session_tabs_bar"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(sessions, key = { it.id }) { session ->
                        val isActive = session.id == activeSession.id
                        val chipShape = RoundedCornerShape(999.dp)
                        Row(
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .clip(chipShape)
                                .background(
                                    if (isActive) MinimalistRoyalBlue
                                    else styleColors.glassFillElevated.copy(alpha = 0.72f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isActive) Color.White.copy(alpha = 0.4f) else styleColors.glassBorderSubtle,
                                    shape = chipShape
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .clickable {
                                        focusManager.clearFocus()
                                        onSelectSession(session.id)
                                    }
                                    .padding(
                                        start = 12.dp,
                                        end = if (sessions.size > 1) 6.dp else 12.dp,
                                        top = 6.dp,
                                        bottom = 6.dp
                                    )
                                    .testTag("web_session_tab_${session.indexNumber}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = session.displayTabTitle(),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isActive) Color.White else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                            }
                            if (sessions.size > 1) {
                                Box(
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .size(26.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { onCloseSession(session.id) }
                                        .testTag("web_session_close_${session.indexNumber}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Close ${session.displayTabTitle()}",
                                        tint = if (isActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    item {
                        OutlinedButton(
                            onClick = {
                                focusManager.clearFocus()
                                onCreateNewSession()
                            },
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .testTag("web_new_search_tab_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "New Search",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onClosePanel,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("web_close_panel_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close Web Image Search",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            val preview = activeSession.previewItem
            if (preview != null) {
                // Dedicated Image Preview View
                WebImagePreviewSection(
                    item = preview,
                    isDownloading = activeSession.isDownloadingImport,
                    importError = activeSession.importError,
                    onBack = onClosePreview,
                    onDownloadAndImport = onDownloadAndImport,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else {
                // Prominent Search Box + Search Button at Top
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val capturedSessionId = activeSession.id
                    key(capturedSessionId) {
                        OutlinedTextField(
                            value = activeSession.query,
                            onValueChange = { onQueryChange(capturedSessionId, it) },
                            placeholder = {
                                Text(
                                    text = "Search images (e.g. mountain, logo, car)",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    keyboardController?.hide()
                                    focusManager.clearFocus()
                                    onExecuteSearch()
                                }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("web_search_input")
                        )
                    }

                    Button(
                        onClick = {
                            keyboardController?.hide()
                            onExecuteSearch()
                        },
                        enabled = !activeSession.isLoading,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("web_search_submit_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search Images",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Search", fontWeight = FontWeight.Bold)
                    }
                }

                // Search Engine Selector & Image Format Selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { showEngineMenu = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("web_engine_selector")
                        ) {
                            Text(
                                text = activeSession.engine.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Select Search Engine",
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = showEngineMenu,
                            onDismissRequest = { showEngineMenu = false },
                            modifier = Modifier.testTag("web_engine_dropdown")
                        ) {
                            WebSearchEngine.entries.forEach { engine ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = engine.displayName,
                                            fontWeight = if (engine == activeSession.engine) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    modifier = Modifier.testTag("web_engine_option_${engine.id}"),
                                    onClick = {
                                        showEngineMenu = false
                                        onSelectEngine(engine)
                                    }
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { showFormatMenu = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("web_format_selector")
                        ) {
                            Text(
                                text = activeSession.format.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Select Image Format",
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = showFormatMenu,
                            onDismissRequest = { showFormatMenu = false },
                            modifier = Modifier.testTag("web_format_dropdown")
                        ) {
                            WebImageFormat.entries.forEach { format ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = format.displayName,
                                            fontWeight = if (format == activeSession.format) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    modifier = Modifier.testTag("web_format_option_${format.id}"),
                                    onClick = {
                                        showFormatMenu = false
                                        onSelectFormat(format)
                                    }
                                )
                            }
                        }
                    }
                }

                if (!activeSession.noticeMessage.isNullOrBlank()) {
                    Text(
                        text = activeSession.noticeMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Results Area (Strictly Images Only)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    when {
                        activeSession.isLoading && activeSession.results.isEmpty() -> {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(color = MinimalistRoyalBlue)
                                Text(
                                    text = "Searching ${activeSession.format.shortLabel} images...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        activeSession.errorMessage != null && activeSession.results.isEmpty() -> {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = activeSession.errorMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = StudioCoral
                                )
                                OutlinedButton(
                                    onClick = onExecuteSearch,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text("Retry")
                                }
                            }
                        }

                        activeSession.results.isEmpty() -> {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ImageSearch,
                                    contentDescription = null,
                                    tint = MinimalistRoyalBlue,
                                    modifier = Modifier.size(38.dp)
                                )
                                Text(
                                    text = "Image Search Workspace",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Search PNG, JPG, or WEBP images using Google Images, Microsoft Bing Images, or Yahoo Images and import straight to your canvas.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        else -> {
                            val gridState = remember(activeSession.id) {
                                androidx.compose.foundation.lazy.grid.LazyGridState(
                                    firstVisibleItemIndex = activeSession.scrollIndex,
                                    firstVisibleItemScrollOffset = activeSession.scrollOffset
                                )
                            }
                            LaunchedEffect(activeSession.id, gridState) {
                                snapshotFlow {
                                    gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                                }
                                    .distinctUntilChanged()
                                    .collect { (idx, off) ->
                                        onScrollChanged(activeSession.id, idx, off)
                                    }
                            }

                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 112.dp),
                                state = gridState,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("web_results_grid")
                            ) {
                                itemsIndexed(
                                    items = activeSession.results,
                                    key = { index, item -> "${item.id}_$index" }
                                ) { index, item ->
                                    WebResultThumbnailCard(
                                        item = item,
                                        tag = "web_result_card_$index",
                                        onClick = { onOpenPreview(item) }
                                    )
                                }

                                if (activeSession.hasMore) {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (activeSession.isLoadingMore) {
                                                CircularProgressIndicator(
                                                    color = MinimalistRoyalBlue,
                                                    modifier = Modifier.size(28.dp)
                                                )
                                            } else {
                                                OutlinedButton(
                                                    onClick = onLoadMore,
                                                    shape = RoundedCornerShape(999.dp),
                                                    modifier = Modifier
                                                        .heightIn(min = 48.dp)
                                                        .testTag("web_load_more_button")
                                                ) {
                                                    Text("Load More Images", fontWeight = FontWeight.SemiBold)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WebResultThumbnailCard(
    item: WebImageResult,
    tag: String,
    onClick: () -> Unit
) {
    val styleColors = StudioStyleTheme.colors
    val cardShape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(styleColors.neuRecessed.copy(alpha = 0.55f))
            .border(1.dp, styleColors.glassBorderSubtle, cardShape)
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(Color(0xFF141A2C))
        ) {
            AsyncImage(
                model = item.thumbnailUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (item.formatLabel.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.68f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = item.formatLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioAmber,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            if (item.width > 0 && item.height > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "${item.width}×${item.height}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }
        }
        Text(
            text = item.sourceDomain.ifBlank { item.providerLabel },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun WebImagePreviewSection(
    item: WebImageResult,
    isDownloading: Boolean,
    importError: String?,
    onBack: () -> Unit,
    onDownloadAndImport: () -> Unit,
    modifier: Modifier = Modifier
) {
    val styleColors = StudioStyleTheme.colors
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .testTag("web_image_preview_overlay"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            OutlinedButton(
                onClick = onBack,
                enabled = !isDownloading,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("web_preview_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Back to Results", fontWeight = FontWeight.SemiBold)
            }

            if (item.formatLabel.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(MinimalistRoyalBlue.copy(alpha = 0.2f))
                        .border(1.dp, MinimalistRoyalBlue.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (item.width > 0 && item.height > 0) {
                            "${item.formatLabel} • ${item.width}×${item.height}"
                        } else item.formatLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 140.dp, max = 210.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF101524))
                .border(1.dp, styleColors.glassBorderSubtle, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = item.imageUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 200.dp)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(styleColors.neuRecessed.copy(alpha = 0.5f))
                .border(1.dp, styleColors.glassBorderSubtle, RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = item.title.ifBlank { "Image Preview" },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val attrLine = buildString {
                if (item.attribution.isNotBlank()) append("Source: ${item.attribution}")
                else if (item.sourceDomain.isNotBlank()) append("Source: ${item.sourceDomain}")
                if (item.licenseName.isNotBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append("License: ${item.licenseName}")
                }
            }
            if (attrLine.isNotBlank()) {
                Text(
                    text = attrLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (importError != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(StudioCoral.copy(alpha = 0.16f))
                    .border(1.dp, StudioCoral.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(12.dp)
                    .testTag("web_preview_import_error")
            ) {
                Text(
                    text = importError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Button(
            onClick = onDownloadAndImport,
            enabled = !isDownloading,
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("web_download_import_button")
        ) {
            if (isDownloading) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("DOWNLOADING / IMPORTING...", fontWeight = FontWeight.Bold)
            } else {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("DOWNLOAD / IMPORT", fontWeight = FontWeight.Bold)
            }
        }
    }
}
