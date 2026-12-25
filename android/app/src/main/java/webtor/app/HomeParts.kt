package webtor.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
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

@Composable
internal fun DeleteButton(enabled: Boolean, onDelete: () -> Unit) {
    FilledTonalIconButton(onClick = onDelete, enabled = enabled) {
        Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.cd_remove_download))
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
