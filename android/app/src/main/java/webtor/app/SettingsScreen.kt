package webtor.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private enum class SettingsCategory(
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int,
    val icon: ImageVector,
) {
    Playback(R.string.settings_playback, R.string.settings_playback_sub, Icons.Outlined.PlayCircle),
    Appearance(R.string.settings_appearance, R.string.settings_appearance_sub, Icons.Outlined.Palette),
    Storage(R.string.settings_storage, R.string.settings_storage_sub, Icons.Outlined.Folder),
    Connections(R.string.settings_connections, R.string.settings_connections_sub, Icons.Outlined.Public),
    Seeding(R.string.settings_seeding, R.string.settings_seeding_sub, Icons.Outlined.CloudUpload),
    Maintenance(R.string.settings_maintenance, R.string.settings_maintenance_sub, Icons.Outlined.Build),
    Experimental(R.string.settings_experimental, R.string.settings_experimental_sub, Icons.Outlined.Science),
    About(R.string.settings_about, R.string.settings_about_sub, Icons.Outlined.Info),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: UiState,
    onBack: () -> Unit,
    onMaxPeers: (Int) -> Unit,
    onMaxPeersCommit: () -> Unit,
    onDarkTheme: (Boolean) -> Unit,
    onAppTheme: (AppTheme) -> Unit,
    onReducedEffects: (Boolean) -> Unit,
    onDirectPlayDefault: (Boolean) -> Unit,
    onIdleDropMinutes: (Int) -> Unit = {},
    onAntiDpi: (Boolean) -> Unit,
    onCleanup: () -> Unit,
    onClearAll: () -> Unit,
    onStopAll: () -> Unit,
    onStopAllAndExit: () -> Unit,
    onClearNativeCategory: ((String) -> Unit)? = null,
    onPickFolder: () -> Unit = {},
    onClearFolder: () -> Unit = {},
    onDynamicColors: (Boolean) -> Unit = {},
    onSeeding: (Boolean) -> Unit = {},
    onSeedRatio: (Int) -> Unit = {},
    onSeedTime: (Int) -> Unit = {},
    onSeedUpload: (Int) -> Unit = {},
    onSeedWiFi: (Boolean) -> Unit = {},
    onSeedCharging: (Boolean) -> Unit = {},
    onRamCache: (Int) -> Unit = {},
    onAutoRamCache: () -> Unit = {},
    onPlaybackMethod: (PlaybackMethod) -> Unit = {},
    onNetworkPolicy: (TransferNetworkPolicy) -> Unit = {},
    onDownloadRateKiB: (Int) -> Unit = {},
    onPauseOnLowBattery: (Boolean) -> Unit = {},
    onHomeLayout: (HomeLayout) -> Unit = {},
    onNoLibrary: (Boolean) -> Unit = {},
    onTrackerDns: (TrackerDnsMode, String) -> Unit = { _, _ -> },
    onExportSettings: () -> Unit = {},
    onImportSettings: () -> Unit = {},
    onDismissNotice: () -> Unit = {},
) {
    var openCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val noticeText = state.error ?: state.message
    LaunchedEffect(noticeText) {
        if (!noticeText.isNullOrBlank()) {
            snackbarHostState.showSnackbar(noticeText)
            onDismissNotice()
        }
    }
    val handleBack: () -> Unit = {
        if (openCategory != null) openCategory = null else onBack()
    }
    val colors = MaterialTheme.colorScheme
    val isTv = LocalIsTv.current
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val twoPane = isTv || (cfg.smallestScreenWidthDp >= 600 && cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
    val horizontalPad = if (isTv) 44.dp else 16.dp
    val effectiveBack: () -> Unit = {
        if (!twoPane && openCategory != null) openCategory = null else onBack()
    }
    BackHandler(onBack = effectiveBack)

    Scaffold(
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                modifier = if (isTv) Modifier.padding(horizontal = 28.dp, vertical = 8.dp) else Modifier,
                title = {
                    Text(
                        if (twoPane) stringResource(R.string.action_settings) else openCategory?.let { stringResource(it.titleRes) } ?: stringResource(R.string.action_settings),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = effectiveBack,
                        modifier = Modifier.tvFocusRing(shape = androidx.compose.foundation.shape.CircleShape),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                    titleContentColor = colors.onBackground,
                    navigationIconContentColor = colors.onBackground,
                ),
            )
        },
    ) { padding ->
        val categoryContent: @Composable (SettingsCategory, Modifier, PaddingValues) -> Unit = { current, mod, contentPad ->
            LazyColumn(
                modifier = mod,
                contentPadding = contentPad,
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                when (current) {
                    SettingsCategory.Playback -> {
                        item(key = "playback_player") {
                            PlaybackPlayerSection()
                        }
                        item(key = "playback_adding") {
                            PlaybackAddingSection(
                                state = state,
                                onDirectPlayDefault = onDirectPlayDefault,
                                onIdleDropMinutes = onIdleDropMinutes,
                                onPlaybackMethod = onPlaybackMethod,
                            )
                        }
                        if (!isTv) item(key = "playback_power") {
                            PlaybackPowerSection(
                                state = state,
                                onPauseOnLowBattery = onPauseOnLowBattery,
                            )
                        }
                    }
                    SettingsCategory.Appearance -> {
                        item(key = "appearance_library") {
                            AppearanceLibrarySection(
                                state = state,
                                isTv = isTv,
                                onHomeLayout = onHomeLayout,
                                onNoLibrary = onNoLibrary,
                            )
                        }
                        item(key = "appearance_theme") {
                            AppearanceThemeSection(
                                state = state,
                                onDarkTheme = onDarkTheme,
                                onDynamicColors = onDynamicColors,
                                onAppTheme = onAppTheme,
                            )
                        }
                        item(key = "appearance_motion") {
                            AppearanceMotionSection(
                                state = state,
                                onReducedEffects = onReducedEffects,
                            )
                        }
                    }
                    SettingsCategory.Storage -> {
                        item(key = "storage_folder") {
                            StorageFolderSection(
                                state = state,
                                onPickFolder = onPickFolder,
                                onClearFolder = onClearFolder,
                            )
                        }
                        item(key = "storage_memory") {
                            StorageMemorySection(
                                state = state,
                                onRamCache = onRamCache,
                                onAutoRamCache = onAutoRamCache,
                            )
                        }
                    }
                    SettingsCategory.Connections -> {
                        item(key = "connections") {
                            ConnectionsSection(
                                state = state,
                                onNetworkPolicy = onNetworkPolicy,
                                onDownloadRateKiB = onDownloadRateKiB,
                                onMaxPeers = onMaxPeers,
                                onMaxPeersCommit = onMaxPeersCommit,
                            )
                        }
                        item(key = "tracker_dns") {
                            SettingsGroup(stringResource(R.string.settings_tracker_dns)) {
                                TrackerDnsSettingsContent(
                                    state = state,
                                    onApply = onTrackerDns,
                                )
                            }
                        }
                    }
                    SettingsCategory.Seeding -> {
                        item(key = "seeding_main") {
                            SeedingMainSection(
                                state = state,
                                onSeeding = onSeeding,
                            )
                        }
                        if (state.seedingEnabled) {
                            item(key = "seeding_limits") {
                                SeedingLimitsSection(
                                    state = state,
                                    onSeedRatio = onSeedRatio,
                                    onSeedTime = onSeedTime,
                                )
                            }
                            item(key = "seeding_conditions") {
                                SeedingConditionsSection(
                                    state = state,
                                    onSeedWiFi = onSeedWiFi,
                                    onSeedCharging = onSeedCharging,
                                )
                            }
                        }
                    }
                    SettingsCategory.Maintenance -> {
                        item(key = "maintenance_backup") {
                            MaintenanceBackupSection(
                                onExport = onExportSettings,
                                onImport = onImportSettings,
                            )
                        }
                        item(key = "maintenance_routine") {
                            MaintenanceRoutineSection(
                                state = state,
                                onCleanup = onCleanup,
                                onStopAll = onStopAll,
                                onStopAllAndExit = onStopAllAndExit,
                            )
                        }
                        item(key = "maintenance_danger") {
                            MaintenanceDangerSection(onClearAll = onClearAll)
                        }
                    }
                    SettingsCategory.Experimental -> item(key = "experimental") {
                        ExperimentalSection(state = state, onAntiDpi = onAntiDpi)
                    }
                    SettingsCategory.About -> item(key = "about") {
                        AboutSection()
                    }
                }
            }
        }
        if (twoPane) {
            val active = openCategory ?: SettingsCategory.Playback
            Row(
                modifier = Modifier.fillMaxSize().padding(padding),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                SettingsHub(
                    modifier = Modifier.weight(0.38f).fillMaxSize(),
                    selected = active,
                    contentPadding = PaddingValues(start = horizontalPad, end = 4.dp, top = 8.dp, bottom = 40.dp),
                    onSelect = { openCategory = it },
                )
                categoryContent(
                    active,
                    Modifier.weight(0.62f).fillMaxSize(),
                    PaddingValues(start = 4.dp, end = horizontalPad, top = 8.dp, bottom = 40.dp),
                )
            }
        } else {
            val current = openCategory
            if (current == null) {
                SettingsHub(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    selected = null,
                    contentPadding = PaddingValues(start = horizontalPad, end = horizontalPad, top = 8.dp, bottom = 40.dp),
                    onSelect = { openCategory = it },
                )
            } else {
                categoryContent(
                    current,
                    Modifier.fillMaxSize().padding(padding),
                    PaddingValues(start = horizontalPad, end = horizontalPad, top = 8.dp, bottom = 40.dp),
                )
            }
        }
    }
}

