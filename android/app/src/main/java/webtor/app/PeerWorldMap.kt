package webtor.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telephony.TelephonyManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import webtor.core.PeerConnection

private data class MapCountry(
    val code: String,
    val name: String,
    val longitude: Float,
    val latitude: Float,
    val rings: List<List<Offset>>,
)

private const val COLS = 120
private const val ROWS = 48
private const val LEVELS = 6
private const val NORTH = 84f
private const val DEGREES = 360f / COLS

// Equirectangular projection without the empty poles; markers are country label points, not GPS fixes.
private fun project(longitude: Float, latitude: Float, size: Size): Offset =
    Offset((longitude + 180f) / 360f * size.width, (NORTH - latitude) / (ROWS * DEGREES) * size.height)

/** The world as a grid of dots: which country each dot is in, or -1 for sea. */
private class DotMap(val owner: IntArray, val cells: Map<String, List<Int>>) {
    // Reused by every drawing.
    val sky = DotLevels(LEVELS)
    val ground = DotLevels(LEVELS)
    val lit = DotLevels(3)
    val quiet = DotLevels(1)
    val busy = DotLevels(LEVELS)
    private val routes = HashMap<Pair<Int, Int>, List<Int>>()

    fun center(country: MapCountry): Int {
        val x = ((country.longitude + 180f) / DEGREES).toInt().coerceIn(0, COLS - 1)
        val y = ((NORTH - country.latitude) / DEGREES).toInt().coerceIn(0, ROWS - 1)
        return y * COLS + x
    }

    fun route(from: Int, to: Int): List<Int> = routes.getOrPut(from to to) {
        val x0 = (from % COLS).toFloat(); val y0 = (from / COLS).toFloat()
        val x1 = (to % COLS).toFloat(); val y1 = (to / COLS).toFloat()
        val lift = hypot(x1 - x0, y1 - y0) * 0.22f
        val steps = (hypot(x1 - x0, y1 - y0) * 2).toInt().coerceAtLeast(1)
        (0..steps).map { i ->
            val p = i / steps.toFloat()
            val x = (x0 + (x1 - x0) * p).roundToInt().coerceIn(0, COLS - 1)
            val y = (y0 + (y1 - y0) * p - lift * 4 * p * (1 - p)).roundToInt().coerceIn(0, ROWS - 1)
            y * COLS + x
        }.distinct()
    }

    companion object {
        fun of(countries: List<MapCountry>): DotMap {
            val owner = IntArray(COLS * ROWS) { -1 }
            countries.forEachIndexed { index, country ->
                country.rings.forEach { ring ->
                    val left = ring.minOf { it.x }; val right = ring.maxOf { it.x }
                    val low = ring.minOf { it.y }; val high = ring.maxOf { it.y }
                    for (y in 0 until ROWS) {
                        val latitude = NORTH - (y + 0.5f) * DEGREES
                        if (latitude < low || latitude > high) continue
                        for (x in 0 until COLS) {
                            val longitude = (x + 0.5f) * DEGREES - 180f
                            if (longitude in left..right && inside(ring, longitude, latitude)) owner[y * COLS + x] = index
                        }
                    }
                }
            }
            val cells = owner.indices.filter { owner[it] >= 0 }.groupBy { countries[owner[it]].code }
            return DotMap(owner, cells)
        }

        private fun inside(ring: List<Offset>, x: Float, y: Float): Boolean {
            var hit = false
            var j = ring.lastIndex
            for (i in ring.indices) {
                val a = ring[i]; val b = ring[j]
                if ((a.y > y) != (b.y > y) && abs(a.x - b.x) < 180f && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) hit = !hit
                j = i
            }
            return hit
        }
    }
}

private class World(val countries: List<MapCountry>, val dots: DotMap)

/** The world file, read and turned into dots once per app run. */
private object WorldFile {
    @Volatile var ready: World? = null
    private val once = Mutex()

    suspend fun load(context: Context): World? = withContext(Dispatchers.Default) {
        once.withLock {
            ready ?: runCatching {
                val json = context.assets.open("world-map.json").bufferedReader().use { JSONArray(it.readText()) }
                val countries = List(json.length()) { index ->
                    val country = json.getJSONObject(index)
                    val rings = country.getJSONArray("rings")
                    MapCountry(
                        country.getString("code"), country.getString("name"),
                        country.getDouble("longitude").toFloat(), country.getDouble("latitude").toFloat(),
                        List(rings.length()) { ringIndex ->
                            val ring = rings.getJSONArray(ringIndex)
                            List(ring.length()) { pointIndex ->
                                val point = ring.getJSONArray(pointIndex)
                                Offset(point.getDouble(0).toFloat(), point.getDouble(1).toFloat())
                            }
                        },
                    )
                }
                World(countries, DotMap.of(countries))
            }.getOrNull()?.also { ready = it }
        }
    }
}

