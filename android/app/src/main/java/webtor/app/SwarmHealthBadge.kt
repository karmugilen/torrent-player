package webtor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun SwarmHealthBadge(health: SwarmHealth, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val (bg, fg) = when (health) {
        SwarmHealth.FAST -> colors.primaryContainer to colors.onPrimaryContainer
        SwarmHealth.OK -> colors.secondaryContainer to colors.onSecondaryContainer
        SwarmHealth.SLOW -> colors.tertiaryContainer to colors.onTertiaryContainer
    }
    Text(
        text = health.label(),
        modifier = modifier
            .background(bg, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        color = fg,
    )
}