private val HubGroups = listOf(
    R.string.settings_hub_library to listOf(
        SettingsCategory.Playback,
        SettingsCategory.Appearance,
        SettingsCategory.Storage,
    ),
    R.string.settings_hub_network to listOf(
        SettingsCategory.Connections,
        SettingsCategory.Seeding,
    ),
    R.string.settings_hub_system to listOf(
        SettingsCategory.Maintenance,
        SettingsCategory.Experimental,
        SettingsCategory.About,
    ),
)

/** Every setting by name and help text, with the page it is on. */
private val SettingsIndex: List<Triple<Int, Int?, SettingsCategory>> = listOf(
    Triple(R.string.settings_video_player, R.string.settings_player_external_sub, SettingsCategory.Playback),
    Triple(R.string.settings_remember_brightness, R.string.settings_remember_brightness_on, SettingsCategory.Playback),
    Triple(R.string.settings_when_adding, R.string.settings_when_adding_direct, SettingsCategory.Playback),
    Triple(R.string.settings_idle_direct_play, R.string.settings_idle_direct_play_sub, SettingsCategory.Playback),
    Triple(R.string.settings_how_players, R.string.settings_how_players_stream, SettingsCategory.Playback),
    Triple(R.string.settings_pause_battery, null, SettingsCategory.Playback),
    Triple(R.string.settings_home_layout, R.string.settings_home_big_sub, SettingsCategory.Appearance),
    Triple(R.string.settings_no_library, R.string.settings_no_library_sub, SettingsCategory.Appearance),
    Triple(R.string.settings_dark_mode, R.string.settings_group_theme, SettingsCategory.Appearance),
    Triple(R.string.settings_wallpaper_colors, R.string.settings_group_theme, SettingsCategory.Appearance),
    Triple(R.string.settings_palette, R.string.settings_group_theme, SettingsCategory.Appearance),
    Triple(R.string.settings_reduce_motion, R.string.settings_reduce_motion_sub, SettingsCategory.Appearance),
    Triple(R.string.settings_save_folder, R.string.settings_storage_sub, SettingsCategory.Storage),
    Triple(R.string.settings_memory_per_torrent, R.string.settings_memory_auto, SettingsCategory.Storage),
    Triple(R.string.settings_transfer_on, R.string.network_wifi, SettingsCategory.Connections),
    Triple(R.string.settings_download_limit, null, SettingsCategory.Connections),
    Triple(R.string.settings_peers_per_torrent, R.string.settings_peers_sub, SettingsCategory.Connections),
    Triple(R.string.settings_incoming_port, null, SettingsCategory.Connections),
    Triple(R.string.settings_tracker_dns, R.string.dns_intro, SettingsCategory.Connections),
    Triple(R.string.settings_seed_finished, R.string.settings_seed_finished_sub, SettingsCategory.Seeding),
    Triple(R.string.settings_stop_ratio, R.string.settings_stop_ratio_sub, SettingsCategory.Seeding),
    Triple(R.string.settings_when_to_seed, R.string.settings_seeding_sub, SettingsCategory.Seeding),
    Triple(R.string.settings_export, R.string.settings_export_sub, SettingsCategory.Maintenance),
    Triple(R.string.settings_import, R.string.settings_import_sub, SettingsCategory.Maintenance),
    Triple(R.string.settings_clear_cache, null, SettingsCategory.Maintenance),
    Triple(R.string.settings_stop_all, R.string.settings_stop_all_sub, SettingsCategory.Maintenance),
    Triple(R.string.settings_shut_down, R.string.settings_shut_down_sub, SettingsCategory.Maintenance),
    Triple(R.string.settings_delete_all, null, SettingsCategory.Maintenance),
    Triple(R.string.settings_anti_dpi, R.string.settings_anti_dpi_off, SettingsCategory.Experimental),
    Triple(R.string.settings_privacy, R.string.settings_privacy_sub, SettingsCategory.About),
    Triple(R.string.settings_source, R.string.settings_source_sub, SettingsCategory.About),
    Triple(R.string.settings_licenses, R.string.settings_licenses_sub, SettingsCategory.About),
    Triple(R.string.settings_version, null, SettingsCategory.About),
)

