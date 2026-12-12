package io.github.extrbxy.soundbridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.ProbeState
import io.github.extrbxy.soundbridge.device.SoundPressure
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
internal fun SoundPressureCard(
    state: ProbeState,
    onVisible: (Boolean) -> Unit,
    onRead: () -> Unit
) {
    val ready = state.status == ControlStatus.READY
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(ready) {
        onVisible(ready)
        val polling = if (ready) {
            scope.launch {
                // Yield to the mode controls first when the app or connection opens.
                delay(500)
                while (isActive) {
                    onRead()
                    delay(1_000)
                }
            }
        } else {
            null
        }
        onPauseOrDispose {
            polling?.cancel()
            onVisible(false)
        }
    }

    val pressure = state.soundPressure.takeIf { ready }
    val issue = when (pressure) {
        is SoundPressure.Level -> null
        SoundPressure.Unavailable.UNSUPPORTED -> R.string.pressure_unsupported
        SoundPressure.Unavailable.NOT_PLAYING -> R.string.pressure_not_playing
        SoundPressure.Unavailable.IN_CALL -> R.string.pressure_in_call
        SoundPressure.Unavailable.NOT_WORN -> R.string.pressure_not_worn
        SoundPressure.Unavailable.NO_READING -> R.string.pressure_unavailable
        null -> if (ready) R.string.pressure_waiting else R.string.pressure_disconnected
    }
    StudioCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.pressure_title),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                if (pressure is SoundPressure.Level) {
                    stringResource(R.string.pressure_level, pressure.decibels)
                } else {
                    stringResource(R.string.pressure_no_value)
                },
                color = if (pressure is SoundPressure.Level) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.widthIn(min = 70.dp),
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum")
            )
        }
        Text(
            stringResource(issue ?: R.string.pressure_playback),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = 2
        )
    }
}
