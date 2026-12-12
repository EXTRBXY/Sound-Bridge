package io.github.extrbxy.soundbridge.device

sealed interface LinkChange {
    data class Multipoint(val enabled: Boolean) : LinkChange

    data class Priority(val mode: ConnectionPriority) : LinkChange
}

internal fun LinkChange.canWrite(status: HeadphoneStatus): Boolean {
    if (status.codec == AudioCodec.LC3 ||
        status.connectionPriority == ConnectionPriority.LOW_LATENCY
    ) {
        return false
    }
    return when (this) {
        is LinkChange.Multipoint -> HeadphoneToggle.MULTIPOINT in status.controls.toggles

        is LinkChange.Priority ->
            mode != ConnectionPriority.LOW_LATENCY && status.connectionPriority != null
    }
}

internal fun LinkChange.matches(status: HeadphoneStatus): Boolean = when (this) {
    is LinkChange.Multipoint -> status.controls.toggles[HeadphoneToggle.MULTIPOINT] == enabled
    is LinkChange.Priority -> status.connectionPriority == mode
}