@Composable
private fun SettingsHub(
    modifier: Modifier = Modifier,
    selected: SettingsCategory? = null,
    contentPadding: PaddingValues = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 40.dp),
    onSelect: (SettingsCategory) -> Unit,
) {
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val isTv = LocalIsTv.current
    val hits = remember(query, context) {
        val q = query.trim()
        if (q.isEmpty()) emptyList() else SettingsIndex.filter { (title, sub, page) ->
            listOfNotNull(title, sub, page.titleRes).any { context.getString(it).contains(q, ignoreCase = true) }
        }.sortedByDescending { context.getString(it.first).contains(q, ignoreCase = true) }
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        // Not on a TV: moving through the list would open the keyboard, and all pages fit on screen.
        if (!isTv) item(key = "search") {
            androidx.compose.material3.OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.settings_search)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) ({
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.action_clear_search))
                    }
                }) else null,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            )
        }
        if (query.isNotBlank()) {
            item(key = "hits") {
                if (hits.isEmpty()) Text(
                    stringResource(R.string.settings_search_none, query.trim()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                ) else SettingsGroup(stringResource(R.string.action_settings)) {
                    hits.forEachIndexed { index, (title, _, page) ->
                        if (index > 0) GroupDivider()
                        ListItem(
                            leadingContent = { Icon(page.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            headlineContent = { Text(stringResource(title)) },
                            supportingContent = { Text(stringResource(page.titleRes)) },
                            colors = RowColors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusRing(shape = MaterialTheme.shapes.medium, scaleOnFocus = 1.0f)
                                .clickable { onSelect(page) },
                        )
                    }
                }
            }
            return@LazyColumn
        }
        HubGroups.forEach { (groupTitle, categories) ->
            item(key = groupTitle) {
                SettingsGroup(stringResource(groupTitle)) {
                    categories.forEachIndexed { index, category ->
                        if (index > 0) GroupDivider()
                        HubCategoryRow(
                            category = category,
                            selected = category == selected,
                            onClick = { onSelect(category) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HubCategoryRow(category: SettingsCategory, selected: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ListItem(
        leadingContent = {
            Icon(
                imageVector = category.icon,
                contentDescription = null,
                tint = if (selected) colors.primary else colors.onSurfaceVariant,
            )
        },
        headlineContent = {
            Text(
                stringResource(category.titleRes),
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (selected) colors.primary else colors.onSurface,
            )
        },
        supportingContent = {
            Text(
                stringResource(category.subtitleRes),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = if (selected) null else ({
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
            )
        }),
        colors = if (selected) ListItemDefaults.colors(containerColor = colors.primaryContainer.copy(alpha = 0.28f)) else RowColors,
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusRing(shape = MaterialTheme.shapes.medium, scaleOnFocus = 1.0f)
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp),
    )
}

@Composable
private fun PlaybackPlayerSection() {
    val ctx = LocalContext.current
    var builtIn by remember { mutableStateOf(BuiltInPlayer.enabled(ctx)) }
    SettingsGroup(stringResource(R.string.settings_group_player)) {
        ChoiceSetting(
            title = stringResource(R.string.settings_video_player),
            supporting = if (builtIn) {
                stringResource(R.string.settings_player_builtin_sub)
            } else {
                stringResource(R.string.settings_player_external_sub)
            },
            options = Policy.settings.builtInPlayer.options.withLocalizedLabels(Policy.settings.builtInPlayer.optionLabels),
            selected = builtIn,
            onSelect = { builtIn = it; BuiltInPlayer.setEnabled(ctx, it) },
        )
        if (builtIn) {
            GroupDivider()
            var remember by remember { mutableStateOf(BuiltInPlayer.rememberBrightness(ctx)) }
            ChoiceSetting(
                title = stringResource(R.string.settings_remember_brightness),
                supporting = if (remember) {
                    stringResource(R.string.settings_remember_brightness_on)
                } else {
                    stringResource(R.string.settings_remember_brightness_off)
                },
                options = listOf(false to stringResource(R.string.settings_off), true to stringResource(R.string.settings_on)),
                selected = remember,
                onSelect = { remember = it; BuiltInPlayer.setRememberBrightness(ctx, it) },
            )
        }
    }
}

@Composable
private fun PlaybackAddingSection(
    state: UiState,
    onDirectPlayDefault: (Boolean) -> Unit,
    onIdleDropMinutes: (Int) -> Unit,
    onPlaybackMethod: (PlaybackMethod) -> Unit,
) {
    SettingsGroup(stringResource(R.string.settings_group_adding)) {
        ChoiceSetting(
            title = stringResource(R.string.settings_when_adding),
            supporting = if (state.directPlayDefault) {
                stringResource(R.string.settings_when_adding_direct)
            } else {
                stringResource(R.string.settings_when_adding_download)
            },
            options = Policy.settings.directPlayDefault.options.withLocalizedLabels(Policy.settings.directPlayDefault.optionLabels),
            selected = state.directPlayDefault,
            onSelect = onDirectPlayDefault,
        )
        GroupDivider()
        ChoiceSetting(
            title = stringResource(R.string.settings_idle_direct_play),
            supporting = stringResource(R.string.settings_idle_direct_play_sub),
            options = Policy.settings.idleDropMinutes.options.withLocalizedLabels(Policy.settings.idleDropMinutes.optionLabels),
            selected = state.idleDropMinutes,
            onSelect = onIdleDropMinutes,
        )
        GroupDivider()
        ChoiceSetting(
            title = stringResource(R.string.settings_how_players),
            supporting = if (state.playbackMethod == PlaybackMethod.CONTENT_URI) {
                stringResource(R.string.settings_how_players_file)
            } else {
                stringResource(R.string.settings_how_players_stream)
            },
            options = Policy.settings.playbackMethod.options.map(PlaybackMethod::valueOf)
                .withLocalizedLabels(Policy.settings.playbackMethod.optionLabels),
            selected = state.playbackMethod,
            onSelect = onPlaybackMethod,
        )
    }
}

@Composable
private fun PlaybackPowerSection(
    state: UiState,
    onPauseOnLowBattery: (Boolean) -> Unit,
) {
    SettingsGroup(stringResource(R.string.settings_group_power)) {
        SwitchSetting(
            title = stringResource(R.string.settings_pause_battery),
            supporting = if (state.batteryPaused) {
                stringResource(R.string.settings_pause_battery_now, Policy.settings.pauseOnLowBattery.batteryPercent)
            } else {
                stringResource(R.string.settings_pause_battery_sub, Policy.settings.pauseOnLowBattery.batteryPercent)
            },
            checked = state.pauseOnLowBattery,
            onCheckedChange = onPauseOnLowBattery,
        )
    }
}

@Composable
private fun AppearanceLibrarySection(
    state: UiState,
    isTv: Boolean,
    onHomeLayout: (HomeLayout) -> Unit,
    onNoLibrary: (Boolean) -> Unit,
) {
    SettingsGroup(stringResource(R.string.settings_group_library)) {
        if (!isTv) {
            ChoiceSetting(
                title = stringResource(R.string.settings_home_layout),
                supporting = when (state.homeLayout) {
                    HomeLayout.Big -> stringResource(R.string.settings_home_big_sub)
                    HomeLayout.Small -> stringResource(R.string.settings_home_small_sub)
                },
                options = listOf(HomeLayout.Big to stringResource(R.string.layout_big), HomeLayout.Small to stringResource(R.string.layout_small)),
                selected = state.homeLayout,
                onSelect = onHomeLayout,
                segmented = true,
            )
            GroupDivider()
        }
        SwitchSetting(
            title = stringResource(R.string.settings_no_library),
            supporting = stringResource(R.string.settings_no_library_sub),
            checked = state.noLibrary,
            onCheckedChange = onNoLibrary,
        )
    }
}

@Composable
private fun AppearanceThemeSection(
    state: UiState,
    onDarkTheme: (Boolean) -> Unit,
    onDynamicColors: (Boolean) -> Unit,
    onAppTheme: (AppTheme) -> Unit,
) {
    SettingsGroup(stringResource(R.string.settings_group_theme)) {
        SwitchSetting(stringResource(R.string.settings_dark_mode), null, state.darkTheme, onDarkTheme)
        GroupDivider()
        SwitchSetting(
            title = stringResource(R.string.settings_wallpaper_colors),
            supporting = stringResource(R.string.settings_wallpaper_colors_sub),
            checked = state.dynamicColors,
            onCheckedChange = onDynamicColors,
        )
        GroupDivider()
        ChoiceSetting(
            title = stringResource(R.string.settings_palette),
            supporting = when {
                state.dynamicColors -> stringResource(R.string.settings_palette_dynamic)
                state.appTheme == AppTheme.WADA ->
                    stringResource(R.string.settings_palette_wada)
                else -> null
            },
            options = Policy.settings.appTheme.options.map(AppTheme::valueOf)
                .withLocalizedLabels(Policy.settings.appTheme.optionLabels),
            selected = state.appTheme.takeIf { !state.dynamicColors },
            enabled = !state.dynamicColors,
            onSelect = onAppTheme,
        )
    }
}

@Composable
private fun AppearanceMotionSection(
    state: UiState,
    onReducedEffects: (Boolean) -> Unit,
) {
    SettingsGroup(stringResource(R.string.settings_group_motion)) {
        SwitchSetting(stringResource(R.string.settings_reduce_motion), stringResource(R.string.settings_reduce_motion_sub), state.reducedEffects, onReducedEffects)
    }
}

@Composable
private fun StorageFolderSection(
    state: UiState,
    onPickFolder: () -> Unit,
    onClearFolder: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val storageKnown = state.freeBytes >= 0L
    val totalStorage = (state.managedBytes + state.freeBytes).coerceAtLeast(1L)
    val storageFraction = if (storageKnown) {
        (state.managedBytes.toFloat() / totalStorage.toFloat()).coerceIn(0f, 1f)
    } else 0f
    SettingsGroup(stringResource(R.string.settings_group_folder)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.settings_save_folder), style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                    Text(state.storageFolderName, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                OutlinedButton(onClick = onPickFolder, contentPadding = CompactButtonPadding) { Text(stringResource(R.string.action_change)) }
            }
            if (storageKnown) {
                LinearProgressIndicator(
                    progress = { storageFraction },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(MaterialTheme.shapes.small),
                    color = colors.primary,
                    trackColor = colors.surfaceVariant,
                )
            }
            Text(
                if (storageKnown) {
                    stringResource(R.string.settings_storage_used, formatBytes(state.managedBytes), formatBytes(state.freeBytes))
                } else {
                    stringResource(R.string.settings_free_unavailable)
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (state.storageAccessWarning != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.errorContainer),
                    modifier = Modifier.fillMaxWidth(),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(state.storageAccessWarning, style = MaterialTheme.typography.bodySmall, color = colors.onErrorContainer)
                        OutlinedButton(
                            onClick = onPickFolder,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onErrorContainer),
                        ) { Text(stringResource(R.string.settings_choose_folder_again)) }
                    }
                }
            }
            if (state.hasCustomFolder) {
                TextButton(onClick = onClearFolder, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.settings_use_default_folder))
                }
            }
        }
    }
}

@Composable
private fun StorageMemorySection(
    state: UiState,
    onRamCache: (Int) -> Unit,
    onAutoRamCache: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // The slider moves freely; the engine applies the size when it is released.
    var ramStep by remember(state.ramCacheMiB, state.ramCacheAuto) {
        mutableFloatStateOf(ramCacheStepIndex(state.ramCacheMiB).toFloat())
    }
    val ramDraft = RAM_CACHE_STEPS_MIB[ramStep.roundToInt().coerceIn(RAM_CACHE_STEPS_MIB.indices)]
    SettingsGroup(stringResource(R.string.settings_group_memory)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.settings_memory_per_torrent), style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                    Text(
                        if (state.ramCacheAuto) {
                            stringResource(R.string.settings_memory_auto)
                        } else {
                            stringResource(R.string.settings_memory_manual)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                ValueBadge(formatRamCacheMiB(ramDraft))
            }
            Slider(
                value = ramStep,
                onValueChange = { ramStep = it },
                onValueChangeFinished = {
                    onRamCache(RAM_CACHE_STEPS_MIB[ramStep.roundToInt().coerceIn(RAM_CACHE_STEPS_MIB.indices)])
                },
                valueRange = 0f..RAM_CACHE_STEPS_MIB.lastIndex.toFloat(),
                steps = RAM_CACHE_STEPS_MIB.size - 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusRing(shape = MaterialTheme.shapes.small, scaleOnFocus = 1.0f)
                    .onKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                        val delta = when (ev.key) {
                            Key.DirectionLeft -> -1
                            Key.DirectionRight -> 1
                            else -> return@onKeyEvent false
                        }
                        val current = ramStep.roundToInt().coerceIn(RAM_CACHE_STEPS_MIB.indices)
                        val next = (current + delta).coerceIn(RAM_CACHE_STEPS_MIB.indices)
                        if (delta < 0 && next == current) return@onKeyEvent false
                        if (next != current) {
                            ramStep = next.toFloat()
                            onRamCache(RAM_CACHE_STEPS_MIB[next])
                        }
                        true
                    },
            )
            FilterChip(
                selected = state.ramCacheAuto,
                onClick = onAutoRamCache,
                label = { Text(stringResource(R.string.settings_auto)) },
                modifier = Modifier.tvFocusRing(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                    scaleOnFocus = 1.0f,
                ),
            )
        }
    }
}

@Composable
private fun ConnectionsSection(
    state: UiState,
    onNetworkPolicy: (TransferNetworkPolicy) -> Unit,
    onDownloadRateKiB: (Int) -> Unit,
    onMaxPeers: (Int) -> Unit,
    onMaxPeersCommit: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    SettingsCard {
        ChoiceSetting(
            title = stringResource(R.string.settings_transfer_on),
            supporting = state.networkReason?.takeIf { !state.networkAllowed }
                ?: stringResource(R.string.settings_transfer_on_sub),
            options = Policy.settings.networkPolicy.options.map(TransferNetworkPolicy::valueOf)
                .withLocalizedLabels(Policy.settings.networkPolicy.optionLabels),
            selected = state.networkPolicy,
            onSelect = onNetworkPolicy,
        )
        GroupDivider()
        ChoiceSetting(
            title = stringResource(R.string.settings_download_limit),
            supporting = null,
            options = Policy.settings.downloadRateKiB.options.withLocalizedLabels(Policy.settings.downloadRateKiB.optionLabels),
            selected = state.downloadRateKiB,
            onSelect = onDownloadRateKiB,
        )
        GroupDivider()
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        ) {
            var peersDraft by remember(state.maxPeers) { mutableStateOf(state.maxPeers.toFloat()) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.settings_peers_per_torrent), style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                    Text(
                        stringResource(R.string.settings_peers_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                ValueBadge("${peersDraft.toInt()}")
            }
            Slider(
                value = peersDraft,
                onValueChange = { peersDraft = it },
                onValueChangeFinished = {
                    onMaxPeers(peersDraft.toInt())
                    onMaxPeersCommit()
                },
                valueRange = 8f..500f,
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusRing(shape = MaterialTheme.shapes.small, scaleOnFocus = 1.0f)
                    .onKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                        val delta = when (ev.key) {
                            Key.DirectionLeft -> -1
                            Key.DirectionRight -> 1
                            else -> return@onKeyEvent false
                        }
                        val current = peersDraft.roundToInt().coerceIn(8, 500)
                        val next = (current + delta * 10).coerceIn(8, 500)
                        if (delta < 0 && next == current) return@onKeyEvent false
                        if (next != current) {
                            peersDraft = next.toFloat()
                            onMaxPeers(next)
                            onMaxPeersCommit()
                        }
                        true
                    },
            )
        }
        GroupDivider()
        SettingRow(
            title = stringResource(R.string.settings_incoming_port),
            supporting = if (state.listenPort > 0) {
                stringResource(R.string.settings_incoming_port_ready, state.listenPort)
            } else {
                stringResource(R.string.settings_incoming_port_wait)
            },
        )
    }
}

