package webtor.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

internal val PLAYER_SPEEDS = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0)
internal val SLEEP_MINUTES = listOf(15, 30, 45, 60)

/** Sleep timer choice: minutes from now, or when the video playing now ends. */
internal sealed interface Sleep {
    data class At(val minutes: Int, val elapsedMs: Long) : Sleep
    data object EndOfVideo : Sleep
}

/** How subtitles are drawn. Size and height are kept; delay belongs to the video playing now. */
internal data class SubtitleLook(val size: Int = 100, val height: Int = 0, val delayMs: Int = 0) {
    fun resized(by: Int) = copy(size = (size + by).coerceIn(50, 250))
    fun raised(by: Int) = copy(height = (height + by).coerceIn(0, 60))
    fun delayed(by: Int) = copy(delayMs = (delayMs + by).coerceIn(-60_000, 60_000))

    /** mpv properties: sub-pos counts from the top, 100 is the usual place at the bottom. */
    fun mpv(): List<Pair<String, String>> = listOf(
        "sub-scale" to "%.2f".format(Locale.ROOT, size / 100.0),
        "sub-pos" to (100 - height).toString(),
        "sub-delay" to "%.3f".format(Locale.ROOT, delayMs / 1000.0),
    )

    companion object {
        private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        fun load(context: Context) = SubtitleLook(
            size = prefs(context).getInt("subtitleSize", 100).coerceIn(50, 250),
            height = prefs(context).getInt("subtitleHeight", 0).coerceIn(0, 60),
        )
        fun save(context: Context, look: SubtitleLook) {
            prefs(context).edit().putInt("subtitleSize", look.size).putInt("subtitleHeight", look.height).apply()
        }
    }
}

/** The touch guide shows once, over the first full-screen video. */
internal object GestureGuide {
    private const val KEY = "gestureGuideSeen"
    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun seen(context: Context) = prefs(context).getBoolean(KEY, false)
    fun markSeen(context: Context) { prefs(context).edit().putBoolean(KEY, true).apply() }
}

@Composable
private fun PlayerPanel(
    onDismiss: () -> Unit,
    dim: Float = 0.55f,
    align: Alignment = Alignment.Center,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }.padding(12.dp),
        contentAlignment = align,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 420.dp)
                .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.9f).dp)
                .pointerInput(Unit) { detectTapGestures { } },
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 6.dp,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun PanelTitle(icon: ImageVector, text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.width(12.dp))
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
}

@Composable
private fun Choice(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = FilterChip(
    selected = selected, onClick = onClick, label = { Text(label) },
    modifier = modifier.tvFocusRing(shape = RoundedCornerShape(8.dp)),
)

/** Speed and sleep timer in one panel; the full-screen buttons open just their own half. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpeedSleepPanel(
    showSpeed: Boolean,
    showSleep: Boolean,
    speed: Double,
    onSpeed: (Double) -> Unit,
    sleep: Sleep?,
    sleepMinutesLeft: Int?,
    onSleepMinutes: (Int?) -> Unit,
    onSleepAtEnd: () -> Unit,
    onDismiss: () -> Unit,
) = PlayerPanel(onDismiss) {
    val tv = LocalIsTv.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(showSpeed, showSleep, tv) {
        if (tv && (showSpeed || showSleep)) runCatching { firstFocus.requestFocus() }
    }
    if (showSpeed) {
        val focusSpeed = PLAYER_SPEEDS.firstOrNull { it == speed } ?: 1.0
        PanelTitle(Icons.Filled.Speed, stringResource(R.string.player_speed))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PLAYER_SPEEDS.forEach { x ->
                Choice(
                    label = if (x == 1.0) stringResource(R.string.player_speed_normal) else speedLabel(x),
                    selected = speed == x,
                    modifier = if (x == focusSpeed) Modifier.focusRequester(firstFocus) else Modifier,
                ) { onSpeed(x); onDismiss() }
            }
        }
    }
    if (showSpeed && showSleep) Spacer(Modifier.height(10.dp))
    if (showSleep) {
        val focusSleep = !showSpeed
        val sleepOffFocus = focusSleep && (sleep == null || (sleep is Sleep.At && sleep.minutes !in SLEEP_MINUTES))
        PanelTitle(Icons.Filled.Bedtime, stringResource(R.string.player_sleep))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(
                label = stringResource(R.string.player_sleep_off),
                selected = sleep == null,
                modifier = if (sleepOffFocus) Modifier.focusRequester(firstFocus) else Modifier,
            ) { onSleepMinutes(null); onDismiss() }
            SLEEP_MINUTES.forEach { m ->
                Choice(
                    label = stringResource(R.string.player_sleep_min, m),
                    selected = (sleep as? Sleep.At)?.minutes == m,
                    modifier = if (focusSleep && (sleep as? Sleep.At)?.minutes == m) Modifier.focusRequester(firstFocus) else Modifier,
                ) { onSleepMinutes(m); onDismiss() }
            }
            Choice(
                label = stringResource(R.string.player_sleep_end),
                selected = sleep == Sleep.EndOfVideo,
                modifier = if (focusSleep && sleep == Sleep.EndOfVideo) Modifier.focusRequester(firstFocus) else Modifier,
            ) { onSleepAtEnd(); onDismiss() }
        }
        sleepMinutesLeft?.let {
            Text(stringResource(R.string.player_sleep_left, it), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Sits away from the subtitles and leaves the picture undimmed, so each change shows at once. */
@Composable
internal fun SubtitleLookPanel(look: SubtitleLook, compact: Boolean, onLook: (SubtitleLook) -> Unit, onDismiss: () -> Unit) =
    PlayerPanel(onDismiss, dim = 0f, align = if (compact) Alignment.BottomCenter else Alignment.TopCenter) {
        val tv = LocalIsTv.current
        val firstFocus = remember { FocusRequester() }
        LaunchedEffect(tv) { if (tv) runCatching { firstFocus.requestFocus() } }
        Stepper(stringResource(R.string.player_sub_size), "${look.size}%",
            listOf("−" to { onLook(look.resized(-10)) }, "+" to { onLook(look.resized(10)) }),
            firstButtonFocus = firstFocus)
        Stepper(stringResource(R.string.player_sub_position), "${look.height}%",
            listOf("−" to { onLook(look.raised(-5)) }, "+" to { onLook(look.raised(5)) }))
        val seconds = "%+.1f s".format(look.delayMs / 1000.0).takeIf { look.delayMs != 0 } ?: "0 s"
        Stepper(stringResource(R.string.player_sub_delay), seconds, listOf(
            "−1" to { onLook(look.delayed(-1000)) }, "−" to { onLook(look.delayed(-100)) },
            "+" to { onLook(look.delayed(100)) }, "+1" to { onLook(look.delayed(1000)) },
        ))
        Text(stringResource(R.string.player_sub_delay_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { onLook(SubtitleLook()) }, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) {
                Text(stringResource(R.string.player_sub_reset))
            }
            TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) {
                Text(stringResource(R.string.player_done))
            }
        }
    }

