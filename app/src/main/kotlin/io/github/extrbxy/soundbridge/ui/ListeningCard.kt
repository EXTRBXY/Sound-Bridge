package io.github.extrbxy.soundbridge.ui

import androidx.compose.runtime.Composable
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.AudioCodec
import io.github.extrbxy.soundbridge.device.BgmRoom
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.ListeningChange
import io.github.extrbxy.soundbridge.device.ListeningMode
import io.github.extrbxy.soundbridge.device.ProbeState

@Composable
internal fun ListeningCard(
    state: ProbeState,
    openingSony: Boolean,
    onListening: (ListeningChange) -> Unit
) {
    if (state.status != ControlStatus.READY) return
    val playback = state.headphoneStatus
    val settings = playback.listening
    val mode = settings.mode ?: return
    val enabled = !state.pending && !openingSony && playback.media.inCall != true
    val restrictBgm = playback.codec == AudioCodec.LC3 && settings.bgmRestrictedOnLe
    val choices = ListeningMode.entries.filter {
        it in settings.available && (it != ListeningMode.BGM || !restrictBgm)
    }
    StudioCard {
        Choice(R.string.listening_title, mode, choices, ListeningMode::label, enabled) {
            onListening(ListeningChange.Mode(it))
        }
        val room = settings.room
        if (mode == ListeningMode.BGM && room != null) {
            Choice(
                R.string.bgm_environment,
                room,
                BgmRoom.entries,
                BgmRoom::label,
                enabled && !restrictBgm
            ) {
                onListening(ListeningChange.Room(it))
            }
        }
    }
}

private fun ListeningMode.label(): Int = when (this) {
    ListeningMode.STANDARD -> R.string.listening_standard
    ListeningMode.BGM -> R.string.listening_bgm
    ListeningMode.CINEMA -> R.string.listening_cinema
}

private fun BgmRoom.label(): Int = when (this) {
    BgmRoom.MY_ROOM -> R.string.bgm_my_room
    BgmRoom.LIVING_ROOM -> R.string.bgm_living_room
    BgmRoom.CAFE -> R.string.bgm_cafe
}