@Composable
private fun SeedingMainSection(
    state: UiState,
    onSeeding: (Boolean) -> Unit,
) {
    SettingsGroup(stringResource(R.string.settings_seeding)) {
        SwitchSetting(
            title = stringResource(R.string.settings_seed_finished),
            supporting = stringResource(R.string.settings_seed_finished_sub),
            checked = state.seedingEnabled,
            onCheckedChange = onSeeding,
        )
    }
}

@Composable
private fun SeedingLimitsSection(
    state: UiState,
    onSeedRatio: (Int) -> Unit,
    onSeedTime: (Int) -> Unit,
) {
    SettingsGroup(stringResource(R.string.settings_group_limits)) {
        ChoiceSetting(
            title = stringResource(R.string.settings_stop_ratio),
            supporting = if (state.seedRatioMilli == 0) {
                stringResource(R.string.settings_stop_ratio_never)
            } else {
                stringResource(R.string.settings_stop_ratio_sub)
            },
            options = Policy.settings.seedRatioMilli.options.withLocalizedLabels(Policy.settings.seedRatioMilli.optionLabels),
            selected = state.seedRatioMilli,
            onSelect = onSeedRatio,
        )
        GroupDivider()
        ChoiceSetting(
            title = stringResource(R.string.settings_or_after),
            supporting = if (state.seedTimeMinutes == 0) {
                stringResource(R.string.settings_or_after_never)
            } else {
                null
            },
            options = Policy.settings.seedTimeMinutes.options.withLocalizedLabels(Policy.settings.seedTimeMinutes.optionLabels),
            selected = state.seedTimeMinutes,
            onSelect = onSeedTime,
        )
    }
}

