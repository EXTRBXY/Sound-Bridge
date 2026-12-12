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
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.ProbeState
import io.github.extrbxy.soundbridge.device.canStartClassicPairing

@Composable
internal fun PairingCard(
    state: ProbeState,
    openingSony: Boolean,
    onPairingMode: () -> Unit,
    onOpenBluetooth: () -> Unit
) {
    var confirm by remember(state.selection.target) { mutableStateOf(false) }
    val ready = state.status == ControlStatus.READY && !state.pending && !openingSony
    val canPair = ready && state.headphoneStatus.canStartClassicPairing()
    StudioCard {
        Text(
            stringResource(R.string.pairing_title),
            style = MaterialTheme.typography.titleLarge
        )
        if (state.headphoneStatus.pairingMode == true) {
            Text(stringResource(R.string.pairing_active))
        } else {
            if (canPair) {
                TextButton(onClick = { confirm = true }) {
                    Text(stringResource(R.string.pairing_start))
                }
            } else {
                Text(stringResource(R.string.pairing_manual))
            }
        }
        TextButton(onClick = onOpenBluetooth, enabled = !openingSony && !state.pending) {
            Text(stringResource(R.string.bluetooth_settings))
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.pairing_start)) },
            text = { Text(stringResource(R.string.pairing_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirm = false
                        onPairingMode()
                    },
                    enabled = canPair
                ) { Text(stringResource(R.string.pairing_start_action)) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }
}
