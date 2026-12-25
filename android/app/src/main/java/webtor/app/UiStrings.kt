package webtor.app

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

@Composable
fun LibraryFilter.displayLabel(): String = stringResource(
    when (this) {
        LibraryFilter.ALL -> R.string.filter_all
        LibraryFilter.ACTIVE -> R.string.filter_active
        LibraryFilter.READY -> R.string.filter_ready
        LibraryFilter.NEEDS_ATTENTION -> R.string.filter_attention
    },
)

@Composable
fun LibraryFilter.displayEmptyTitle(): String = stringResource(
    when (this) {
        LibraryFilter.ALL -> R.string.empty_no_downloads
        LibraryFilter.ACTIVE -> R.string.empty_no_active
        LibraryFilter.READY -> R.string.empty_no_ready
        LibraryFilter.NEEDS_ATTENTION -> R.string.empty_no_attention
    },
)

@Composable
fun LibrarySort.displayLabel(): String = stringResource(
    when (this) {
        LibrarySort.RECENT -> R.string.sort_recent
        LibrarySort.NAME -> R.string.sort_name
        LibrarySort.PROGRESS -> R.string.sort_progress
        LibrarySort.STATUS -> R.string.sort_status
    },
)

@Composable
fun PlayerAspect.displayLabel(): String = stringResource(labelRes)

@Composable
fun PlayerAspect.displayDetail(): String = stringResource(detailRes)

@get:StringRes
val PlayerAspect.labelRes: Int
    get() = when (this) {
        PlayerAspect.FIT -> R.string.aspect_fit
        PlayerAspect.CROP -> R.string.aspect_crop
        PlayerAspect.STRETCH -> R.string.aspect_stretch
        PlayerAspect.R16_9 -> R.string.aspect_16_9
        PlayerAspect.R4_3 -> R.string.aspect_4_3
    }

@get:StringRes
val PlayerAspect.detailRes: Int
    get() = when (this) {
        PlayerAspect.FIT -> R.string.aspect_fit_detail
        PlayerAspect.CROP -> R.string.aspect_crop_detail
        PlayerAspect.STRETCH -> R.string.aspect_stretch_detail
        PlayerAspect.R16_9 -> R.string.aspect_16_9_detail
        PlayerAspect.R4_3 -> R.string.aspect_4_3_detail
    }

@Composable
fun TrackerDnsMode.displayLabel(): String = stringResource(
    when (this) {
        TrackerDnsMode.System -> R.string.dns_system
        TrackerDnsMode.Cloudflare -> R.string.dns_cloudflare
        TrackerDnsMode.Google -> R.string.dns_google
        TrackerDnsMode.Quad9 -> R.string.dns_quad9
        TrackerDnsMode.AdGuard -> R.string.dns_adguard
        TrackerDnsMode.CustomDns -> R.string.dns_custom
        TrackerDnsMode.CustomDoh -> R.string.dns_custom_doh
    },
)

@Composable
fun localizeOption(english: String): String = when (english) {
    "Built-in" -> stringResource(R.string.player_builtin)
    "External app" -> stringResource(R.string.player_external)
    "Download" -> stringResource(R.string.option_download)
    "Direct Play" -> stringResource(R.string.option_direct_play)
    "Off" -> stringResource(R.string.settings_off)
    "On" -> stringResource(R.string.settings_on)
    "5 min" -> stringResource(R.string.option_idle_5)
    "15 min" -> stringResource(R.string.time_15_min)
    "30 min" -> stringResource(R.string.option_idle_30)
    "Stream" -> stringResource(R.string.option_stream)
    "File proxy" -> stringResource(R.string.option_file_proxy)
    "Any network" -> stringResource(R.string.network_any)
    "Wi-Fi" -> stringResource(R.string.network_wifi)
    "Unmetered" -> stringResource(R.string.network_unmetered)
    "None" -> stringResource(R.string.limit_none)
    "1 MB/s" -> stringResource(R.string.limit_1mbs)
    "4 MB/s" -> stringResource(R.string.limit_4mbs)
    "8 MB/s" -> stringResource(R.string.limit_8mbs)
    "0.5×" -> stringResource(R.string.ratio_half)
    "1×" -> stringResource(R.string.ratio_1x)
    "2×" -> stringResource(R.string.ratio_2x)
    "∞" -> stringResource(R.string.ratio_infinite)
    "1 hour" -> stringResource(R.string.time_1_hour)
    "3 hours" -> stringResource(R.string.time_3_hours)
    "Forever" -> stringResource(R.string.time_forever)
    "AMOLED black" -> stringResource(R.string.theme_amoled)
    "Aero" -> stringResource(R.string.theme_aero)
    "Antiquity" -> stringResource(R.string.theme_antiquity)
    "Retro" -> stringResource(R.string.theme_retro)
    "Wada" -> stringResource(R.string.theme_wada)
    else -> english
}

@Composable
fun <T> List<T>.withLocalizedLabels(englishLabels: List<String>): List<Pair<T, String>> =
    zip(englishLabels).map { (value, label) -> value to localizeOption(label) }

@Composable
fun DownloadEntry.displayStateLabel(): String {
    val res = when (stateLabel()) {
        "Removing…" -> R.string.state_removing
        "Pausing…" -> R.string.state_pausing
        "Stopping…" -> R.string.state_stopping
        "Preparing…" -> R.string.state_preparing
        "Stopped" -> R.string.state_stopped
        "Direct Play · resting" -> R.string.state_direct_play_resting
        "Paused" -> R.string.state_paused
        "Needs attention" -> R.string.state_needs_attention
        "Waiting for peers" -> R.string.state_waiting_peers
        "Seeding" -> R.string.state_seeding
        "Complete" -> R.string.state_complete
        "Checking saved data" -> R.string.state_checking
        "Direct Play" -> R.string.state_direct_play
        "Downloading" -> R.string.state_downloading
        else -> return stateLabel()
    }
    return stringResource(res)
}

@Composable
fun displayTypeLabel(name: String, path: String): String = stringResource(
    when (detailTypeLabel(name, path)) {
        "Video" -> R.string.type_video
        "Subtitle" -> R.string.type_subtitle
        "Audio" -> R.string.type_audio
        else -> R.string.type_other
    },
)

/** [prefetchStatus] in the user's language and plain words. */
@Composable
fun displayPrefetchStatus(draft: PrepareDraft?): String? {
    val text = prefetchStatus(draft) ?: return null
    val peers = draft?.torrent?.numPeers ?: 0
    return when {
        text.startsWith("Files ready") -> stringResource(R.string.add_files_ready, formatPeers(peers))
        peers > 0 -> stringResource(R.string.add_connecting, formatPeers(peers))
        else -> stringResource(R.string.add_finding)
    }
}

@Composable
fun DownloadEntry.displayLeftOff(): String? {
    val file = resumeFile() ?: return null
    val leftOff = stringResource(R.string.left_off_at, playbackTime(file.playbackPositionMs))
    return if (hasMultipleVideos()) "$leftOff · ${fileTitle(file.name)}" else leftOff
}

@Composable
internal fun displayUpNext(preload: webtor.core.NextPreload?, fileIndex: Int): String? = when {
    preload == null || preload.fileIndex != fileIndex -> null
    preload.ready -> stringResource(R.string.file_next_ready)
    preload.active -> stringResource(R.string.file_next_loading)
    else -> stringResource(R.string.file_next_later)
}
