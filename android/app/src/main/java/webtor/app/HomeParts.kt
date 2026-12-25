package webtor.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal val WatchedRed = Color(0xFFE53935)

/** What a card offers besides playing: start, stop, or try again. */
internal enum class CardAction { PAUSE, RESUME, DOWNLOAD, RETRY }

internal fun DownloadEntry.cardAction(): CardAction? = when {
    controlsBusy() -> null
    error != null -> CardAction.RETRY
    // Direct Play streams while you watch and pauses when you leave.
    complete || directPlay -> null
    paused || (engineId == null && lifecycleState != EntryLifecycleState.DOWNLOADING) ->
        if (files.any { it.index in selected && !it.uri.isNullOrBlank() }) CardAction.RESUME else CardAction.DOWNLOAD
    else -> CardAction.PAUSE
}

@Composable
internal fun CardAction.label(): String = stringResource(
    when (this) {
        CardAction.PAUSE -> R.string.action_pause
        CardAction.RESUME -> R.string.action_resume
        CardAction.DOWNLOAD -> R.string.library_download
        CardAction.RETRY -> R.string.action_retry
    },
)

/** The card's ⋮ button: pause or resume, share, details, delete. */
@Composable
internal fun CardMenu(
    entry: DownloadEntry,
    busy: Boolean,
    onAction: (CardAction) -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.home_more, entry.title))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            entry.cardAction()?.let { action ->
                DropdownMenuItem(
                    text = { Text(action.label()) },
                    leadingIcon = { Icon(if (action == CardAction.PAUSE) Icons.Default.Pause else Icons.Default.PlayArrow, null) },
                    onClick = { open = false; onAction(action) },
                )
            }
            val magnet = resolveMagnetUri(entry)
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_share)) },
                leadingIcon = { Icon(Icons.Default.Share, null) },
                enabled = magnet != null,
                onClick = { open = false; magnet?.let { shareMagnetUri(context, it) } },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.home_details)) },
                leadingIcon = { Icon(Icons.Outlined.Info, null) },
                onClick = { open = false; onDetails() },
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                enabled = !busy,
                onClick = { open = false; onDelete() },
            )
        }
    }
}

/** One card per torrent: the video last left unfinished, newest first. */
internal fun List<DownloadEntry>.continueRow(limit: Int = 8): List<ContinueWatchingTarget> =
    continueWatchingTargets(limit = Int.MAX_VALUE).distinctBy { it.entry.key }.take(limit)

@Composable
internal fun ContinueWatchingRow(targets: List<ContinueWatchingTarget>, onPlay: (DownloadEntry, Int) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.home_continue),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(targets, key = { it.entry.key }) { target ->
                ContinueCard(target) { onPlay(target.entry, target.file.index) }
            }
        }
    }
}

@Composable
private fun ContinueCard(target: ContinueWatchingTarget, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val file = target.file
    val shape = RoundedCornerShape(12.dp)
    val title = fileTitle(file.name)
    // The same picture as the torrent's own card, so nothing extra is downloaded for it.
    val picture = rememberVideoPreviews(target.entry)?.firstOrNull()
    Column(
        Modifier.width(200.dp).tvFocusRing(shape = shape).clip(shape)
            .clickable(onClickLabel = stringResource(R.string.details_play_file, title), onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (picture != null) {
                val image = remember(picture) { picture.asImageBitmap() }
                Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Icon(
                Icons.Default.PlayArrow, contentDescription = null, tint = Color.White,
                modifier = Modifier.size(44.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(6.dp),
            )
            playbackFraction(file.playbackPositionMs, file.playbackDurationMs)?.let { fraction ->
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.3f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(WatchedRed))
                }
            }
        }
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (file.playbackDurationMs > 0L) {
                stringResource(R.string.home_time_left, playbackTime(file.playbackDurationMs - file.playbackPositionMs))
            } else stringResource(R.string.left_off_at, playbackTime(file.playbackPositionMs)),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1,
        )
    }
}

/** Search box, filter chips and sort menu, the same on the phone list and the tablet/TV grid. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryTools(
    query: String,
    onQuery: (String) -> Unit,
    filter: LibraryFilter,
    onFilter: (LibraryFilter) -> Unit,
    sort: LibrarySort,
    onSort: (LibrarySort) -> Unit,
    counts: Map<LibraryFilter, Int>,
) {
    val isTv = LocalIsTv.current
    var sortOpen by remember { mutableStateOf(false) }
    // On a TV the box opens from a button, so moving past it does not bring up the keyboard.
    var searchOpen by remember { mutableStateOf(false) }
    val chipShape = RoundedCornerShape(8.dp)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!isTv || searchOpen || query.isNotEmpty()) OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text(stringResource(R.string.library_search_downloads)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = if (query.isNotEmpty()) ({
                IconButton(onClick = { onQuery("") }) {
                    Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.action_clear_search))
                }
            }) else null,
            shape = RoundedCornerShape(12.dp),
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isTv) IconButton(onClick = { searchOpen = !searchOpen }, modifier = Modifier.tvFocusRing(shape = CircleShape)) {
                Icon(Icons.Default.Search, contentDescription = stringResource(R.string.library_search_downloads))
            }
            LibraryFilter.entries.forEach { kind ->
                FilterChip(
                    selected = filter == kind,
                    onClick = { onFilter(kind) },
                    modifier = Modifier.tvFocusRing(shape = chipShape),
                    label = { Text("${kind.displayLabel()} ${counts[kind] ?: 0}") },
                )
            }
            Box {
                TextButton(onClick = { sortOpen = true }, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) {
                    Text(stringResource(R.string.sort_prefix, sort.displayLabel()))
                }
                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                    LibrarySort.entries.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(s.displayLabel()) },
                            onClick = { onSort(s); sortOpen = false },
                            leadingIcon = if (sort == s) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(20.dp)) }
                            } else null,
                        )
                    }
                }
            }
        }
    }
}
