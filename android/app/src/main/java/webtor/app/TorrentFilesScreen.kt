package webtor.app

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import webtor.core.PieceTelemetry

enum class DetailFileFilter { ALL, VIDEOS, SUBTITLES }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TorrentFilesScreen(
    entry: DownloadEntry,
    error: String?,
    onBack: () -> Unit,
    onPlay: (Int) -> Unit,
    onToggleFile: (Int) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDrop: () -> Unit = {},
    onDelete: () -> Unit,
    /** Shown under the built-in player: no top bar, no preview, no Play button, back handled by the player. */
    embedded: Boolean = false,
    /** File index the player above is showing now, marked in the list. */
    playingIndex: Int? = null,
) {
    if (!embedded) BackHandler(onBack = onBack)
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val app = context.applicationContext as WebtorApp
    val client = app.engineClient
    val ghostProMode by remember(app) {
        app.session.ui.map { it.ghostProMode }.distinctUntilChanged()
    }.collectAsState(initial = app.session.ui.value.ghostProMode)
    var telemetry by remember(entry.key) { mutableStateOf<PieceTelemetry?>(null) }
    var copiedMagnet by remember(entry.key) { mutableStateOf(false) }
    val magnetUri = resolveMagnetUri(entry)
    LaunchedEffect(copiedMagnet) {
        if (copiedMagnet) {
            delay(2_000)
            copiedMagnet = false
        }
    }
    val latestEntry by rememberUpdatedState(entry)
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(entry.key, entry.engineId, lifecycleOwner, ghostProMode) {
        val engineId = entry.engineId
        // Engine id changes (or going offline) must not keep a stale map.
        telemetry = null
        if (engineId == null) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var eventVersion = -1L
            var lastFetchElapsed = 0L
            // First map loads promptly; later reads stay ≤ 1 Hz.
            val first = withContext(Dispatchers.IO) {
                runCatching { client.pieces(engineId, 256) }.getOrNull()
            }
            if (first != null) telemetry = first
            lastFetchElapsed = SystemClock.elapsedRealtime()
            if (latestEntry.complete && !ghostProMode) return@repeatOnLifecycle
            while (true) {
                val nextVersion = withContext(Dispatchers.IO) {
                    // Verified-file seeks can move windows without changing any
                    // transfer counters. Refresh Ghost Pro's visible map at 1 Hz.
                    app.engine.awaitChange(eventVersion, if (ghostProMode) 1_000 else 30_000)
                }
                if (nextVersion == eventVersion && !ghostProMode) continue
                eventVersion = nextVersion
                val elapsed = SystemClock.elapsedRealtime() - lastFetchElapsed
                if (elapsed < 1_000L) delay(1_000L - elapsed)
                val next = withContext(Dispatchers.IO) {
                    runCatching { client.pieces(engineId, 256) }.getOrNull()
                }
                if (next != null) telemetry = next
                lastFetchElapsed = SystemClock.elapsedRealtime()
                if (latestEntry.complete && !ghostProMode) break
            }
        }
    }
    val files = entry.files
    val status = entry.status
    val busy = entry.controlsBusy()

    var tab by rememberSaveable(entry.key) { mutableStateOf(DetailTab.FILES) }
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    LaunchedEffect(Unit) { preloadWorldMap(appContext) }
    var fileQuery by rememberSaveable(entry.key) { mutableStateOf("") }
    var naturalOrder by rememberSaveable(entry.key) { mutableStateOf(true) }
    var fileFilter by rememberSaveable(entry.key) { mutableStateOf(DetailFileFilter.ALL) }

    var subtitleMap by remember(entry.key) { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    LaunchedEffect(entry.files) {
        subtitleMap = withContext(Dispatchers.Default) {
            val videos = entry.files.filter { it.name.isVideoName() || it.path.isVideoName() }
            val videoStems = videos.map { it.path.substringBeforeLast('.').lowercase(Locale.ROOT) }
            val subs = entry.files.filter { it.name.isSubtitleName() || it.path.isSubtitleName() }
            videoStems.associateWith { stem ->
                subs.filter { sub ->
                    val p = sub.path.lowercase(Locale.ROOT)
                    p == stem || p.startsWith("$stem.") || p.startsWith("$stem/")
                }.map { it.name }
            }
        }
    }

    val displayedFiles by produceState(entry.files, entry.files, fileQuery, naturalOrder, fileFilter) {
        value = withContext(Dispatchers.Default) {
            var list = entry.files
            when (fileFilter) {
                DetailFileFilter.VIDEOS -> list = list.filter { it.name.isVideoName() || it.path.isVideoName() }
                DetailFileFilter.SUBTITLES -> list = list.filter { it.name.isSubtitleName() || it.path.isSubtitleName() }
                DetailFileFilter.ALL -> Unit
            }
            if (fileQuery.isNotBlank()) {
                val q = fileQuery.trim()
                list = list.filter { it.name.contains(q, ignoreCase = true) || it.path.contains(q, ignoreCase = true) }
            }
            if (naturalOrder) {
                list = list.sortedWith(compareBy<SavedFile> { naturalMediaKey(it.name) }.thenBy { it.index })
            }
            list
        }
    }

    val isTv = LocalIsTv.current
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(entry.key, isTv, embedded) {
        if (isTv && !embedded) {
            delay(80)
            runCatching { playFocus.requestFocus() }
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (!embedded) TopAppBar(
                modifier = if (isTv) Modifier.padding(horizontal = 28.dp, vertical = 8.dp) else Modifier,
                title = { Text(stringResource(R.string.details_title), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.tvFocusRing(shape = CircleShape),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (!busy && entry.directPlay && entry.engineId != null) {
                        TextButton(onClick = onDrop, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) {
                            Text(stringResource(R.string.details_drop))
                        }
                    }
                    if (!busy && !entry.complete && !entry.directPlay) {
                        if (entry.paused || (entry.engineId == null && entry.lifecycleState != EntryLifecycleState.DOWNLOADING)) {
                            TextButton(onClick = onResume, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) {
                                Text(stringResource(R.string.action_resume))
                            }
                        } else {
                            TextButton(onClick = onPause, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) {
                                Text(stringResource(R.string.action_pause))
                            }
                        }
                    }
                    IconButton(onClick = onDelete, enabled = !busy, modifier = Modifier.tvFocusRing(shape = CircleShape)) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = stringResource(R.string.cd_remove_download),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                    titleContentColor = colors.onBackground,
                    navigationIconContentColor = colors.onBackground,
                    actionIconContentColor = colors.onBackground,
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            state = rememberLazyListState(),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = if (isTv && !embedded) 44.dp else 16.dp, vertical = if (isTv && !embedded) 12.dp else 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                DownloadSummary(
                    entry, error,
                    onPlay = onPlay,
                    onDelete = onDelete,
                    deleteEnabled = !busy,
                    embedded = embedded,
                    playingIndex = playingIndex,
                    playFocus = playFocus,
                    magnetAvailable = magnetUri != null,
                    copiedMagnet = copiedMagnet,
                    onShareMagnet = { magnetUri?.let { shareMagnetUri(context, it) } },
                    onCopyMagnet = {
                        magnetUri?.let {
                            clipboardManager.setText(AnnotatedString(it))
                            copiedMagnet = true
                        }
                    },
                )
            }
            item(key = "tabs") {
                TabRow(selectedTabIndex = tab.ordinal, containerColor = Color.Transparent) {
                    DetailTab.entries.forEach { kind ->
                        Tab(
                            selected = tab == kind,
                            onClick = { tab = kind },
                            text = { Text(stringResource(kind.title), maxLines = 1) },
                            modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(8.dp)),
                        )
                    }
                }
            }
            if (tab == DetailTab.FILES) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(stringResource(R.string.details_tab_files), stringResource(R.string.details_n_selected, entry.selected.size, files.size))
                    // A handful of files needs no search box or filters.
                    if (files.size >= 8 || fileQuery.isNotEmpty()) OutlinedTextField(
                        value = fileQuery,
                        onValueChange = { fileQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        placeholder = { Text(stringResource(R.string.details_search), style = MaterialTheme.typography.bodyMedium) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = if (fileQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { fileQuery = "" }) {
                                    Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.action_clear_search))
                                }
                            }
                        } else null,
                    )
                    if (files.size >= 4 || fileFilter != DetailFileFilter.ALL) Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = fileFilter == DetailFileFilter.ALL,
                            onClick = { fileFilter = DetailFileFilter.ALL },
                            label = { Text(stringResource(R.string.filter_all)) },
                            modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(8.dp)),
                        )
                        FilterChip(
                            selected = fileFilter == DetailFileFilter.VIDEOS,
                            onClick = { fileFilter = DetailFileFilter.VIDEOS },
                            label = { Text(stringResource(R.string.details_videos)) },
                            modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(8.dp)),
                        )
                        FilterChip(
                            selected = fileFilter == DetailFileFilter.SUBTITLES,
                            onClick = { fileFilter = DetailFileFilter.SUBTITLES },
                            label = { Text(stringResource(R.string.details_subtitles)) },
                            modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(8.dp)),
                        )
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = naturalOrder,
                            onClick = { naturalOrder = !naturalOrder },
                            label = { Text(stringResource(if (naturalOrder) R.string.details_order_episode else R.string.details_order_original)) },
                            modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(8.dp)),
                        )
                    }
                }
            }
            if (tab == DetailTab.FILES && displayedFiles.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.add_no_files_match),
                        modifier = Modifier.padding(vertical = 12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (tab == DetailTab.FILES) items(displayedFiles, key = { it.index }) { file ->
                val stem = file.path.substringBeforeLast('.').lowercase(Locale.ROOT)
                TorrentFileRow(
                    file = file,
                    entry = entry,
                    isSelected = file.index in entry.selected,
                    paused = entry.paused,
                    canPlay = !busy && (!entry.checking || completedPlayFile(entry, file.index) != null),
                    directPlay = entry.directPlay,
                    onPlay = { onPlay(file.index) },
                    onToggle = { onToggleFile(file.index) },
                    focused = entry.focusedFile == file.index,
                    canToggle = !busy && !entry.checking && entry.metadataReady,
                    pairedSubtitles = subtitleMap[stem].orEmpty(),
                    upNext = if (entry.paused) null else displayUpNext(entry.liveStatus()?.nextPreload, file.index),
                    playing = file.index == playingIndex,
                )
            }
            if (tab == DetailTab.PEERS) {
                item { TransferSection(entry) }
                item { ConnectionMapSection(entry, client) }
            }
            if (tab == DetailTab.INFO) item { TrackerDetailsSection(status) }
            if (tab == DetailTab.INFO) item {
                PieceHeatGridSection(
                    map = telemetry,
                    frozen = entry.paused || entry.complete,
                    files = entry.files,
                    memoryBuffer = entry.directPlay,
                )
            }
            if (tab == DetailTab.INFO) item { TechnicalSection(entry, status, telemetry, entry.selected.size) }
        }
    }
}

