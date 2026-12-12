package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.AudioCodec
import io.github.extrbxy.soundbridge.device.HeadphoneBattery
import io.github.extrbxy.soundbridge.device.HeadphoneStatus

internal object Xm6Status {
    const val GET_DEVICE = 0x04
    const val RET_DEVICE = 0x05
    const val FIRMWARE = 0x02

    const val BATTERY_FEATURE = 0x20
    const val BATTERY_THRESHOLD_FEATURE = 0x28
    const val BATTERY = 0
    const val BATTERY_THRESHOLD = 8
    const val GET_POWER = 0x22
    const val RET_POWER = 0x23
    const val NOTIFY_POWER = 0x25

    const val CODEC_FEATURE = 0x12
    const val CODEC = 0x02
    const val GET_COMMON = 0x12
    const val RET_COMMON = 0x13
    const val NOTIFY_COMMON = 0x15

    const val DSEE_FEATURE = 0xe2
    const val UPSCALING = 1
    const val GET_AUDIO = 0xe6
    const val RET_AUDIO = 0xe7
    const val SET_AUDIO = 0xe8
    const val NOTIFY_AUDIO = 0xe9

    fun update(before: HeadphoneStatus, payload: ByteArray, features: Set<Int>): HeadphoneStatus {
        if (payload.size < 2) return before
        val inquiry = payload[1].unsigned()
        return when (payload[0].unsigned()) {
            RET_DEVICE -> {
                if (inquiry != FIRMWARE || payload.size !in 4..23 ||
                    payload[2].unsigned() != payload.size - 3
                ) {
                    return before
                }
                val version = payload.decodeToString(3, payload.size)
                if (version.matches(Regex("[0-9]+(\\.[0-9]+){1,3}"))) {
                    before.copy(firmware = version)
                } else {
                    before
                }
            }

            RET_POWER, NOTIFY_POWER -> {
                val expectedSize = when (inquiry) {
                    BATTERY -> if (BATTERY_FEATURE in features) 4 else 0
                    BATTERY_THRESHOLD -> if (BATTERY_THRESHOLD_FEATURE in features) 5 else 0
                    else -> 0
                }
                if (payload.size != expectedSize) return before
                val percent = payload[2].unsigned()
                val power = payload[3].unsigned()
                if (percent > 100 || power > 3) return before
                if (expectedSize == 5 && payload[4].unsigned() > 100) return before
                before.copy(battery = HeadphoneBattery(percent, charging = power == 1))
            }

            RET_COMMON, NOTIFY_COMMON -> {
                if (CODEC_FEATURE !in features || inquiry != CODEC ||
                    payload.size != 3
                ) {
                    return before
                }
                val codec = when (payload[2].unsigned()) {
                    1 -> AudioCodec.SBC
                    2 -> AudioCodec.AAC
                    0x10 -> AudioCodec.LDAC
                    0x20 -> AudioCodec.APTX
                    0x21 -> AudioCodec.APTX_HD
                    0x30 -> AudioCodec.LC3
                    else -> null
                }
                before.copy(codec = codec)
            }

            RET_AUDIO, NOTIFY_AUDIO -> {
                if (DSEE_FEATURE !in features || inquiry != UPSCALING ||
                    payload.size != 3
                ) {
                    return before
                }
                when (payload[2].unsigned()) {
                    0 -> before.copy(dseeAuto = false)
                    1 -> before.copy(dseeAuto = true)
                    else -> before
                }
            }

            else -> before
        }
    }
}