@Composable
private fun SeedingConditionsSection(
    state: UiState,
    onSeedWiFi: (Boolean) -> Unit,
    onSeedCharging: (Boolean) -> Unit,
) {
    SettingsGroup(stringResource(R.string.settings_when_to_seed)) {
        SwitchSetting(stringResource(R.string.settings_wifi_only), null, state.seedWiFiOnly, onSeedWiFi)
        GroupDivider()
        SwitchSetting(stringResource(R.string.settings_charging_only), null, state.seedChargingOnly, onSeedCharging)
    }
}

@Composable
private fun MaintenanceBackupSection(
    onExport: () -> Unit,
    onImport: () -> Unit,
) {
    SettingsGroup(stringResource(R.string.settings_group_backup)) {
        SettingRow(
            title = stringResource(R.string.settings_export),
            supporting = stringResource(R.string.settings_export_sub),
            onClick = onExport,
        )
        GroupDivider()
        SettingRow(
            title = stringResource(R.string.settings_import),
            supporting = stringResource(R.string.settings_import_sub),
            onClick = onImport,
        )
    }
}

@Composable
private fun MaintenanceRoutineSection(
    state: UiState,
    onCleanup: () -> Unit,
    onStopAll: () -> Unit,
    onStopAllAndExit: () -> Unit,
) {
    val reclaimable = state.cacheBytes +
        (state.nativeCacheSummary?.categories?.sumOf { it.reclaimableBytes } ?: 0L)
    val hasActiveTransfers = state.library.any { it.engineId != null && !it.isDeleting }

    SettingsGroup(stringResource(R.string.settings_group_routine)) {
        SettingRow(
            title = stringResource(R.string.settings_clear_cache),
            supporting = stringResource(R.string.settings_clear_cache_sub, formatBytes(reclaimable)),
            enabled = reclaimable > 0L,
            onClick = onCleanup,
        )
        GroupDivider()
        SettingRow(
            title = stringResource(R.string.settings_stop_all),
            supporting = stringResource(R.string.settings_stop_all_sub),
            enabled = hasActiveTransfers,
            onClick = onStopAll,
        )
        GroupDivider()
        SettingRow(
            title = stringResource(R.string.settings_shut_down),
            supporting = stringResource(R.string.settings_shut_down_sub),
            onClick = onStopAllAndExit,
        )
    }
}

