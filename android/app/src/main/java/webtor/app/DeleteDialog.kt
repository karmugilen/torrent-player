package webtor.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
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
        title = { Text(stringResource(R.string.delete_download_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            val shown = if (title.length > 80) title.take(80) + "…" else title
            Text(stringResource(R.string.delete_download_body, shown))
        },
        confirmButton = {
            TextButton(onClick = onEraseFiles, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) {
                Text(stringResource(R.string.action_delete_files), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) { Text(stringResource(R.string.action_cancel)) }
                TextButton(onClick = onKeepFiles, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) { Text(stringResource(R.string.action_keep_files)) }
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
        title = { Text(stringResource(R.string.delete_files_title), style = MaterialTheme.typography.titleLarge) },
        text = { Text(stringResource(R.string.delete_files_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) { Text(stringResource(R.string.action_delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(shape = RoundedCornerShape(20.dp))) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
