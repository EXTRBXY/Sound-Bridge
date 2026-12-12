package io.github.extrbxy.soundbridge.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.SafeListeningChange
import io.github.extrbxy.soundbridge.device.SafeListeningPreset
import io.github.extrbxy.soundbridge.device.SafeListeningStatus

@Composable
internal fun SafeListeningCard(
    status: SafeListeningStatus?,
    enabled: Boolean,
    onChange: (SafeListeningChange) -> Unit
) {
    if (status == null || status.available == false ||
        (status.available != true && status.mode == null)
    ) {
        return
    }
    val mode = status.mode
    var pending by remember(status) { mutableStateOf<SafeListeningPreset?>(null) }
    StudioCard {
        Text(
            stringResource(R.string.safe_listening_title),
            style = MaterialTheme.typography.titleLarge
        )
        Text(
            stringResource(
                when (status.mode?.recordingEnabled) {
                    true -> R.string.safe_listening_recording_on
                    false -> R.string.safe_listening_recording_off
                    null -> R.string.safe_listening_recording_unknown
                }
            )
        )
        status.mode?.let { mode ->
            Text(
                stringResource(
                    if (mode.previewEnabled) {
                        R.string.safe_listening_preview_on
                    } else {
                        R.string.safe_listening_preview_off
                    }
                )
            )
        }
        Text(
            stringResource(R.string.safe_listening_history_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (status.available == true && mode != null) {
            val current = SafeListeningPreset.entries.find { it.mode == mode }
            Choice(
                R.string.safe_listening_mode,
                current,
                SafeListeningPreset.entries,
                { it?.label() ?: R.string.safe_listening_mode_mixed },
                enabled
            ) { selected ->
                if (selected == SafeListeningPreset.RECORDING) {
                    pending = selected
                } else if (selected != null) {
                    onChange(SafeListeningChange(mode, selected))
                }
            }
        }
    }
    val requested = pending
    if (mode != null && requested != null) {
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.safe_listening_recording_confirm)) },
            text = { Text(stringResource(R.string.safe_listening_recording_explanation)) },
            confirmButton = {
                TextButton(
                    enabled = enabled,
                    onClick = {
                        pending = null
                        onChange(SafeListeningChange(mode, requested))
                    }
                ) { Text(stringResource(R.string.safe_listening_recording_enable)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    pending = null
                }) { Text(stringResource(android.R.string.cancel)) }
            }
        )
    }
}

private fun SafeListeningPreset.label(): Int = when (this) {
    SafeListeningPreset.OFF -> R.string.safe_listening_preset_off
    SafeListeningPreset.PREVIEW -> R.string.safe_listening_preset_preview
    SafeListeningPreset.RECORDING -> R.string.safe_listening_preset_recording
}