private enum class DetailTab(val title: Int) {
    FILES(R.string.details_tab_files), PEERS(R.string.details_tab_peers), INFO(R.string.details_tab_info)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadSummary(
    entry: DownloadEntry,
    error: String?,
    onPlay: (Int) -> Unit,
    onDelete: () -> Unit,
    deleteEnabled: Boolean,
    magnetAvailable: Boolean,
    copiedMagnet: Boolean,
    onShareMagnet: () -> Unit,
    onCopyMagnet: () -> Unit,
    embedded: Boolean = false,
    playingIndex: Int? = null,
    playFocus: FocusRequester? = null,
) {
    val colors = MaterialTheme.colorScheme
    val isPaused = entry.paused || entry.lifecycleState == EntryLifecycleState.PAUSED ||
        (entry.metadataReady && (entry.lifecycleState == EntryLifecycleState.STOPPED || entry.engineId == null))
    val (labelBackground, labelColor) = when {
        entry.controlsBusy() || isPaused -> colors.tertiaryContainer to colors.onTertiaryContainer
        error != null || entry.error != null -> colors.errorContainer to colors.onErrorContainer
        else -> colors.primaryContainer to colors.onPrimaryContainer
    }
    val label = downloadSummaryLabel(entry, error)
    val percent = (entry.progress.coerceIn(0f, 1f) * 100).toInt()
    val isTv = LocalIsTv.current
    val showTvPreview = isTv && !embedded && firstPreviewVideo(entry) != null
    ThemedCard(modifier = Modifier.fillMaxWidth()) {
        val summaryColumn: @Composable (Modifier) -> Unit = { colMod ->
        Column(colMod, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // The video most people came here for: where they left off, else the main file.
            val playIndex = seriesResumeIndex(entry)
            val resume = entry.files.find { it.index == playIndex }?.takeIf { it.playbackPositionMs > 0L }
            val playable = playIndex != null && entry.canPlay()
            // No big picture here: a library card opens its video playing, with this page under it.
            // A series shows the episode playing now, large, with the torrent's name under it.
            val episode = playingIndex?.takeIf { entry.hasMultipleVideos() }
                ?.let { i -> entry.files.find { it.index == i } }?.let { fileTitle(it.name) }
            if (episode != null) {
                Text(
                    episode,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    entry.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else Text(
                entry.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                label,
                Modifier
                    .background(labelBackground, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = labelColor,
            )
            Text(
                if (entry.checking) stringResource(R.string.details_checking, entry.checkPercent)
                else if (!entry.metadataReady) stringResource(R.string.details_getting_list)
                else if (entry.directPlay && entry.engineId == null) stringResource(R.string.details_stopped)
                else if (entry.directPlay && entry.liveStatus()?.resting == true) stringResource(R.string.details_resting)
                else if (entry.directPlay) stringResource(R.string.details_streamed, formatBytes(entry.downloaded))
                else stringResource(R.string.details_progress, formatBytes(entry.downloaded), formatBytes(entry.total), percent),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            transferTelemetry(entry)?.let { text ->
                Text(text, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (!entry.complete && !entry.directPlay) {
                LinearProgressIndicator(
                    progress = { entry.progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(MaterialTheme.shapes.extraSmall),
                    color = colors.primary,
                    trackColor = colors.surface,
                )
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error) }
            entry.status?.warning?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.tertiary) }
            val isVideo = mediaType(entry) == "Video"
            if (playable && !embedded) {
                Button(
                    onClick = { onPlay(playIndex!!) },
                    enabled = !entry.checking || completedPlayFile(entry, playIndex!!) != null,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp)
                        .then(if (playFocus != null) Modifier.focusRequester(playFocus) else Modifier)
                        .tvFocusRing(shape = RoundedCornerShape(24.dp)),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            resume != null -> stringResource(R.string.details_continue_at, playbackTime(resume.playbackPositionMs))
                            isVideo -> stringResource(R.string.action_play)
                            else -> stringResource(R.string.details_open)
                        },
                        maxLines = 1,
                    )
                }
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                TextButton(onClick = onShareMagnet, enabled = magnetAvailable, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.details_share_magnet))
                }
                TextButton(onClick = onCopyMagnet, enabled = magnetAvailable, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) {
                    Text(stringResource(if (copiedMagnet) R.string.details_copied else R.string.details_copy_link))
                }
                if (embedded) TextButton(
                    onClick = onDelete,
                    enabled = deleteEnabled,
                    modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp)),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_delete))
                }
            }
            if (!magnetAvailable) {
                Text(stringResource(R.string.details_magnet_unavailable), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        }
        if (showTvPreview) {
            Row(
                Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EpisodeVideoPreview(
                    entry = entry,
                    modifier = Modifier.weight(0.45f).aspectRatio(16f / 9f),
                    large = true,
                    tvSlideable = true,
                )
                summaryColumn(Modifier.weight(0.55f))
            }
        } else {
            summaryColumn(Modifier.padding(12.dp))
        }
    }
}

