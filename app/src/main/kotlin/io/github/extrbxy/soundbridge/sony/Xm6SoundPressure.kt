package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.SoundPressure

/** Live playback level in MDR V2 table 2, separate from the accumulated exposure log. */
internal object Xm6SoundPressure {
    const val GET_SUPPORT = 0x06
    const val RET_SUPPORT = 0x07
    const val GET_CAPABILITY = 0x50
    const val RET_CAPABILITY = 0x51
    const val GET_LEVEL = 0x5a
    const val RET_LEVEL = 0x5b
    private const val HBS_1 = 0x50
    private const val HBS_2 = 0x52

    fun inquiry(support: ByteArray): Int? {
        if (support.size < 3 || support[0].unsigned() != RET_SUPPORT ||
            support[1].unsigned() != 0 || support.size != 3 + support[2].unsigned() * 2
        ) {
            return null
        }
        val functions = (3 until support.size step 2).map { support[it].unsigned() }
        return when {
            HBS_1 in functions -> 0
            HBS_2 in functions -> 2
            else -> null
        }
    }

    fun intervalMillis(payload: ByteArray, inquiry: Int): Long? {
        if (payload.size != 9 || payload[0].unsigned() != RET_CAPABILITY ||
            payload[1].unsigned() != inquiry
        ) {
            return null
        }
        return payload[7].unsigned().takeIf { it > 0 }?.times(1_000L)
    }

    fun level(payload: ByteArray, inquiry: Int): SoundPressure {
        if (payload.size != 4 || payload[0].unsigned() != RET_LEVEL ||
            payload[1].unsigned() != inquiry
        ) {
            return SoundPressure.Unavailable.NO_READING
        }
        val decibels = payload[2].unsigned()
        if (decibels != 0xff) return SoundPressure.Level(decibels)
        return when (payload[3].unsigned()) {
            0 -> SoundPressure.Unavailable.NOT_PLAYING
            1 -> SoundPressure.Unavailable.IN_CALL
            2 -> SoundPressure.Unavailable.NOT_WORN
            else -> SoundPressure.Unavailable.NO_READING
        }
    }
}
