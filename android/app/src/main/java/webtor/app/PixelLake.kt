package webtor.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.provider.Settings
import android.view.Display
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

// "Preparing preview…": a moonlit lake rendered as a glowing dot-matrix animation, lit per
// dot from a normal map (Wet Pixels' model: albedo + normals + material mask), the light
// following phone tilt. Assets and their layout: scripts/preview-art/preview_scene.py.

private const val SCENE_W = 160
private const val SCENE_H = 90
private const val LAYERS = 3
/** Native pixels kept hidden at each edge, so the parallax shift never shows the border. */
private const val SCENE_MARGIN = 2
/** Target dot columns across a standard preview card. */
private const val DOT_COLS = 64f

/** Parallax in native pixels per unit of tilt, for the back, mid and front layers. */
private val PARALLAX = floatArrayOf(0f, 0.9f, 1.8f)

private class SceneAtlases(
    val albedo: Bitmap,
    val material: Bitmap,
    val albedoPixels: IntArray,
)

/** Albedo and material atlases, decoded once per process (about 115 KB each in memory). */
private object SceneArt {
    @Volatile private var cached: SceneAtlases? = null

    fun get(context: Context): SceneAtlases = cached ?: synchronized(this) {
        cached ?: run {
            val options = BitmapFactory.Options().apply { inScaled = false }
            val res = context.applicationContext.resources
            val albedo = BitmapFactory.decodeResource(res, R.drawable.preview_scene_albedo, options)
            val material = BitmapFactory.decodeResource(res, R.drawable.preview_scene_material, options)
            val pixels = IntArray(albedo.width * albedo.height)
            albedo.getPixels(pixels, 0, albedo.width, 0, 0, albedo.width, albedo.height)
            SceneAtlases(albedo, material, pixels).also { cached = it }
        }
    }
}

/**
 * One listener for every card on screen: registered while at least one live scene is shown
 * and the app is resumed, unregistered when the last one leaves. Gravity, falling back to the
 * accelerometer; the gyroscope if present. None of these needs a permission.
 */
private object TiltSensors : SensorEventListener {
    private var users = 0
    private var manager: SensorManager? = null
    private var display: Display? = null
    private var gravityIsRaw = false
    private var lastGravityNs = 0L
    private var lastGyroNs = 0L
    private var lastStepNs = 0L
    val light = TiltLight()

    fun acquire(context: Context) {
        if (users++ > 0) return
        val app = context.applicationContext
        val sm = app.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        manager = sm
        display = (app.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)?.getDisplay(Display.DEFAULT_DISPLAY)
        val gravity = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val accel = if (gravity == null) sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null
        gravityIsRaw = gravity == null
        (gravity ?: accel)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        lastGravityNs = 0L; lastGyroNs = 0L
    }

    fun release() {
        if (users == 0 || --users > 0) return
        manager?.unregisterListener(this)
        manager = null
        display = null
    }

