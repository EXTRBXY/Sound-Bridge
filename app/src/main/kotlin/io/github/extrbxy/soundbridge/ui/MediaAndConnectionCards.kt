package io.github.extrbxy.soundbridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.AudioCodec
import io.github.extrbxy.soundbridge.device.ConnectionPriority
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.HeadphoneToggle
import io.github.extrbxy.soundbridge.device.LinkChange
import io.github.extrbxy.soundbridge.device.MediaAction
import io.github.extrbxy.soundbridge.device.ProbeState
import io.github.extrbxy.soundbridge.device.VolumeChannel
import io.github.extrbxy.soundbridge.device.canConnectPeer
import io.github.extrbxy.soundbridge.device.canWrite
import kotlin.math.roundToInt

internal enum class MediaCardContent { PLAYBACK, VOLUME, MULTIPOINT, PRIORITY, PEERS }

@Composable
internal fun MediaAndConnectionCards(
    state: ProbeState,
    openingSony: Boolean,
    controls: MediaCardContent,
    onAction: (MediaAction) -> Unit,
    onVolume: (VolumeChannel, Int) -> Unit,
    onLinkChange: (LinkChange) -> Unit,
    onSource: (String) -> Unit,
    onConnectPeer: (String) -> Unit
) {
    if (state.status != ControlStatus.READY) return
    val enabled = !state.pending && !openingSony
    var confirm by remember(state.selection.target) { mutableStateOf<LinkChange?>(null) }
    val media = state.headphoneStatus.media
    val channel = if (media.inCall == true) VolumeChannel.CALL else VolumeChannel.MUSIC
    val volume = media.volume(channel).takeIf { media.canAdjust(channel) }
    val showPlayback = controls == MediaCardContent.PLAYBACK && media.controlAvailable
    val showVolume = controls == MediaCardContent.VOLUME && volume != null
    if (showPlayback || showVolume) {
        StudioCard {
            val heading = if (showPlayback) {
                R.string.media_controls
            } else {
                R.string.studio_layout_volume
            }
            StudioHeading(heading)
            if (showPlayback) {
                val playing = media.playing
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    MediaButton(R.string.media_previous, enabled) { onAction(MediaAction.PREVIOUS) }
                    if (playing == true) {
                        MediaButton(R.string.media_pause, enabled) { onAction(MediaAction.PAUSE) }
                    } else {
                        MediaButton(R.string.media_play, enabled) { onAction(MediaAction.PLAY) }
                    }
                    MediaButton(R.string.media_next, enabled) { onAction(MediaAction.NEXT) }
                }
            }
            if (showVolume) {
                VolumeSlider(channel, volume, enabled, onVolume)
            }
        }
    }

    val multipoint = state.headphoneStatus.controls.toggles[HeadphoneToggle.MULTIPOINT]
    val peers = state.headphoneStatus.peers
    val priority = state.headphoneStatus.connectionPriority
    val linkTitle = when (controls) {
        MediaCardContent.MULTIPOINT -> R.string.studio_layout_multipoint.takeIf {
            multipoint != null
        }

        MediaCardContent.PRIORITY -> R.string.studio_layout_priority.takeIf { priority != null }

        MediaCardContent.PEERS -> R.string.bluetooth_connections.takeIf { peers != null }

        else -> null
    }
    if (linkTitle != null) {
        StudioCard {
            StudioHeading(linkTitle)
            if (controls == MediaCardContent.MULTIPOINT && multipoint != null) {
                val label = if (multipoint) R.string.multipoint_on else R.string.multipoint_off
                Text(stringResource(label))
                Text(stringResource(R.string.studio_multipoint_hint))
                val change = LinkChange.Multipoint(!multipoint)
                if (change.canWrite(state.headphoneStatus)) {
                    TextButton(onClick = { confirm = change }, enabled = enabled) {
                        val action = if (multipoint) {
                            R.string.multipoint_disable
                        } else {
                            R.string.multipoint_enable
                        }
                        Text(stringResource(action))
                    }
                }
            }
            if (controls == MediaCardContent.PRIORITY && priority != null) {
                val value = when (priority) {
                    ConnectionPriority.SOUND_QUALITY -> R.string.priority_quality
                    ConnectionPriority.STABILITY -> R.string.priority_stability
                    ConnectionPriority.LOW_LATENCY -> R.string.priority_latency
                }
                Text(stringResource(R.string.connection_priority, stringResource(value)))
                if (priority == ConnectionPriority.LOW_LATENCY) {
                    Text(stringResource(R.string.studio_priority_low_latency_note))
                }
                val choices = listOf(ConnectionPriority.SOUND_QUALITY, ConnectionPriority.STABILITY)
                for (choice in choices) {
                    val change = LinkChange.Priority(choice)
                    val action = if (choice == ConnectionPriority.SOUND_QUALITY) {
                        R.string.priority_switch_quality
                    } else {
                        R.string.priority_switch_stability
                    }
                    val current = choice == priority
                    TextButton(
                        onClick = { confirm = change },
                        enabled = enabled && !current && change.canWrite(state.headphoneStatus)
                    ) {
                        Text(
                            if (current) {
                                stringResource(
                                    R.string.studio_current_choice,
                                    stringResource(value)
                                )
                            } else {
                                stringResource(action)
                            }
                        )
                    }
                }
            }
            if (controls == MediaCardContent.PEERS && peers != null) {
                val title = if (peers.isEmpty()) R.string.no_peers else R.string.headphone_peers
                Text(
                    stringResource(title),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                peers.forEach { device ->
                    val name = device.name.ifBlank { stringResource(R.string.unnamed_peer) }
                    val label = when {
                        device.audioSource -> R.string.peer_source
                        device.connected -> R.string.peer_connected
                        else -> R.string.peer_paired
                    }
                    Text(stringResource(label, name))
                    val connectionKey = device.connectionKey
                    if (!device.connected && connectionKey != null &&
                        state.headphoneStatus.canConnectPeer()
                    ) {
                        TextButton(onClick = { onConnectPeer(connectionKey) }, enabled = enabled) {
                            Text(stringResource(R.string.peer_connect_action, name))
                        }
                    }
                    val key = device.sourceKey
                    if (key != null && !device.audioSource && peers.count { it.connected } >= 2 &&
                        media.inCall != true && state.headphoneStatus.codec != AudioCodec.LC3
                    ) {
                        TextButton(onClick = { onSource(key) }, enabled = enabled) {
                            Text(stringResource(R.string.peer_choose_source, name))
                        }
                    }
                }
            }
        }
    }
    confirm?.let { change ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.link_confirmation_title)) },
            text = { Text(stringResource(R.string.link_confirmation_body)) },
            confirmButton = {
                TextButton(
                    enabled = enabled && change.canWrite(state.headphoneStatus),
                    onClick = {
                        confirm = null
                        onLinkChange(change)
                    }
                ) { Text(stringResource(R.string.link_apply)) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun MediaButton(label: Int, enabled: Boolean, action: () -> Unit) {
    val icon = when (label) {
        R.string.media_previous -> R.drawable.ic_panel_media_previous
        R.string.media_next -> R.drawable.ic_panel_media_next
        R.string.media_pause -> R.drawable.ic_panel_media_pause
        else -> R.drawable.ic_panel_media_play
    }
    IconButton(onClick = action, enabled = enabled) {
        Icon(painterResource(icon), contentDescription = stringResource(label))
    }
}

@Composable
private fun VolumeSlider(
    channel: VolumeChannel,
    confirmed: Int,
    enabled: Boolean,
    onVolume: (VolumeChannel, Int) -> Unit
) {
    var draft by remember(channel, confirmed, enabled) { mutableFloatStateOf(confirmed.toFloat()) }
    val label = if (channel == VolumeChannel.CALL) R.string.call_volume else R.string.music_volume
    Text(stringResource(label, draft.roundToInt()))
    Slider(
        value = draft,
        onValueChange = { draft = it },
        onValueChangeFinished = { onVolume(channel, draft.roundToInt()) },
        valueRange = 0f..100f,
        enabled = enabled
    )
}
