package app.portero.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.portero.R

/**
 * The announcement of a new release: what changed, and whether it can be downloaded inside the app
 * or only read about on its release page.
 */
@Composable
fun UpdateDialog(
    state: UpdateUiState,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onOpenRelease: (String) -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
    onCancelDownload: () -> Unit,
) {
    val update = state.update ?: return
    val release = update.latest
    val downloading = state.download != null
    val ready = state.ready == release.version
    val installable = release.apk?.sha256 != null

    AlertDialog(
        onDismissRequest = { if (!downloading) onLater() },
        title = { Text(stringResource(R.string.update_available_title, release.version)) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (release.notes.isNotBlank()) {
                    Text(
                        text = release.notes.trim(),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                }
                val progress = state.download
                if (progress != null) {
                    val fraction = if (progress.total > 0) {
                        (progress.downloaded.toFloat() / progress.total).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    Text(
                        text = stringResource(
                            R.string.update_downloading,
                            (fraction * 100).toInt(),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    if (progress.total > 0) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                        )
                    }
                }
                // Skipping lives here, not among the buttons: three buttons in a row do not fit
                // the dialog, and stacking them pushes the last one out of it.
                if (!downloading) {
                    TextButton(
                        onClick = onSkip,
                        modifier = Modifier.padding(top = 8.dp),
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
                    ) {
                        Text(stringResource(R.string.update_skip))
                    }
                }
            }
        },
        confirmButton = {
            when {
                downloading -> TextButton(onClick = onCancelDownload) {
                    Text(stringResource(R.string.update_cancel))
                }
                ready -> TextButton(onClick = onInstall) {
                    Text(stringResource(R.string.update_install))
                }
                installable -> TextButton(onClick = onDownload) {
                    Text(stringResource(R.string.update_download_install))
                }
                else -> TextButton(onClick = { onOpenRelease(release.url) }) {
                    Text(stringResource(R.string.update_release_page))
                }
            }
        },
        dismissButton = {
            if (!downloading) {
                TextButton(onClick = onLater) {
                    Text(stringResource(R.string.update_later))
                }
            }
        },
    )
}

/** Asks for the system permission the installer needs before the APK can be handed over. */
@Composable
fun InstallPermissionDialog(onAllow: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.update_permission_title)) },
        text = { Text(stringResource(R.string.update_permission_message)) },
        confirmButton = {
            TextButton(onClick = onAllow) { Text(stringResource(R.string.update_permission_open)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