    /** Light direction (x, y) at frame time [frameNs]; [seconds] drives the idle drift. */
    fun sample(frameNs: Long, seconds: Float): Pair<Float, Float> {
        val dt = if (lastStepNs == 0L) 0f else (frameNs - lastStepNs) / 1e9f
        lastStepNs = frameNs
        return light.step(dt.coerceAtLeast(0f), seconds)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val (x, y) = TiltLight.screenAxes(event.values[0], event.values[1], display?.rotation ?: 0)
        when (event.sensor.type) {
            Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                val dt = if (lastGravityNs == 0L) 0f else (event.timestamp - lastGravityNs) / 1e9f
                lastGravityNs = event.timestamp
                light.onGravity(x, y, dt, if (gravityIsRaw) TiltLight.ACCEL_SMOOTH else TiltLight.GRAVITY_SMOOTH)
            }
            Sensor.TYPE_GYROSCOPE -> {
                val dt = if (lastGyroNs == 0L) 0f else (event.timestamp - lastGyroNs) / 1e9f
                lastGyroNs = event.timestamp
                light.onGyro(x, y, dt)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

/**
 * The pixel lake. [moving] false (or Reduce motion, or animations off in system settings)
 * draws one still frame and leaves the sensors alone.
 */
@Composable
fun PixelLake(modifier: Modifier = Modifier, moving: Boolean = true) {
    val context = LocalContext.current
    val art = remember { SceneArt.get(context) }
    val animationsOn = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
    val animate = moving && animationsOn && !LocalReducedEffects.current
    val owner = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE -> resumed = false
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val live = animate && resumed
    DisposableEffect(live) {
        if (live) TiltSensors.acquire(context)
        onDispose { if (live) TiltSensors.release() }
    }
    val tilt = TiltSensors.light
    var lightX by remember { mutableFloatStateOf(tilt.restX) }
    var lightY by remember { mutableFloatStateOf(tilt.restY) }
    var seconds by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(live) {
        if (!live) return@LaunchedEffect
        val start = withFrameNanos { it } - (seconds * 1e9f).toLong()
        while (true) {
            withFrameNanos { now ->
                seconds = (now - start) / 1e9f
                val (x, y) = TiltSensors.sample(now, seconds)
                lightX = x; lightY = y
            }
            delay(FRAME_GAP_MS) // about 30 frames a second is plenty for a glide; spares the battery
        }
    }
    // A shader the GPU driver rejects must never cost the card: fall back to Canvas dots.
    val lit = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { LitScene(art.albedo, art.material) }
                .onFailure { android.util.Log.w("webtor-preview", "pixel lake shader unavailable", it) }
                .getOrNull()
        } else null
    }
    if (lit != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Canvas(modifier) { lit.draw(this, lightX, lightY, seconds) }
    } else {
        Canvas(modifier) { drawFallback(art.albedoPixels, lightX, lightY, tilt.restX, tilt.restY) }
    }
}

private const val FRAME_GAP_MS = 24L
private val DOT_BG = Color(0xFF050814)

/** Where the 160×90 grid lands: scaled to cover, centred, edge margin hidden. */
private class Placement(size: Size, dotStepPx: Float) {
    val scale = max(size.width / (SCENE_W - 2 * SCENE_MARGIN), size.height / (SCENE_H - 2 * SCENE_MARGIN))
    val originX = (size.width - SCENE_W * scale) / 2f
    val originY = (size.height - SCENE_H * scale) / 2f
    val dotStep = dotStepPx
    val cols = max(1, (size.width / dotStep).toInt())
    val rows = max(1, (size.height / dotStep).toInt())
    val dotOffsetX = (size.width - cols * dotStep) * 0.5f
    val dotOffsetY = (size.height - rows * dotStep) * 0.5f
}

private fun DrawScope.dotStepPx(): Float =
    (size.width / DOT_COLS).coerceIn(3.dp.toPx(), 7.dp.toPx())

/**
 * Sampling shift of layer [i] in native pixels (y down) for a light direction, as the shader's
 * cell(): the picture itself moves the other way.
 */
private fun parallax(i: Int, lightX: Float, lightY: Float, restX: Float, restY: Float): Offset =
    Offset(-(lightX - restX) * PARALLAX[i], (lightY - restY) * PARALLAX[i])

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class LitScene(albedo: Bitmap, material: Bitmap) {
    private val shader = RuntimeShader(SCENE_AGSL).apply {
        setInputShader("albedo", nearest(albedo))
        setInputShader("material", nearest(material))
    }
    private val brush = ShaderBrush(shader)

    private fun nearest(bitmap: Bitmap) = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        .apply { filterMode = BitmapShader.FILTER_MODE_NEAREST }

    fun draw(scope: DrawScope, lightX: Float, lightY: Float, seconds: Float) = with(scope) {
        val at = Placement(size, dotStepPx())
        shader.setFloatUniform("origin", at.originX, at.originY)
        shader.setFloatUniform("scale", at.scale)
        shader.setFloatUniform("dotStep", at.dotStep)
        shader.setFloatUniform("dotOffset", at.dotOffsetX, at.dotOffsetY)
        shader.setFloatUniform("light", lightX, lightY)
        shader.setFloatUniform("rest", TiltSensors.light.restX, TiltSensors.light.restY)
        shader.setFloatUniform("parallax", PARALLAX[0], PARALLAX[1], PARALLAX[2])
        shader.setFloatUniform("time", seconds % 3600f)
        drawRect(brush)
        drawScrim()
    }
}

/** API 26-32: the 3 parallax layers rendered as round dots, with a soft moonlight following tilt. */
private fun DrawScope.drawFallback(pixels: IntArray, lightX: Float, lightY: Float, restX: Float, restY: Float) {
    drawRect(DOT_BG)
    val at = Placement(size, dotStepPx())
    val shift0 = parallax(0, lightX, lightY, restX, restY)
    val shift1 = parallax(1, lightX, lightY, restX, restY)
    val shift2 = parallax(2, lightX, lightY, restX, restY)

    fun sampleOpaque(px: Float, py: Float): Int {
        val x2 = (px + shift2.x).toInt().coerceIn(0, SCENE_W - 1)
        val y2 = (py + shift2.y).toInt().coerceIn(0, SCENE_H - 1)
        val c2 = pixels[(2 * SCENE_H + y2) * SCENE_W + x2]
        if ((c2 ushr 24) >= 128) return c2
        val x1 = (px + shift1.x).toInt().coerceIn(0, SCENE_W - 1)
        val y1 = (py + shift1.y).toInt().coerceIn(0, SCENE_H - 1)
        val c1 = pixels[(SCENE_H + y1) * SCENE_W + x1]
        if ((c1 ushr 24) >= 128) return c1
        val x0 = (px + shift0.x).toInt().coerceIn(0, SCENE_W - 1)
        val y0 = (py + shift0.y).toInt().coerceIn(0, SCENE_H - 1)
        return pixels[y0 * SCENE_W + x0]
    }

    for (ry in 0 until at.rows) {
        val cy = at.dotOffsetY + (ry + 0.5f) * at.dotStep
        val py = (cy - at.originY) / at.scale
        for (rx in 0 until at.cols) {
            val cx = at.dotOffsetX + (rx + 0.5f) * at.dotStep
            val px = (cx - at.originX) / at.scale
            val argb = sampleOpaque(px, py)
            val r = ((argb ushr 16) and 0xFF) / 255f
            val g = ((argb ushr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val lum = (0.25f * r + 0.60f * g + 0.15f * b).coerceIn(0f, 1f)
            val radius = at.dotStep * (0.16f + 0.27f * lum.pow(0.65f))
            drawCircle(Color(argb), radius, Offset(cx, cy))
        }
    }
    val centre = Offset(
        size.width * (0.5f + (lightX - restX) * 0.6f + 0.08f),
        size.height * (0.32f - (lightY - restY) * 0.6f),
    )
    drawRect(
        Brush.radialGradient(listOf(Color(0x2E9FB0FF), Color.Transparent), centre, size.maxDimension * 0.55f),
        blendMode = BlendMode.Screen,
    )
    drawScrim()
}

/** Darkens the bottom a little so the label on top stays easy to read. */
private fun DrawScope.drawScrim() {
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, Color(0x66000000)), startY = size.height * 0.6f, endY = size.height),
    )
}

