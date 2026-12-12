package io.github.extrbxy.soundbridge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.extrbxy.soundbridge.R

@Composable
internal fun AdaptiveBackgroundCard(
    active: Boolean,
    canStart: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    StudioCard {
        Text(
            stringResource(R.string.adaptive_background_title),
            style = MaterialTheme.typography.titleLarge
        )
        Text(stringResource(R.string.adaptive_background_body))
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