@Composable
private fun MaintenanceDangerSection(onClearAll: () -> Unit) {
    SettingsGroup(stringResource(R.string.settings_group_danger)) {
        SettingRow(
            title = stringResource(R.string.settings_delete_all),
            supporting = stringResource(R.string.settings_delete_all_sub),
            onClick = onClearAll,
        )
    }
}

@Composable
private fun ExperimentalSection(state: UiState, onAntiDpi: (Boolean) -> Unit) {
    SettingsCard {
        SwitchSetting(
            title = stringResource(R.string.settings_anti_dpi),
            supporting = when {
                !state.antiDpiEnabled ->
                    stringResource(R.string.settings_anti_dpi_off)
                state.bypassStatus?.error != null -> stringResource(R.string.settings_anti_dpi_error, state.bypassStatus.error ?: "")
                state.bypassStatus?.active == true ->
                    stringResource(R.string.settings_anti_dpi_on)
                else -> stringResource(R.string.settings_anti_dpi_starting)
            },
            checked = state.antiDpiEnabled,
            onCheckedChange = onAntiDpi,
        )
    }
}

@Composable
private fun AboutSection() {
    val uri = LocalUriHandler.current
    SettingsCard {
        SettingRow(
            title = stringResource(R.string.settings_privacy),
            supporting = stringResource(R.string.settings_privacy_sub),
            onClick = { runCatching { uri.openUri(PRIVACY_POLICY_URL) } },
        )
        GroupDivider()
        SettingRow(
            title = stringResource(R.string.settings_source),
            supporting = stringResource(R.string.settings_source_sub),
            onClick = { runCatching { uri.openUri(SOURCE_CODE_URL) } },
        )
        GroupDivider()
        SettingRow(
            title = stringResource(R.string.settings_licenses),
            supporting = stringResource(R.string.settings_licenses_sub),
            onClick = { runCatching { uri.openUri(NOTICES_URL) } },
        )
        GroupDivider()
        SettingRow(title = stringResource(R.string.settings_version), supporting = stringResource(R.string.settings_version_value, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
    }
}

private val CompactButtonPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)

private val RowColors
    @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

/** Quiet Material 3 card container for a group of settings. */
@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = MaterialTheme.shapes.large,
        content = content,
    )
}

