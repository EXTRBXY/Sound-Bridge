package io.github.extrbxy.soundbridge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.SafeListeningStatus

@Composable
internal fun SafeListeningCard(status: SafeListeningStatus?) {
    if (status == null || status.available == false ||
        (status.available != true && status.mode == null)
    ) {
        return
    }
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
            stringResource(R.string.safe_listening_read_only),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
