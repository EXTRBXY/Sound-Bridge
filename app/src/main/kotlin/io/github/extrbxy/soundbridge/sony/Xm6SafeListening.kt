package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.SafeListeningMode
import io.github.extrbxy.soundbridge.device.SafeListeningStatus

internal object Xm6SafeListening {
    const val GET_AVAILABILITY = 0x56
    const val RET_AVAILABILITY = 0x57
    const val EVENT_MODE = 0x59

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
                if (payload.size != 4 || before.available == false) return before
                val recording = enabled(payload[2]) ?: return before
                val preview = enabled(payload[3]) ?: return before
                // Availability alone is not the recording or preview setting.
                before.copy(mode = SafeListeningMode(recording, preview))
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