/** A titled surface of related settings — quiet label, soft card, no nested chrome. */
@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp),
        )
        SettingsCard(content)
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
    )
}

@Composable
private fun SettingText(
    title: String,
    supporting: String?,
    modifier: Modifier = Modifier,
    titleColor: Color = Color.Unspecified,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (titleColor == Color.Unspecified) colors.onSurface else titleColor,
        )
        if (!supporting.isNullOrBlank()) {
            Text(supporting, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

/** A setting with an optional control at the end; the whole row is tappable when [onClick] is set. */
@Composable
private fun SettingRow(
    title: String,
    supporting: String? = null,
    titleColor: Color = Color.Unspecified,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val resolvedTitleColor = if (titleColor == Color.Unspecified) colors.onSurface else titleColor
    ListItem(
        headlineContent = {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) resolvedTitleColor else colors.onSurface.copy(alpha = 0.38f),
            )
        },
        supportingContent = supporting?.takeIf { it.isNotBlank() }?.let {
            {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (enabled) colors.onSurfaceVariant else colors.onSurface.copy(alpha = 0.38f),
                )
            }
        },
        trailingContent = trailing,
        colors = RowColors,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier
                    .tvFocusRing(shape = MaterialTheme.shapes.medium, scaleOnFocus = 1.0f)
                    .clickable(enabled = enabled, onClick = onClick)
                else Modifier
            )
            .heightIn(min = 56.dp),
    )
}

