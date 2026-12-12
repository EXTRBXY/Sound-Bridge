package io.github.extrbxy.soundbridge.ui

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.extrbxy.soundbridge.R

@Composable
internal fun AdaptiveBackgroundCard(
    active: Boolean,
    canStart: Boolean,
    connected: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    StudioCard {
        StudioHeading(R.string.adaptive_background_title)
        val status = if (active) {
            R.string.studio_background_active
        } else {
            R.string.studio_background_inactive
        }
        Text(stringResource(status))
        Text(stringResource(R.string.adaptive_background_body))
        if (!active && !canStart) {
            val reason = if (connected) {
                R.string.studio_background_needs_rule
            } else {
                R.string.studio_status_no_connection
            }
            Text(stringResource(reason))
        }
        TextButton(
            enabled = active || canStart,
            onClick = if (active) onStop else onStart
        ) {
            val label = if (active) {
                R.string.adaptive_background_stop
            } else {
                R.string.adaptive_background_start
            }
            Text(stringResource(label))
        }
    }
}
