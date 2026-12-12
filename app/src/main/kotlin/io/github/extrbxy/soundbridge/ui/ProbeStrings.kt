package io.github.extrbxy.soundbridge.ui

import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.Pause
import io.github.extrbxy.soundbridge.device.ProbeIssue
import io.github.extrbxy.soundbridge.device.ProbeState

internal fun AmbientMode?.label(): Int = when (this) {
    AmbientMode.NOISE_CANCELLING -> R.string.mode_anc
    AmbientMode.AMBIENT_SOUND -> R.string.mode_ambient
    AmbientMode.OFF -> R.string.studio_sound_off
    null -> R.string.mode_unknown
}

internal fun AmbientMode?.icon(): Int = when (this) {
    AmbientMode.NOISE_CANCELLING -> R.drawable.ic_noise_cancelling
    AmbientMode.AMBIENT_SOUND -> R.drawable.ic_ambient_sound
    AmbientMode.OFF -> R.drawable.ic_mode_off
    null -> R.drawable.ic_soundbridge
}

internal fun ProbeState.statusLabel(): Int = when {
    selection.pause == Pause.SONY_HANDOFF -> R.string.status_sony
    selection.pause == Pause.MANUAL -> R.string.status_paused
    issue == ProbeIssue.PERMISSION -> R.string.need_permission
    issue == ProbeIssue.BLUETOOTH_OFF -> R.string.bluetooth_off
    selection.target == null -> R.string.no_device
    pending && status == ControlStatus.CONNECTING -> R.string.status_connecting
    pending -> R.string.status_switching
    issue == ProbeIssue.TIMEOUT -> R.string.status_timeout
    issue == ProbeIssue.UNSUPPORTED -> R.string.status_unsupported
    issue == ProbeIssue.DISCONNECTED -> R.string.status_connection_failed
    issue == ProbeIssue.MODE_REJECTED -> R.string.status_mode_rejected
    status == ControlStatus.CONNECTING -> R.string.status_connecting
    status == ControlStatus.READY -> R.string.status_connected
    else -> R.string.status_disconnected
}