@Composable
private fun TransferSection(entry: DownloadEntry) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle(stringResource(R.string.details_speed))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TransferCard(
                label = stringResource(R.string.option_download),
                value = entry.liveDownloadSpeed()?.let(::formatSpeed) ?: "—",
                modifier = Modifier.weight(1f),
            )
            TransferCard(
                label = stringResource(R.string.details_upload),
                value = entry.liveUploadSpeed()?.let(::formatSpeed) ?: "—",
                modifier = Modifier.weight(1f),
            )
            TransferCard(
                label = stringResource(R.string.details_time_left),
                value = formatEta(entry.selectedEta()) ?: "—",
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            entry.liveStatus()?.let { formatPeers(it.numPeers) } ?: stringResource(R.string.details_no_peers),
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp),
        )
    }
}

@Composable
private fun TransferCard(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                value,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TrackerDetailsSection(status: webtor.core.TorrentStatus?) {
    val colors = MaterialTheme.colorScheme
    val trackers = status?.trackers.orEmpty()
    var expanded by remember(status?.id) { mutableStateOf(false) }
    val working = trackers.count {
        it.status.equals("working", true) || it.status.equals("connected", true) || it.status.equals("ok", true)
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer),
    ) {
        Column {
            TextButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    when {
                        trackers.isEmpty() -> stringResource(R.string.details_trackers_none)
                        else -> stringResource(R.string.details_trackers, working, trackers.size)
                    },
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Start,
                    color = colors.onSurface,
                )
                Text(stringResource(if (expanded) R.string.details_hide else R.string.details_show), color = colors.primary)
            }
            if (expanded) {
                if (trackers.isEmpty()) {
                    Text(
                        stringResource(R.string.details_trackers_wait),
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                } else {
                    Column(
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        trackers.take(MAX_TRACKERS_SHOWN).forEach { tracker ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    redactedTrackerUrl(tracker.url),
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    tracker.status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (tracker.status.equals("error", true)) colors.error else colors.onSurfaceVariant,
                                )
                            }
                        }
                        if (trackers.size > MAX_TRACKERS_SHOWN) {
                            Text(
                                "+${trackers.size - MAX_TRACKERS_SHOWN} more",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val MAX_TRACKERS_SHOWN = 12

@Composable
private fun SectionTitle(title: String, subtitle: String? = null) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.onBackground,
            modifier = Modifier.weight(1f),
        )
        subtitle?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TorrentFileRow(
    file: SavedFile,
    entry: DownloadEntry,
    isSelected: Boolean,
    paused: Boolean,
    canPlay: Boolean,
    onPlay: () -> Unit,
    onToggle: () -> Unit,
    canToggle: Boolean,
    focused: Boolean = false,
    directPlay: Boolean = false,
    pairedSubtitles: List<String> = emptyList(),
    upNext: String? = null,
    playing: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val isVideo = file.name.isVideoName() || file.path.isVideoName()
    val isSub = file.name.isSubtitleName() || file.path.isSubtitleName()
    val complete = !directPlay && file.isVerifiedComplete
    val canPlayVideo = canTapDetailRowToPlay(file, isSelected, directPlay, canPlay = true, playing = false)
    val rowTapPlays = canTapDetailRowToPlay(file, isSelected, directPlay, canPlay = canPlay, playing = playing)
    val canOpenOther = !isVideo && (isSelected || complete) && !file.uri.isNullOrBlank() && complete
    val showPriority = isSelected && !directPlay && !complete
    val priorityDownload = focused && showPriority
    val folder = parentFolderLabel(file.name, file.path)
    val watched = if (isVideo && showsPlaybackBar(file.playbackPositionMs, file.playbackDurationMs)) {
        playbackFraction(file.playbackPositionMs, file.playbackDurationMs)
    } else {
        null
    }
    val statusText = when {
        !isSelected -> stringResource(R.string.file_not_selected)
        directPlay -> stringResource(if (paused) R.string.file_streaming_paused else R.string.file_streaming)
        file.uri.isNullOrBlank() -> stringResource(R.string.file_not_downloaded)
        complete -> stringResource(R.string.file_ready)
        paused -> stringResource(R.string.state_paused)
        else -> stringResource(R.string.state_downloading)
    }

    val title = fileTitle(file.name)
    val playLabel = stringResource(R.string.details_play_file, title)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusRing(shape = MaterialTheme.shapes.medium, scaleOnFocus = 1.015f)
            .clip(MaterialTheme.shapes.medium)
            .then(
                if (rowTapPlays) Modifier.clickable(onClickLabel = playLabel, onClick = onPlay)
                else Modifier
            ),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = if (playing) colors.secondaryContainer else colors.surfaceContainerLow),
        border = BorderStroke(
            if (playing) 2.dp else 1.dp,
            if (playing || priorityDownload) colors.primary else colors.outlineVariant.copy(alpha = 0.6f),
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { if (canToggle) onToggle() },
                    enabled = canToggle,
                    modifier = Modifier.size(48.dp),
                )
                Column(Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // No pictures here: just the watched part as a thin red line.
                    if (isVideo) watched?.let { fraction ->
                        Box(Modifier.fillMaxWidth().height(3.dp).clip(MaterialTheme.shapes.extraSmall).background(colors.surfaceContainerHighest)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Color(0xFFE53935)))
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            title,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            displayTypeLabel(file.name, file.path),
                            modifier = Modifier.padding(top = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    if (title != file.name) Text(
                        file.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    folder?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (playing) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = colors.primary, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.details_playing), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = colors.primary)
                        }
                    }
                    if (priorityDownload) {
                        Text(stringResource(R.string.details_priority), style = MaterialTheme.typography.labelSmall, color = colors.primary)
                    }
                    upNext?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = colors.tertiary) }
                    if (!isVideo) watched?.let { fraction ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .clip(MaterialTheme.shapes.extraSmall)
                                .background(colors.surfaceContainerHighest),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(fraction)
                                    .background(colors.secondary),
                            )
                        }
                    }
                    Text(
                        if (directPlay) "${formatBytes(file.length)} · $statusText"
                        else stringResource(R.string.file_size_status, formatBytes((file.length * file.progress).toLong()), formatBytes(file.length), statusText),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                    if (pairedSubtitles.isNotEmpty()) {
                        Text(
                            stringResource(R.string.file_subtitles, pairedSubtitles.joinToString(", ")),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else if (isSub) {
                        Text(
                            stringResource(R.string.file_external_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.tertiary,
                        )
                    }
                }
            }
            if (isSelected && !complete && !directPlay) {
                LinearProgressIndicator(
                    progress = { file.progress.toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(MaterialTheme.shapes.extraSmall),
                    color = colors.primary,
                    trackColor = colors.surfaceContainerHighest,
                )
            }
            if ((canPlayVideo || canOpenOther) && !playing) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(
                        onClick = onPlay,
                        enabled = canPlay,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        if (isVideo) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            stringResource(if (isVideo) R.string.action_play else R.string.details_open),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TechnicalSection(
    entry: DownloadEntry,
    status: webtor.core.TorrentStatus?,
    telemetry: PieceTelemetry?,
    selectedCount: Int,
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val infoHash = status?.infoHash ?: entry.key.takeIf { it.length == 40 } ?: "—"
    val pieceDetails = telemetry?.let { stringResource(R.string.info_pieces_value, it.totalPieces, formatBytes(it.pieceLength)) } ?: "—"

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle(stringResource(R.string.info_title))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TechnicalCard(
                label = stringResource(R.string.info_files),
                value = stringResource(R.string.details_n_selected, selectedCount, entry.files.size),
                modifier = Modifier.weight(1f),
            )
            TechnicalCard(
                label = stringResource(R.string.info_pieces),
                value = pieceDetails,
                modifier = Modifier.weight(1f),
            )
        }
        TechnicalCard(
            label = stringResource(R.string.info_destination),
            value = entry.destination,
            modifier = Modifier.fillMaxWidth(),
        )
        TechnicalCard(
            label = stringResource(R.string.info_hash),
            value = infoHash,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = infoHash != "—") {
                    clipboardManager.setText(AnnotatedString(infoHash))
                },
            monospace = true,
        )
    }
}

@Composable
private fun TechnicalCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    monospace: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Text(
                value,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurface,
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Play next warm-up state for the row of [fileIndex]; null for other rows. */
internal fun upNextLabel(preload: webtor.core.NextPreload?, fileIndex: Int): String? = when {
    preload == null || preload.fileIndex != fileIndex -> null
    preload.ready -> "Up next · start loaded"
    preload.active -> "Up next · loading start"
    else -> "Up next · loads near the end"
}