/** Gets the map ready before its tab is opened. */
internal suspend fun preloadWorldMap(context: Context) { WorldFile.load(context.applicationContext) }

/** Country of the mobile network or SIM; null on devices without one, and then no routes are drawn. */
private fun networkCountry(context: Context): String? = runCatching {
    val phone = context.getSystemService(TelephonyManager::class.java)
    phone.networkCountryIso.ifBlank { phone.simCountryIso }.uppercase(Locale.ROOT).ifBlank { null }
}.getOrNull()

@Composable
fun PeerWorldMap(peers: List<PeerConnection>, activity: Map<String, Boolean> = emptyMap()) {
    val context = LocalContext.current
    var world by remember { mutableStateOf(WorldFile.ready) }
    var loadFailed by remember { mutableStateOf(false) }
    var selectedCode by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (world == null) world = WorldFile.load(context)
        loadFailed = world == null
    }
    val countries = world?.countries
    val colors = MaterialTheme.colorScheme
    val counts = remember(peers) { peers.mapNotNull { it.country }.groupingBy { it }.eachCount() }
    val mapped = remember(countries, counts) { countries.orEmpty().filter { it.code in counts } }
    val home = remember { networkCountry(context) }
    // Countries with bytes moving in the last second: true towards this phone, false away from it.
    val flows = remember(peers, activity) {
        peers.filter { it.country != null && it.connectionKey() in activity }
            .groupBy { it.country!! }.mapValues { (_, from) -> from.any { activity[it.connectionKey()] == true } }
    }
    val clock = rememberDotClock(moving = mapped.isNotEmpty())
    val moving = !LocalReducedEffects.current
    val locatedCount = remember(mapped, counts) { mapped.sumOf { counts[it.code] ?: 0 } }
    val unknown = peers.size - locatedCount
    val summary = remember(mapped, counts) {
        mapped.sortedByDescending { counts[it.code] }.joinToString { "${it.name}: ${counts[it.code]}" }
    }
    val spoken = stringResource(R.string.map_cd, summary, unknown)
    Box(
        Modifier.fillMaxWidth().aspectRatio(COLS.toFloat() / ROWS)
            .clip(MaterialTheme.shapes.medium)
            .background(colors.surfaceContainerLowest)
            .semantics { contentDescription = spoken }
            .pointerInput(mapped) {
                detectTapGestures { tap ->
                    val dimensions = Size(size.width.toFloat(), size.height.toFloat())
                    val nearest = mapped.minByOrNull { (project(it.longitude, it.latitude, dimensions) - tap).getDistanceSquared() }
                    selectedCode = nearest?.takeIf {
                        (project(it.longitude, it.latitude, dimensions) - tap).getDistance() < 24.dp.toPx()
                    }?.code
                }
            },
    ) {
    // Sea and land, in a few brightness steps. Cached across 1 Hz peer recompositions so the
    // 5,760 trig calls only run when the world map, theme colors, or canvas size changes.
    val dots = world?.dots
    val skyColor = colors.primary
    val groundColor = colors.onSurfaceVariant
    val staticMapCache = remember(dots, skyColor, groundColor) {
        Modifier.drawWithCache {
            val step = size.width / COLS
            if (dots != null) {
                dots.sky.clear()
                dots.ground.clear()
                for (y in 0 until ROWS) for (x in 0 until COLS) {
                    val cloud = (sin(x * 0.13f + y * 0.21f) + sin(x * 0.07f - y * 0.29f)) / 4f + 0.5f
                    (if (dots.owner[y * COLS + x] < 0) dots.sky else dots.ground)
                        .add(cloud, (x + 0.5f) * step, (y + 0.5f) * step)
                }
            }
            onDrawBehind {
                if (dots == null) return@onDrawBehind
                dots.sky.flush(this, skyColor, { 0.05f + 0.17f * it }, { step * (0.3f + 0.2f * it) })
                dots.ground.flush(this, groundColor, { 0.38f + 0.22f * it }, { step * 0.68f })
            }
        }
    }
    Spacer(
        Modifier.matchParentSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .then(staticMapCache),
    )
    Canvas(Modifier.matchParentSize()) {
        val map = world?.dots ?: return@Canvas
        val step = size.width / COLS
        val t = clock.value
        fun at(cell: Int) = Offset((cell % COLS + 0.5f) * step, (cell / COLS + 0.5f) * step)
        fun dot(cell: Int, color: Color, width: Float) = drawCircle(color, step * width / 2, at(cell))

        // Countries with peers glow, and a ring of dots spreads out from each.
        mapped.forEach { country ->
            val center = map.center(country)
            val tone = if (country.code == selectedCode) colors.tertiary else colors.primary
            map.lit.clear()
            map.cells[country.code].orEmpty().forEach { cell ->
                map.lit.add((dotShimmer(t, cell % COLS, cell / COLS) - 0.7f) / 0.3f, (cell % COLS + 0.5f) * step, (cell / COLS + 0.5f) * step)
            }
            map.lit.flush(this, tone, { 0.7f + 0.2f * it }, { step * 0.82f })
            if (moving) {
                val phase = (t / 2.6f + country.longitude / 90f).mod(1f)
                val reach = 1f + phase * 7f
                val cx = center % COLS
                val cy = center / COLS
                for (y in maxOf(0, cy - 8)..minOf(ROWS - 1, cy + 8)) for (x in maxOf(0, cx - 8)..minOf(COLS - 1, cx + 8)) {
                    val off = abs(hypot((x - cx).toFloat(), (y - cy).toFloat()) - reach)
                    if (off < 0.6f) dot(y * COLS + x, tone.copy(alpha = (1f - phase) * 0.7f), 0.8f)
                }
            }
            val many = (counts[country.code] ?: 1).coerceAtMost(12)
            drawCircle(tone.copy(alpha = 0.25f), step * (1.3f + many * 0.09f), at(center))
            drawCircle(tone, step * (0.7f + many * 0.05f), at(center))
        }

        // Routes: grid dots along an arc to this phone's country, with a bright train on the ones carrying data.
        val base = countries?.firstOrNull { it.code == home } ?: return@Canvas
        val end = map.center(base)
        map.quiet.clear()
        map.busy.clear()
        mapped.forEach { country ->
            if (country.code == home) return@forEach
            val route = map.route(map.center(country), end)
            val inbound = flows[country.code]
            route.forEachIndexed { index, cell ->
                val head = if (inbound == true) index else route.size - 1 - index
                val behind = (t * 14f - head).mod(12f)
                val glow = if (inbound == null || !moving) 0f else (1f - behind / 5f).coerceAtLeast(0f)
                (if (inbound == null) map.quiet else map.busy).add(glow, (cell % COLS + 0.5f) * step, (cell / COLS + 0.5f) * step)
            }
        }
        map.quiet.flush(this, colors.tertiary, { 0.16f }, { step * 0.42f })
        map.busy.flush(this, colors.tertiary, { 0.32f + 0.65f * it }, { step * (0.42f + 0.45f * it) })
        // A small star marks this phone.
        val twinkle = 0.75f + 0.25f * sin(t * 3f)
        val star = at(end)
        drawLine(colors.tertiary, star - Offset(step * 1.7f * twinkle, 0f), star + Offset(step * 1.7f * twinkle, 0f), step * 0.45f, StrokeCap.Round)
        drawLine(colors.tertiary, star - Offset(0f, step * 1.7f * twinkle), star + Offset(0f, step * 1.7f * twinkle), step * 0.45f, StrokeCap.Round)
        drawCircle(colors.tertiary, step * 0.8f, star)
    }
    }
    val selected = mapped.firstOrNull { it.code == selectedCode }
    Text(
        when {
            loadFailed -> stringResource(R.string.map_unavailable)
            countries == null -> stringResource(R.string.map_loading)
            selected != null -> stringResource(R.string.map_selected, selected.name, counts[selected.code] ?: 0)
            mapped.isNotEmpty() -> stringResource(R.string.map_summary, mapped.size, locatedCount, unknown)
            else -> stringResource(R.string.map_none)
        },
        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
    )
    Text(stringResource(R.string.map_hint), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
    if (home != null && mapped.isNotEmpty()) {
        Text(stringResource(R.string.map_you), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
    }
    Text(
        "IP Geolocation by DB-IP · offline data, Oct 2026",
        modifier = Modifier.clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://db-ip.com"))) } },
        style = MaterialTheme.typography.labelSmall, color = colors.primary,
    )
}
