package webtor.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import webtor.core.PeerConnection
import kotlin.math.abs
import kotlin.math.sqrt

private data class MapCountry(
    val code: String,
    val name: String,
    val longitude: Float,
    val latitude: Float,
    val rings: List<List<Offset>>,
)

// Equirectangular projection; dots indicate country label points, not GPS fixes.
private fun project(longitude: Float, latitude: Float, size: Size): Offset =
    Offset((longitude + 180f) / 360f * size.width, (90f - latitude) / 180f * size.height)

@Composable
fun PeerWorldMap(peers: List<PeerConnection>) {
    val context = LocalContext.current
    var countries by remember { mutableStateOf<List<MapCountry>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var selectedCode by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        countries = withContext(Dispatchers.IO) {
            runCatching {
                val json = context.assets.open("world-map.json").bufferedReader().use { JSONArray(it.readText()) }
                List(json.length()) { index ->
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
            }.getOrNull()
        }
        loadFailed = countries == null
    }
    val colors = MaterialTheme.colorScheme
    val counts = peers.mapNotNull { it.country }.groupingBy { it }.eachCount()
    val mapped = countries.orEmpty().filter { it.code in counts }
    val locatedCount = mapped.sumOf { counts[it.code] ?: 0 }
    val unknown = peers.size - locatedCount
    val maxCount = mapped.maxOfOrNull { counts[it.code] ?: 1 }?.coerceAtLeast(1) ?: 1
    val summary = mapped.sortedByDescending { counts[it.code] }.joinToString { "${it.name}: ${counts[it.code]}" }
    val oceanDeep = colors.primary.copy(alpha = 0.04f)
    val ocean = colors.surface
    val landIdle = colors.surfaceVariant.copy(alpha = 0.92f)
    val landStroke = colors.outline.copy(alpha = 0.22f)
    val landActive = colors.primary.copy(alpha = 0.28f)
    val landActiveStroke = colors.primary.copy(alpha = 0.55f)
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(2f)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, colors.primary.copy(alpha = 0.14f), RoundedCornerShape(14.dp)).semantics {
            contentDescription = "World map of approximate peer countries. $summary. $unknown peers with unknown location."
        }.pointerInput(mapped, counts) {
            detectTapGestures { tap ->
                val dimensions = Size(size.width.toFloat(), size.height.toFloat())
                val nearest = mapped.minByOrNull { country ->
                    (project(country.longitude, country.latitude, dimensions) - tap).getDistanceSquared()
                }
                selectedCode = nearest?.takeIf {
                    (project(it.longitude, it.latitude, dimensions) - tap).getDistance() < 28.dp.toPx()
                }?.code
            }
        },
    ) {
        // Quiet ocean: soft vertical wash, no busy grid.
        drawRect(
            Brush.verticalGradient(
                listOf(oceanDeep, ocean, colors.surfaceContainerLowest.copy(alpha = 0.9f)),
            ),
        )
        // Sparse equator / meridian hints only.
        val guide = colors.outlineVariant.copy(alpha = 0.18f)
        drawLine(guide, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), strokeWidth = 1f)
        drawLine(guide, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = 1f)

        countries.orEmpty().forEach { country ->
            val active = country.code in counts
            val heat = if (active) {
                val share = (counts[country.code] ?: 1).toFloat() / maxCount
                landActive.copy(alpha = 0.18f + 0.28f * share)
            } else {
                landIdle
            }
            country.rings.forEach { ring ->
                val path = Path()
                ring.forEachIndexed { index, point ->
                    val position = project(point.x, point.y, size)
                    if (index == 0 || abs(point.x - ring[index - 1].x) > 180f) {
                        path.moveTo(position.x, position.y)
                    } else path.lineTo(position.x, position.y)
                }
                path.close()
                drawPath(path, heat)
                drawPath(
                    path,
                    if (active) landActiveStroke else landStroke,
                    style = Stroke(width = if (active) 1.1.dp.toPx() else 0.6.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        mapped.forEach { country ->
            val point = project(country.longitude, country.latitude, size)
            val n = (counts[country.code] ?: 1).coerceAtMost(16)
            val radius = (4.2f + sqrt(n.toFloat()) * 1.35f).dp.toPx()
            val selected = selectedCode == country.code
            drawCircle(colors.primary.copy(alpha = 0.16f), radius + 6.dp.toPx(), point)
            drawCircle(colors.primary.copy(alpha = 0.55f), radius + 2.2.dp.toPx(), point, style = Stroke(1.1.dp.toPx()))
            drawCircle(colors.primary, radius * 0.72f, point)
            drawCircle(Color.White.copy(alpha = 0.35f), radius * 0.28f, point - Offset(radius * 0.18f, radius * 0.18f))
            if (selected) {
                drawCircle(colors.onSurface, radius + 4.dp.toPx(), point, style = Stroke(1.6.dp.toPx()))
            }
        }
    }
    val selected = mapped.firstOrNull { it.code == selectedCode }
    Text(
        when {
            loadFailed -> "World map unavailable"
            countries == null -> "Loading world map…"
            selected != null -> "${selected.name} · ${counts[selected.code]} connected peers"
            mapped.isNotEmpty() -> "${mapped.size} countries · $locatedCount located peers · $unknown unknown"
            peers.isNotEmpty() -> "$unknown peers connected · countries not available yet"
            else -> "No peer locations available"
        },
        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
    )
    Text(
        when {
            peers.isNotEmpty() && mapped.isEmpty() ->
                "IPv4 peers get approximate countries; IPv6 and local addresses stay unlabeled. Open Connections for the live diagram."
            else -> "Approximate countries · tap a marker"
        },
        style = MaterialTheme.typography.labelSmall,
        color = colors.onSurfaceVariant,
    )
    Text(
        "IP Geolocation by DB-IP · coarse offline /16 table",
        modifier = Modifier.clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://db-ip.com"))) },
        style = MaterialTheme.typography.labelSmall, color = colors.primary,
    )
}