/**
 * Per-dot lighting of the three parallax layers, rendered as a crisp round dot-matrix display.
 * Each dot takes a 2x2 footprint sample in 160x90 scene space, preserving tiny emissive details
 * (twinkling stars, fireflies, cabin window, dock lantern) while scaling each dot's radius with
 * its tilt-lit brightness.
 * Normal map: R, G = tangent x (right), y (up); z rebuilt. B = emissive<<4 | specular<<2 | motion.
 */
private const val SCENE_AGSL = """
uniform shader albedo;
uniform shader material;
uniform float2 origin;
uniform float scale;
uniform float dotStep;
uniform float2 dotOffset;
uniform float2 light;
uniform float2 rest;
uniform float3 parallax;
uniform float time;

const float W = 160.0;
const float H = 90.0;

float hash(float2 p) { return fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453); }

float2 cell(float2 p, float depth) {
    float2 shift = float2(-(light.x - rest.x), light.y - rest.y) * depth;
    return clamp(floor(p + shift), float2(0.0), float2(W - 1.0, H - 1.0)) + 0.5;
}

float4 litSample(float2 p, float3 l, float3 hv) {
    // Front to back: the first opaque layer wins (alpha is 0 or 1).
    float2 q = cell(p, parallax.z);
    float row = 2.0 * H;
    half4 a = albedo.eval(q + float2(0.0, row));
    if (a.a < 0.5) {
        q = cell(p, parallax.y);
        row = H;
        a = albedo.eval(q + float2(0.0, row));
        if (a.a < 0.5) {
            q = cell(p, parallax.x);
            row = 0.0;
            a = albedo.eval(q);
        }
    }
    half4 m = material.eval(q + float2(0.0, row));

    float3 n = float3((m.r * 255.0 - 128.0) / 127.0, (m.g * 255.0 - 128.0) / 127.0, 0.0);
    float b = floor(m.b * 255.0 + 0.5);
    float emit = floor(b / 16.0) / 15.0;
    float spec = mod(floor(b / 4.0), 4.0) / 3.0;
    float motion = mod(b, 4.0);
    float h = hash(q + row);
    if (motion == 1.0) {
        emit *= 0.55 + 0.45 * sin(time * (1.1 + 1.6 * h) + h * 6.2831);      // twinkle
    } else if (motion == 2.0) {
        emit *= 0.86 + 0.14 * sin(time * 7.3 + q.x) * sin(time * 4.1 + q.y * 1.3);  // flame
    } else if (motion == 3.0) {
        n.x += 0.10 * sin(q.x * 0.35 + q.y * 1.1 - time * 1.2);              // water
        n.y += 0.06 * sin(q.y * 2.1 + time * 0.9);
    }
    n.z = sqrt(max(0.03, 1.0 - n.x * n.x - n.y * n.y));
    n = normalize(n);

    float diff = max(dot(n, l), 0.0);
    float hi = pow(max(dot(n, hv), 0.0), 9.0 + 91.0 * spec);

    float3 base = pow(float3(a.rgb), float3(2.2));
    float3 moon = float3(0.62, 0.68, 0.95);
    float3 sky = float3(0.10, 0.13, 0.26) * (0.75 + 0.55 * n.y);
    float3 c = base * (sky + moon * diff * 0.9) + moon * hi * spec * 0.55 + base * emit * 2.2;
    return float4(c, emit);
}

half4 main(float2 fragCoord) {
    float2 gridPos = (fragCoord - dotOffset) / dotStep;
    float2 dotIdx = floor(gridPos);
    float2 local = fract(gridPos) - 0.5;
    float dist = length(local);

    float2 dotCenterPx = dotOffset + (dotIdx + 0.5) * dotStep;
    float2 pCenter = (dotCenterPx - origin) / scale;
    float fp = (dotStep / scale) * 0.32;

    float3 l = normalize(float3(light, 0.75));
    float3 hv = normalize(l + float3(0.0, 0.0, 1.0));

    float4 s0 = litSample(pCenter + float2(-fp, -fp), l, hv);
    float4 s1 = litSample(pCenter + float2( fp, -fp), l, hv);
    float4 s2 = litSample(pCenter + float2(-fp,  fp), l, hv);
    float4 s3 = litSample(pCenter + float2( fp,  fp), l, hv);

    float3 avgC = (s0.rgb + s1.rgb + s2.rgb + s3.rgb) * 0.25;
    float bestEmit = s0.a;
    float3 bestEmitC = s0.rgb;
    if (s1.a > bestEmit) { bestEmit = s1.a; bestEmitC = s1.rgb; }
    if (s2.a > bestEmit) { bestEmit = s2.a; bestEmitC = s2.rgb; }
    if (s3.a > bestEmit) { bestEmit = s3.a; bestEmitC = s3.rgb; }

    // Keep single-pixel stars, fireflies, cabin light and lantern crisp inside their dot.
    float3 c = mix(avgC, bestEmitC, clamp(bestEmit * 1.4, 0.0, 1.0));
    c = c / (1.0 + c) * 1.48;
    float3 dotRgb = pow(clamp(c, 0.0, 1.0), float3(1.0 / 2.2));

    float lum = clamp(dot(dotRgb, float3(0.25, 0.60, 0.15)), 0.0, 1.0);
    float energy = clamp(max(lum, bestEmit * 0.9), 0.0, 1.0);
    float radius = mix(0.16, 0.43, pow(energy, 0.65));
    float aa = max(0.03, 0.9 / dotStep);
    float mask = smoothstep(radius + aa, radius - aa, dist);
    float halo = smoothstep(0.52, radius * 0.5, dist) * bestEmit * 0.26;

    float3 bg = float3(0.020, 0.031, 0.078);
    float3 outRgb = mix(bg, dotRgb, clamp(mask + halo, 0.0, 1.0));
    return half4(half3(outRgb), 1.0);
}
"""
