package webtor.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/** Home page text size: normal on phones and tablets, larger on a TV seen from the sofa. */
@Composable
fun HomeDensity(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    val density = if (LocalIsTv.current) Density(d.density, d.fontScale * 1.12f) else d
    CompositionLocalProvider(LocalDensity provides density) { content() }
}
