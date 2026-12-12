package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.SafeListeningMode
import io.github.extrbxy.soundbridge.device.SafeListeningStatus

internal object Xm6SafeListening {
    const val GET_AVAILABILITY = 0x56
    const val RET_AVAILABILITY = 0x57
    private const val SET_MODE = 0x58
    const val EVENT_MODE = 0x59

    fun setMode(inquiry: Int, mode: SafeListeningMode): ByteArray = byteArrayOf(
        SET_MODE.toByte(),
        inquiry.toByte(),
        if (mode.recordingEnabled) 0 else 1,
        if (mode.previewEnabled) 0 else 1
    )

    fun modeEvent(payload: ByteArray, inquiry: Int): SafeListeningMode? {
        if (payload.size != 4 || payload[0].unsigned() != EVENT_MODE ||
            payload[1].unsigned() != inquiry
        ) {
            return null
        }
        val recording = enabled(payload[2]) ?: return null
        val preview = enabled(payload[3]) ?: return null
        return SafeListeningMode(recording, preview)
    }

    fun update(before: SafeListeningStatus, payload: ByteArray, inquiry: Int): SafeListeningStatus {
        if (payload.size < 2 || payload[1].unsigned() != inquiry) return before
        return when (payload[0].unsigned()) {
            RET_AVAILABILITY -> {
                if (payload.size != 3) return before
                when (enabled(payload[2])) {
                    true -> before.copy(available = true)
                    false -> SafeListeningStatus(available = false)
                    null -> before
                }
            }

            EVENT_MODE -> {
                if (before.available == false) return before
                val mode = modeEvent(payload, inquiry) ?: return before
                // Availability alone is not the recording or preview setting.
                before.copy(mode = mode)
            }

            else -> before
        }
    }

    private fun enabled(flag: Byte): Boolean? = when (flag.unsigned()) {
        0 -> true
        1 -> false
        else -> null
    }
}
