package webtor.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun DeleteDialog(
    title: String,
    onKeepFiles: () -> Unit,
    onEraseFiles: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Remove this download?", style = MaterialTheme.typography.titleLarge) },
        text = {
            Text("“${if (title.length > 80) title.take(80) + "…" else title}” leaves the library. Keep its files on this device, or delete them too.")
        },
        confirmButton = {
            TextButton(onClick = onEraseFiles, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) {
                Text("Delete files", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) { Text("Cancel") }
                TextButton(onClick = onKeepFiles, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) { Text("Keep files") }
            }
        },
    )
}

@Composable
fun ClearAllDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Delete downloaded files?", style = MaterialTheme.typography.titleLarge) },
        text = { Text("Removes files Torrent Player saved in Downloads/Webtor. Library rows stay.") },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) { Text("Delete") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) { Text("Cancel") }
        },
    )
}
