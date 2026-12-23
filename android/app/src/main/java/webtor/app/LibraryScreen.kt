package webtor.app

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: UiState,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onOpenFile: (() -> Unit)? = null,
    onPause: (DownloadEntry) -> Unit,
    onResume: (DownloadEntry) -> Unit,
    onPlay: (DownloadEntry, Int?) -> Unit,
    onOpen: (DownloadEntry) -> Unit,
    onDelete: (DownloadEntry) -> Unit,
    onRetry: (DownloadEntry) -> Unit,
    onMessageShown: () -> Unit,
    onPauseBatch: ((Set<String>) -> Unit)? = null,
    onResumeBatch: ((Set<String>) -> Unit)? = null,
    onDeleteBatch: ((Set<String>, Boolean) -> Unit)? = null,
    onHomeLayout: (HomeLayout) -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.RECENT) }
    var selectedKeys by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }

    val inSelectionMode = selectedKeys.isNotEmpty()
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); onMessageShown() }
    }

    // Keep selection valid against disappearing/deleted items
    LaunchedEffect(state.library) {
        val currentKeys = state.library.map { it.key }.toSet()
        if (selectedKeys.any { it !in currentKeys }) {
            selectedKeys = selectedKeys.filter { it in currentKeys }.toSet()
        }
    }

    val colors = MaterialTheme.colorScheme
    val isTv = LocalIsTv.current
    val filterCounts = remember(state.library, query) {
        val searched = state.library.filterLibrary(query)
        LibraryFilter.entries.associateWith { kind -> searched.count { it.matchesFilter(kind) } }
    }
    val visible by produceState(state.library, state.library, sort, filter, query) {
        value = withContext(Dispatchers.Default) {
            state.library.stableLibrarySort(sort).applyFilter(filter).filterLibrary(query)
        }
    }
    val activityLine = libraryActivityLine(state.library)

    CompactDensity {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (inSelectionMode) {
                TopAppBar(
                    title = {
                        Text(
                            stringResource(R.string.library_n_selected, selectedKeys.size),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { selectedKeys = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cd_clear_selection))
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                onPauseBatch?.invoke(selectedKeys)
                                selectedKeys = emptySet()
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.onPrimaryContainer),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(stringResource(R.string.action_pause), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                        TextButton(
                            onClick = {
                                onResumeBatch?.invoke(selectedKeys)
                                selectedKeys = emptySet()
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.onPrimaryContainer),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(stringResource(R.string.action_resume), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                        IconButton(onClick = { showBatchDeleteDialog = true }) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.cd_delete_selected))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = colors.primaryContainer,
                        titleContentColor = colors.onPrimaryContainer,
                        actionIconContentColor = colors.onPrimaryContainer,
                        navigationIconContentColor = colors.onPrimaryContainer,
                    ),
                )
            } else {
                TopAppBar(
                    modifier = if (isTv) Modifier.padding(horizontal = 24.dp, vertical = 8.dp) else Modifier,
                    // Logo + name, like YouTube's header.
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.foundation.Image(
                                androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_foreground),
                                contentDescription = null,
                                // The icon art fills the middle 60%; zoom past the padding.
                                modifier = Modifier.size(if (isTv) 28.dp else 24.dp).scale(1.7f),
                            )
                            Spacer(Modifier.width(if (isTv) 12.dp else 8.dp))
                            Text(
                                stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = if (isTv) 22.sp else 19.sp,
                                    letterSpacing = (-0.6).sp,
                                ),
                            )
                        }
                    },
                    actions = {
                        if (isTv) {
                            FilledTonalButton(
                                onClick = onAdd,
                                enabled = state.engineReady,
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .tvFocusRing(shape = RoundedCornerShape(20.dp)),
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.library_add_download), fontWeight = FontWeight.Bold)
                            }
                        } else {
                            val layout = state.homeLayout
                            IconButton(
                                onClick = {
                                    onHomeLayout(
                                        if (layout == HomeLayout.Big) HomeLayout.Small else HomeLayout.Big,
                                    )
                                },
                                modifier = Modifier.tvFocusRing(shape = CircleShape),
                            ) {
                                if (layout == HomeLayout.Big) {
                                    Icon(
                                        Icons.Filled.ViewAgenda,
                                        contentDescription = stringResource(R.string.library_cd_small_cards),
                                    )
                                } else {
                                    Icon(
                                        Icons.Filled.ViewModule,
                                        contentDescription = stringResource(R.string.library_cd_big_cards),
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = onSettings,
                            modifier = Modifier.tvFocusRing(shape = CircleShape),
                        ) {
                            Icon(
                                Icons.Default.Settings,
                                contentDescription = stringResource(R.string.action_settings),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = colors.onBackground,
                        actionIconContentColor = colors.onBackground,
                    ),
                )
            }
        },
        floatingActionButton = {
            if (!inSelectionMode && !isTv) {
                ExtendedFloatingActionButton(
                    onClick = onAdd,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = {
                        Text(
                            stringResource(R.string.library_add_download),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        )
                    },
                    containerColor = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                )
            }
        },
    ) { padding ->
        val smallLayout = !isTv && state.homeLayout == HomeLayout.Small
        val useGrid = isTv || (isTabletScreen() && !smallLayout)
        if (useGrid) {
            val gridState = rememberLazyGridState()
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = if (isTv) 290.dp else 300.dp),
                state = gridState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = if (isTv) PaddingValues(horizontal = 40.dp, vertical = 16.dp)
                else PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = if (inSelectionMode) 12.dp else 88.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (!state.engineReady || state.restoring) {
                    item(span = { GridItemSpan(maxLineSpan) }) { LibraryNotice(state.statusLine) }
                }
                state.error?.takeIf { !state.addSheetOpen }?.let {
                    item(span = { GridItemSpan(maxLineSpan) }) { LibraryNotice(it, true) }
                }
                state.loadWarning?.let {
                    item(span = { GridItemSpan(maxLineSpan) }) { LibraryNotice(it, true) }
                }
                activityLine?.let { line ->
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            line,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (state.library.size >= 4 || query.isNotEmpty() || filter != LibraryFilter.ALL) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LibraryFilter.entries.forEach { kind ->
                                FilterChip(
                                    selected = filter == kind,
                                    onClick = { filter = kind },
                                    modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(8.dp)),
                                    label = {
                                        Text(
                                            "${kind.displayLabel()} ${filterCounts[kind] ?: 0}",
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
                if (visible.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 64.dp, start = 24.dp, end = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = if (state.library.isEmpty()) stringResource(R.string.library_empty_title) else filter.displayEmptyTitle(),
                                    style = MaterialTheme.typography.headlineSmall,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = if (state.library.isEmpty()) stringResource(R.string.library_empty_body)
                                    else stringResource(R.string.library_filter_empty_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                if (state.library.isEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Button(
                                            onClick = onAdd,
                                            enabled = state.engineReady,
                                            modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp)),
                                        ) { Text(stringResource(R.string.library_add_magnet)) }
                                        if (onOpenFile != null) {
                                            OutlinedButton(
                                                onClick = onOpenFile,
                                                enabled = state.engineReady,
                                                modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp)),
                                            ) { Text(stringResource(R.string.library_open_torrent)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                gridItems(visible, key = { it.key }) { entry ->
                    val isSelected = entry.key in selectedKeys
                    TorrentRow(
                        entry = entry,
                        layout = HomeLayout.Big,
                        isSelected = isSelected,
                        inSelectionMode = inSelectionMode,
                        onToggleSelect = {
                            selectedKeys = if (isSelected) selectedKeys - entry.key else selectedKeys + entry.key
                        },
                        onPause = { onPause(entry) },
                        onResume = { onResume(entry) },
                        onPlay = {
                            val selectedVideos = entry.files.count {
                                it.index in entry.selected && (it.name.isVideoName() || it.path.isVideoName())
                            }
                            onPlay(entry, if (selectedVideos > 1) seriesResumeIndex(entry) else null)
                        },
                        onOpen = {
                            if (inSelectionMode) {
                                selectedKeys = if (isSelected) selectedKeys - entry.key else selectedKeys + entry.key
                            } else {
                                onOpen(entry)
                            }
                        },
                        onDelete = { onDelete(entry) },
                        onRetry = { onRetry(entry) },
                    )
                }
            }
        } else LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(
                start = if (smallLayout) 12.dp else 16.dp,
                end = if (smallLayout) 12.dp else 16.dp,
                top = 8.dp,
                bottom = if (inSelectionMode) 8.dp else 88.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (smallLayout) 6.dp else 10.dp),
        ) {
            if (!state.engineReady || state.restoring) item { LibraryNotice(state.statusLine) }
            state.error?.takeIf { !state.addSheetOpen }?.let { item { LibraryNotice(it, true) } }
            state.loadWarning?.let { item { LibraryNotice(it, true) } }
            activityLine?.let { line ->
                item {
                    Text(
                        line,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // A short list needs no search box or filters.
            if (state.library.size >= 4 || query.isNotEmpty() || filter != LibraryFilter.ALL) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = {
                            Text(
                                stringResource(R.string.library_search_downloads),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        trailingIcon = if (query.isNotEmpty()) ({
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    Icons.Default.Clear,
                                    contentDescription = stringResource(R.string.action_clear_search),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }) else null,
                        shape = RoundedCornerShape(12.dp),
                    )

                    // Filters and Sorting controls
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LibraryFilter.entries.forEach { kind ->
                                FilterChip(
                                    selected = filter == kind,
                                    onClick = { filter = kind },
                                    label = {
                                        Text(
                                            "${kind.displayLabel()} ${filterCounts[kind] ?: 0}",
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    },
                                )
                            }
                        }

                        Spacer(Modifier.width(8.dp))

                        Box {
                            TextButton(onClick = { sortMenuOpen = true }) {
                                Text(
                                    stringResource(R.string.sort_prefix, sort.displayLabel()),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            DropdownMenu(
                                expanded = sortMenuOpen,
                                onDismissRequest = { sortMenuOpen = false },
                            ) {
                                LibrarySort.entries.forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text(s.displayLabel()) },
                                        onClick = {
                                            sort = s
                                            sortMenuOpen = false
                                        },
                                        leadingIcon = if (sort == s) {
                                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        } else null,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Distinct empty states
            if (visible.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 72.dp, start = 16.dp, end = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            when {
                                state.library.isEmpty() -> {
                                    Text(
                                        text = stringResource(R.string.library_empty_title),
                                        style = MaterialTheme.typography.headlineSmall,
                                        textAlign = TextAlign.Center,
                                    )
                                    Text(
                                        text = stringResource(R.string.library_empty_body),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                    if (onOpenFile != null) {
                                        Spacer(Modifier.height(8.dp))
                                        Button(onClick = onAdd, enabled = state.engineReady) { Text(stringResource(R.string.library_paste_link)) }
                                        OutlinedButton(onClick = onOpenFile, enabled = state.engineReady) { Text(stringResource(R.string.library_open_torrent)) }
                                    }
                                }
                                query.isNotBlank() -> {
                                    Text(
                                        text = stringResource(R.string.library_no_match_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        textAlign = TextAlign.Center,
                                    )
                                    Text(
                                        text = stringResource(R.string.library_no_match_body, query),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                                else -> {
                                    Text(
                                        text = filter.displayEmptyTitle(),
                                        style = MaterialTheme.typography.titleMedium,
                                        textAlign = TextAlign.Center,
                                    )
                                    Text(
                                        text = stringResource(R.string.library_filter_empty_body),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            items(visible, key = { it.key }) { entry ->
                val isSelected = entry.key in selectedKeys
                TorrentRow(
                    entry = entry,
                    layout = state.homeLayout,
                    isSelected = isSelected,
                    inSelectionMode = inSelectionMode,
                    onToggleSelect = {
                        selectedKeys = if (isSelected) selectedKeys - entry.key else selectedKeys + entry.key
                    },
                    onPause = { onPause(entry) },
                    onResume = { onResume(entry) },
                    onPlay = {
                        val selectedVideos = entry.files.count {
                            it.index in entry.selected && (it.name.isVideoName() || it.path.isVideoName())
                        }
                        onPlay(entry, if (selectedVideos > 1) seriesResumeIndex(entry) else null)
                    },
                    onOpen = {
                        if (inSelectionMode) {
                            selectedKeys = if (isSelected) selectedKeys - entry.key else selectedKeys + entry.key
                        } else {
                            onOpen(entry)
                        }
                    },
                    onDelete = { onDelete(entry) },
                    onRetry = { onRetry(entry) },
                )
            }
        }
    }

    if (showBatchDeleteDialog && selectedKeys.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteDialog = false },
            title = { Text(stringResource(R.string.library_delete_n_title, selectedKeys.size)) },
            text = { Text(stringResource(R.string.library_delete_n_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val keys = selectedKeys
                        selectedKeys = emptySet()
                        showBatchDeleteDialog = false
                        onDeleteBatch?.invoke(keys, true)
                    },
                ) {
                    Text(stringResource(R.string.action_delete_files), color = colors.error)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showBatchDeleteDialog = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    TextButton(
                        onClick = {
                            val keys = selectedKeys
                            selectedKeys = emptySet()
                            showBatchDeleteDialog = false
                            onDeleteBatch?.invoke(keys, false)
                        },
                    ) {
                        Text(stringResource(R.string.action_keep_files))
                    }
                }
            },
        )
    }
    }
}

@Composable
private fun LibraryNotice(message: String, error: Boolean = false) = Text(
    message,
    color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
    style = MaterialTheme.typography.bodyMedium,
    modifier = Modifier.padding(vertical = 10.dp),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TorrentRow(
    entry: DownloadEntry,
    layout: HomeLayout,
    isSelected: Boolean,
    inSelectionMode: Boolean,
    onToggleSelect: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val busy = entry.controlsBusy()
    val progress by animateFloatAsState(entry.progress, tween(200), label = "downloadProgress")
    // Tap the picture to watch (YouTube style); the rest of the card opens details.
    val selectedVideos = entry.files.filter { it.index in entry.selected && (it.name.isVideoName() || it.path.isVideoName()) }
    val isMultiVideo = selectedVideos.size > 1
    val resumeIndex = if (isMultiVideo) seriesContinueIndex(entry) else null
    val canPlay = entry.canPlay()
    val playIndex = resumeIndex ?: pickPlayIndex(entry)
    val playEnabled = !inSelectionMode && !busy && (canPlay || entry.complete) &&
        (!entry.checking || completedPlayFile(entry, playIndex) != null)
    val watch = when {
        resumeIndex != null -> onPlay
        isMultiVideo -> onOpen
        canPlay -> onPlay
        else -> onOpen
    }
    val hasVideoPreview = entry.files.any { it.index in entry.selected && it.name.isVideoName() }

    ThemedCard(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusRing(shape = MaterialTheme.shapes.medium, scaleOnFocus = 1.02f)
            .combinedClickable(
                onClick = onOpen,
                onLongClick = onToggleSelect,
            ),
        color = if (isSelected) colors.primaryContainer else colors.surfaceContainer,
        border = if (isSelected) BorderStroke(2.dp, colors.outline) else null,
    ) {
        when (layout) {
            HomeLayout.Small -> SmallTorrentRowBody(
                entry = entry,
                busy = busy,
                progress = progress,
                hasVideoPreview = hasVideoPreview,
                playEnabled = playEnabled,
                watch = watch,
                isSelected = isSelected,
                inSelectionMode = inSelectionMode,
                onToggleSelect = onToggleSelect,
                onPause = onPause,
                onResume = onResume,
                onDelete = onDelete,
                onRetry = onRetry,
            )
            HomeLayout.Big -> BigTorrentRowBody(
                entry = entry,
                busy = busy,
                progress = progress,
                hasVideoPreview = hasVideoPreview,
                playEnabled = playEnabled,
                watch = watch,
                isSelected = isSelected,
                inSelectionMode = inSelectionMode,
                onToggleSelect = onToggleSelect,
                onPause = onPause,
                onResume = onResume,
                onDelete = onDelete,
                onRetry = onRetry,
            )
        }
    }
}

@Composable
private fun BigTorrentRowBody(
    entry: DownloadEntry,
    busy: Boolean,
    progress: Float,
    hasVideoPreview: Boolean,
    playEnabled: Boolean,
    watch: () -> Unit,
    isSelected: Boolean,
    inSelectionMode: Boolean,
    onToggleSelect: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
) {
    val isTv = LocalIsTv.current
    Column(
        modifier = Modifier.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // YouTube style: wide picture on top, red watched line along its bottom.
        // On TV the whole card is a single D-pad focus target that opens the detail page.
        if (hasVideoPreview) {
            EpisodeVideoPreview(
                entry = entry,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    .then(if (playEnabled && !isTv) Modifier.clickable(onClick = watch) else Modifier),
                large = true,
            ) {
                val file = entry.resumeFile()
                val watched = file?.takeIf { showsPlaybackBar(it.playbackPositionMs, it.playbackDurationMs) }
                    ?.let { playbackFraction(it.playbackPositionMs, it.playbackDurationMs) }
                watched?.let { fraction ->
                    Box(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp)
                            .clip(RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp))
                            .background(Color.White.copy(alpha = 0.3f)),
                    ) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Color(0xFFE53935)))
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (inSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect() },
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    StatusMark(entry)
                    // Material 3 tonal icon button, pill shaped: dark grey with a white icon.
                    // Hidden on TV so each grid card stays a single D-pad target (Delete lives in Details).
                    if (!inSelectionMode && !isTv) FilledTonalIconButton(
                        onClick = onDelete,
                        enabled = !busy,
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.White.copy(alpha = 0.10f),
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.size(width = 52.dp, height = 40.dp),
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.cd_remove_download), modifier = Modifier.size(22.dp))
                    }
                }
                Text(
                    text = entryTelemetry(entry),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                entry.leftOffCaption()?.let { caption ->
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (!entry.complete && !entry.directPlay) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surface,
            )
        }
        entry.error?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        // Direct Play has no buttons: it streams while you watch and pauses when you leave.
        if (!inSelectionMode && !entry.directPlay) {
            TorrentRowActions(
                entry = entry,
                busy = busy,
                onPause = onPause,
                onResume = onResume,
                onRetry = onRetry,
            )
        }
    }
}

@Composable
private fun SmallTorrentRowBody(
    entry: DownloadEntry,
    busy: Boolean,
    progress: Float,
    hasVideoPreview: Boolean,
    playEnabled: Boolean,
    watch: () -> Unit,
    isSelected: Boolean,
    inSelectionMode: Boolean,
    onToggleSelect: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (inSelectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggleSelect() },
            )
        }
        if (hasVideoPreview) {
            EpisodeVideoPreview(
                entry = entry,
                modifier = Modifier
                    .width(96.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .then(if (playEnabled) Modifier.clickable(onClick = watch) else Modifier),
                large = false,
            )
        } else {
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    firstGrapheme(entry.title).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusMark(entry)
                Text(
                    text = entryTelemetry(entry),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            if (!entry.complete && !entry.directPlay) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surface,
                )
            }
            entry.error?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!inSelectionMode && !entry.directPlay) {
                TorrentRowActions(
                    entry = entry,
                    busy = busy,
                    onPause = onPause,
                    onResume = onResume,
                    onRetry = onRetry,
                    compact = true,
                )
            }
        }
        if (!inSelectionMode) {
            IconButton(
                onClick = onDelete,
                enabled = !busy,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.cd_remove_download),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun TorrentRowActions(
    entry: DownloadEntry,
    busy: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    compact: Boolean = false,
) {
    val pad = if (compact) PaddingValues(horizontal = 10.dp, vertical = 0.dp) else PaddingValues(horizontal = 14.dp, vertical = 0.dp)
    val height = if (compact) 28.dp else 32.dp
    val mod = Modifier.height(height)
    val labelStyle = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium
    when {
        busy -> OutlinedButton(onClick = {}, enabled = false, contentPadding = pad, modifier = mod) {
            Text(entry.displayStateLabel(), style = labelStyle)
        }
        entry.error != null -> OutlinedButton(onClick = onRetry, contentPadding = pad, modifier = mod) {
            Text(stringResource(R.string.action_retry), style = labelStyle)
        }
        entry.complete -> Unit
        entry.paused || (entry.engineId == null && entry.lifecycleState != EntryLifecycleState.DOWNLOADING) -> {
            val hasAnyUri = entry.files.any { it.index in entry.selected && !it.uri.isNullOrBlank() }
            OutlinedButton(onClick = onResume, contentPadding = pad, modifier = mod) {
                Text(if (!hasAnyUri) stringResource(R.string.library_download) else stringResource(R.string.action_resume), style = labelStyle)
            }
        }
        else -> OutlinedButton(onClick = onPause, contentPadding = pad, modifier = mod) {
            Text(stringResource(R.string.action_pause), style = labelStyle)
        }
    }
}

@Composable
fun VideoPreviewPager(
    entry: DownloadEntry,
    frames: List<android.graphics.Bitmap>?,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    tvSlideable: Boolean = false,
) {
    val shape = RoundedCornerShape(if (large) 12.dp else 8.dp)
    val ready = frames.orEmpty()
    if (ready.isEmpty()) {
        Box(
            modifier = modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (!entry.metadataReady) "Waiting for file information" else if (entry.engineId != null && !entry.paused) "Preparing preview…" else "No preview yet",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val pager = rememberPagerState(pageCount = { ready.size })
    val scope = rememberCoroutineScope()
    val slideMod = if (tvSlideable && ready.size > 1) {
        Modifier
            .tvFocusRing(shape = shape, scaleOnFocus = 1.0f)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionLeft -> if (pager.currentPage > 0) {
                        scope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
                        true
                    } else false
                    Key.DirectionRight -> if (pager.currentPage < ready.lastIndex) {
                        scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                        true
                    } else false
                    else -> false
                }
            }
    } else Modifier
    // Always start at the first picture; swipe right for the later ones.
    Box(modifier = modifier.then(slideMod).clip(shape)) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val pageBitmap = remember(ready[page]) { ready[page].asImageBitmap() }
            Image(
                pageBitmap,
                contentDescription = stringResource(R.string.library_cd_preview, entry.title, page + 1, ready.size),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (tvSlideable && ready.size > 1) {
            if (pager.currentPage > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 8.dp)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = stringResource(R.string.library_cd_prev_preview), tint = Color.White)
                }
            }
            if (pager.currentPage < ready.lastIndex) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 8.dp)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.ChevronRight, contentDescription = stringResource(R.string.library_cd_next_preview), tint = Color.White)
                }
            }
            Text(
                text = "${pager.currentPage + 1} / ${ready.size}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(100))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        if (ready.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (large) 8.dp else 4.dp)
                    .background(
                        color = Color.Black.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(100),
                    )
                    .padding(PaddingValues(horizontal = 6.dp, vertical = 3.dp)),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(ready.size) { index ->
                    val isSelected = pager.currentPage == index
                    val dotWidth by animateDpAsState(
                        targetValue = if (isSelected) (if (large) 14.dp else 10.dp) else 4.dp,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "dotWidth",
                    )
                    Box(
                        modifier = Modifier
                            .size(width = dotWidth, height = 4.dp)
                            .background(
                                color = if (isSelected) Color.White else Color.White.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(2.dp),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusMark(entry: DownloadEntry) {
    val colors = MaterialTheme.colorScheme
    val isPaused = entry.paused || entry.lifecycleState == EntryLifecycleState.PAUSED ||
        (entry.metadataReady && (entry.lifecycleState == EntryLifecycleState.STOPPED || entry.engineId == null))
    val (label, bg, fg) = when {
        entry.error != null -> Triple(stringResource(R.string.state_needs_attention), colors.errorContainer, colors.onErrorContainer)
        // Direct Play is just "Direct Play": it streams while you watch, rests otherwise.
        entry.directPlay && !entry.isDeleting -> Triple(stringResource(R.string.state_direct_play), colors.secondaryContainer, colors.onSecondaryContainer)
        entry.complete -> Triple(stringResource(R.string.state_complete), colors.primaryContainer, colors.onPrimaryContainer)
        isPaused -> Triple(entry.displayStateLabel(), colors.tertiaryContainer, colors.onTertiaryContainer)
        entry.controlsBusy() -> Triple(entry.displayStateLabel(), colors.tertiaryContainer, colors.onTertiaryContainer)
        else -> Triple(entry.displayStateLabel(), colors.primaryContainer, colors.onPrimaryContainer)
    }
    Text(
        text = label,
        modifier = Modifier
            .background(bg, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        color = fg,
    )
}
