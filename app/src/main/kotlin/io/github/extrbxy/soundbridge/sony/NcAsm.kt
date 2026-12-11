package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.AmbientMode

internal const val NC_ASM_GET = 0x66
internal const val NC_ASM_RET = 0x67
internal const val NC_ASM_SET = 0x68
internal const val NC_ASM_NOTIFY = 0x69
internal const val XM6_INQUIRY = 0x19

internal class NcAsm private constructor(private val payload: ByteArray) {
    val settled: Boolean get() = payload[2] == 1.toByte()

    val mode: AmbientMode
        get() = when {
            payload[3] == 0.toByte() -> AmbientMode.OFF
            payload[4] == 0.toByte() -> AmbientMode.NOISE_CANCELLING
            else -> AmbientMode.AMBIENT_SOUND
        }

    fun writeMode(target: AmbientMode): ByteArray = payload.copyOf().apply {
        this[0] = NC_ASM_SET.toByte()
        this[2] = 1
        when (target) {
            AmbientMode.OFF -> this[3] = 0

            AmbientMode.NOISE_CANCELLING -> {
                this[3] = 1
                this[4] = 0
            }

            AmbientMode.AMBIENT_SOUND -> {
                this[3] = 1
                this[4] = 1
            }
        }
    }

    companion object {
        fun parse(payload: ByteArray): NcAsm? {
            if (payload.size != 9 || payload[1].unsigned() != XM6_INQUIRY) return null
            if (payload[2].unsigned() !in 0..1 || payload[3].unsigned() !in 0..1) return null
            if (payload[3] == 1.toByte() && payload[4].unsigned() !in 0..1) return null
            return NcAsm(payload.copyOf())
        }
    }
}