@Composable
private fun Stepper(
    name: String,
    value: String,
    steps: List<Pair<String, () -> Unit>>,
    firstButtonFocus: FocusRequester? = null,
) {
    val less = stringResource(R.string.player_less, name)
    val more = stringResource(R.string.player_moreof, name)
    @Composable
    fun Step(step: Pair<String, () -> Unit>, spoken: String, focus: FocusRequester? = null) = FilledTonalButton(
        onClick = step.second,
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier.size(48.dp)
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .tvFocusRing(shape = RoundedCornerShape(24.dp))
            .semantics { contentDescription = spoken },
    ) { Text(step.first, style = MaterialTheme.typography.titleMedium) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        val half = steps.size / 2
        steps.take(half).forEachIndexed { idx, s -> Step(s, less, if (idx == 0) firstButtonFocus else null) }
        Text(value, Modifier.width(60.dp), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        steps.drop(half).forEach { Step(it, more) }
    }
}

/** Swallows every touch. A tap shows the unlock button for three seconds. */
@Composable
internal fun TouchLockLayer(nudge: Int, onUnlock: () -> Unit) {
    var taps by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(true) }
    LaunchedEffect(taps, nudge) { shown = true; delay(3000); shown = false }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { taps++ } }) {
        if (shown) Button(
            onClick = onUnlock,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp).heightIn(min = 52.dp),
        ) {
            Icon(Icons.Filled.Lock, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.player_locked_hint) + " · " + stringResource(R.string.player_unlock))
        }
    }
}

@Composable
internal fun GestureGuideLayer(onDone: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.82f)).pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(stringResource(R.string.guide_title), color = Color.White, style = MaterialTheme.typography.titleLarge)
            listOf(
                Icons.Filled.TouchApp to R.string.guide_double,
                Icons.Filled.FastForward to R.string.guide_hold,
                Icons.Filled.SwapHoriz to R.string.guide_seek,
                Icons.Filled.SwapVert to R.string.guide_levels,
            ).forEach { (icon, text) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = Color.White, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(stringResource(text), color = Color.White, style = MaterialTheme.typography.bodyLarge)
                }
            }
            Button(onClick = onDone, modifier = Modifier.align(Alignment.End).clip(RoundedCornerShape(24.dp))) {
                Text(stringResource(R.string.guide_ok))
            }
        }
    }
}

internal fun speedLabel(x: Double) = (if (x % 1.0 == 0.0) x.toInt().toString() else x.toString()) + "×"

internal fun minutesLeft(sleep: Sleep?, nowElapsedMs: Long): Int? =
    (sleep as? Sleep.At)?.let { ((it.elapsedMs - nowElapsedMs) / 60_000.0).roundToInt().coerceAtLeast(1) }