/** Tapping anywhere on the row flips the switch. */
@Composable
private fun SwitchSetting(title: String, supporting: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        },
        supportingContent = supporting?.takeIf { it.isNotBlank() }?.let {
            {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = null)
        },
        colors = RowColors,
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusRing(shape = MaterialTheme.shapes.medium, scaleOnFocus = 1.0f)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 56.dp),
    )
}

/** One choice from a short list — segmented for two options, chips otherwise. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChoiceSetting(
    title: String,
    supporting: String?,
    options: List<Pair<T, String>>,
    selected: T?,
    enabled: Boolean = true,
    segmented: Boolean = false,
    onSelect: (T) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SettingText(title, supporting)
        if (segmented && options.size in 2..5) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                options.forEachIndexed { index, (value, label) ->
                    SegmentedButton(
                        selected = selected == value,
                        onClick = { if (enabled) onSelect(value) },
                        enabled = enabled,
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                        modifier = Modifier.tvFocusRing(
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                            scaleOnFocus = 1.0f,
                        ),
                    ) {
                        Text(label)
                    }
                }
            }
        } else {
            FlowRow(
                modifier = Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEach { (value, label) ->
                    FilterChip(
                        selected = selected == value,
                        enabled = enabled,
                        onClick = { onSelect(value) },
                        label = { Text(label) },
                        modifier = Modifier.tvFocusRing(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                            scaleOnFocus = 1.0f,
                        ),
                    )
                }
            }
        }
    }
}

/** The current value of a slider. */
@Composable
private fun ValueBadge(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

private const val PRIVACY_POLICY_URL = "https://github.com/karmugilen/torrent-player/blob/v2.8.3/PRIVACY.md"
private const val SOURCE_CODE_URL = "https://github.com/karmugilen/torrent-player"
private const val NOTICES_URL = "https://github.com/karmugilen/torrent-player/blob/v2.8.3/NOTICE.md"
