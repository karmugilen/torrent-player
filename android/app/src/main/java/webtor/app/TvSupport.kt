package webtor.app

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** True when running on Android TV / Google TV (or when TV mode is forced for testing). */
val LocalIsTv = compositionLocalOf { false }

/**
 * Detects Android TV / Google TV via UiModeManager and Leanback system feature.
 * Also supports a debug preference (`forceTvMode`) so the TV UI can be previewed on a phone.
 */
object TvMode {
    private const val PREFS = "settings"
    private const val KEY_FORCE_TV = "forceTvMode"

    fun isForced(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_FORCE_TV, false)

    fun setForced(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_FORCE_TV, enabled).apply()
    }

    fun isTv(context: Context): Boolean {
        if (isForced(context)) return true
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) return true
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }
}

fun Context.isTvDevice(): Boolean = TvMode.isTv(this)

/** True when running inside an Android emulator (where zero-copy MediaCodec AImageReader breaks). */
fun isAndroidEmulator(): Boolean {
    val fp = Build.FINGERPRINT.lowercase()
    val hw = Build.HARDWARE.lowercase()
    val prod = Build.PRODUCT.lowercase()
    val model = Build.MODEL.lowercase()
    return fp.startsWith("generic") || fp.startsWith("unknown") ||
        hw.contains("goldfish") || hw.contains("ranchu") ||
        prod.contains("sdk_gphone") || prod.contains("sdk_google_atv") || prod.contains("emulator") ||
        model.contains("emulator") || model.contains("android sdk built for")
}

/**
 * Draws a crisp focus ring (and optional subtle scale) when focused via D-pad or keyboard.
 * No-op visually on touch devices until focus actually enters the element.
 */
fun Modifier.tvFocusRing(
    shape: Shape = RoundedCornerShape(12.dp),
    borderWidth: Dp = 2.5.dp,
    scaleOnFocus: Float = 1.03f,
    focusedColor: Color? = null,
): Modifier = composed {
    if (!LocalIsTv.current) return@composed this
    var focused by remember { mutableStateOf(false) }
    val ringColor = focusedColor ?: MaterialTheme.colorScheme.primary
    val scale by animateFloatAsState(
        targetValue = if (focused) scaleOnFocus else 1f,
        animationSpec = tween(120),
        label = "tvFocusScale",
    )
    this
        .onFocusChanged { focused = it.isFocused || it.hasFocus }
        .scale(scale)
        .then(
            if (focused) Modifier.border(borderWidth, ringColor, shape)
            else Modifier,
        )
}

/** True when running on a tablet (sw600dp+, non-TV). */
@Composable
fun isTabletScreen(): Boolean = !LocalIsTv.current && LocalConfiguration.current.smallestScreenWidthDp >= 600

/**
 * Adds overscan-safe horizontal and vertical padding on Android TV (10-foot UI guidelines).
 * No-op on phones and tablets.
 */
@Composable
fun Modifier.tvOverscanPadding(
    horizontal: Dp = 36.dp,
    vertical: Dp = 16.dp,
): Modifier = if (LocalIsTv.current) this.padding(horizontal = horizontal, vertical = vertical) else this
