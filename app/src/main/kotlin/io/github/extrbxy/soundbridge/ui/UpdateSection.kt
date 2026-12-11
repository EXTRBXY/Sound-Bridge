package io.github.extrbxy.soundbridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.extrbxy.soundbridge.BuildConfig
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.update.UpdateState
import io.github.extrbxy.soundbridge.update.UpdateStatus

@Composable
internal fun VersionLabel() {
    Text(
        stringResource(R.string.app_version, BuildConfig.VERSION_NAME),
        style = MaterialTheme.typography.bodyMedium
    )
}

@Composable
internal fun UpdateSection(
    state: UpdateState,
    allowPrompt: Boolean,
    onCheck: () -> Unit,
    onDismiss: () -> Unit,
    onInstall: () -> Unit
) {
    val available = state.release?.let { stringResource(R.string.update_available, it.version) }
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            VersionLabel()
            if (available != null) Text(available)
            val status = when (state.status) {
                UpdateStatus.CHECKING -> R.string.update_checking
                UpdateStatus.CURRENT -> R.string.update_current
                UpdateStatus.CHECK_FAILED -> R.string.update_check_failed
                UpdateStatus.DOWNLOADING -> R.string.update_downloading
                UpdateStatus.DOWNLOAD_FAILED -> R.string.update_download_failed
                UpdateStatus.IDLE -> null
            }
            if (status != null) Text(stringResource(status))
            if (state.status == UpdateStatus.DOWNLOADING) {
                val progress = state.progress
                if (progress == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(progress = {
                        progress
                    }, modifier = Modifier.fillMaxWidth())
                }
            }
            val enabled = !state.busy && state.installRequest == null
            if (available != null) {
                TextButton(onClick = onInstall, enabled = enabled) {
                    Text(stringResource(R.string.update_install))
                }
            }
            TextButton(onClick = onCheck, enabled = enabled) {
                Text(stringResource(R.string.update_check))
            }
        }
    }
    if (allowPrompt && state.prompt && !state.busy && available != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(available) },
            confirmButton = {
                TextButton(onClick = onInstall) { Text(stringResource(R.string.update_install)) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.update_later)) }
            }
        )
    }
}
