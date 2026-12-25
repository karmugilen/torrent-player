package webtor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import webtor.core.TorrentFile

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrepareScreen(
    draft: PrepareDraft,
    freeBytes: Long,
    onToggle: (Int) -> Unit,
    onSelectAll: () -> Unit,
    onSelectNone: () -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onDirectPlay: () -> Unit,
    directPlayDefault: Boolean = false,
) {
    BackHandler(onBack = onCancel)
    val torrent = draft.torrent
    val ready = torrent?.ready == true
    val selectedSize = torrent?.files?.filter { it.index in draft.selected }?.sumOf { it.length } ?: 0L
    val storageKnown = freeBytes >= 0
    val insufficientSpace = storageKnown && freeBytes < selectedSize
    val canChoose = ready && !draft.busy && draft.selected.isNotEmpty()
    val canStart = canChoose && (directPlayDefault || !insufficientSpace)
    val isTv = LocalIsTv.current
    val horizontalPad = if (isTv) 48.dp else 20.dp
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                modifier = if (isTv) Modifier.padding(horizontal = 28.dp, vertical = 8.dp) else Modifier,
                title = { Text(stringResource(R.string.prepare_choose_files), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier.tvFocusRing(shape = androidx.compose.foundation.shape.CircleShape),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.background,
                tonalElevation = 2.dp,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPad, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (insufficientSpace) {
                        Text(
                            stringResource(R.string.storage_not_enough, formatBytes(selectedSize)),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    draft.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    val primaryButton: @Composable (Modifier) -> Unit = { mod ->
                        Button(
                            onClick = if (directPlayDefault) onDirectPlay else onStart,
                            enabled = canStart,
                            modifier = mod
                                .heightIn(min = 48.dp)
                                .tvFocusRing(shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp)),
                        ) {
                            Text(if (directPlayDefault) stringResource(R.string.add_watch_now) else stringResource(R.string.add_save_offline), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    val secondaryButton: @Composable (Modifier) -> Unit = { mod ->
                        OutlinedButton(
                            onClick = if (directPlayDefault) onStart else onDirectPlay,
                            enabled = canChoose && (!directPlayDefault || !insufficientSpace),
                            modifier = mod
                                .heightIn(min = 48.dp)
                                .tvFocusRing(shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp)),
                        ) {
                            Text(
                                if (directPlayDefault) stringResource(R.string.add_save_offline) else stringResource(R.string.add_watch_now),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (isTv || isTabletScreen()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            primaryButton(Modifier.weight(1f))
                            secondaryButton(Modifier.weight(1f))
                        }
                    } else {
                        primaryButton(Modifier.fillMaxWidth())
                        secondaryButton(Modifier.fillMaxWidth())
                    }
                }
            }
        },
    ) { padding ->
        if (!ready) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.Start,
            ) {
                Text(stringResource(R.string.prepare_finding_files), style = MaterialTheme.typography.headlineSmall)
                Text(
                    displayPrefetchStatus(draft) ?: stringResource(R.string.prepare_looking_peers),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 8.dp),
        ) {
            item { DraftVideoPreview(draft) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(torrent.name ?: stringResource(R.string.prepare_untitled), style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (storageKnown) stringResource(R.string.prepare_files_selected_free, draft.selected.size, torrent.files.size, formatBytes(selectedSize), formatBytes(freeBytes))
                        else stringResource(R.string.prepare_files_selected, draft.selected.size, torrent.files.size, formatBytes(selectedSize)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(R.string.prepare_subtitle_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    displayPrefetchStatus(draft)?.let { status ->
                        Text(
                            status,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                    ) {
                        TextButton(onClick = onSelectAll, modifier = Modifier.tvFocusRing(shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp))) { Text(stringResource(R.string.action_select_all)) }
                        TextButton(onClick = onSelectNone, modifier = Modifier.tvFocusRing(shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp))) { Text(stringResource(R.string.action_select_none)) }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            items(torrent.files, key = { it.index }) { file ->
                FileRow(file, checked = file.index in draft.selected, onToggle = { onToggle(file.index) })
            }
        }
    }
}

@Composable
private fun FileRow(file: TorrentFile, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .tvFocusRing(shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp), scaleOnFocus = 1.01f)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column(Modifier.weight(1f)) {
            FileNames(file.name, file.path)
            Text(
                formatBytes(file.length),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
