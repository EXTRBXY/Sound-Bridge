package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.AmbientSensitivity
import io.github.extrbxy.soundbridge.device.AmbientSettings
import io.github.extrbxy.soundbridge.device.validAsPreset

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

    val settings: AmbientSettings?
        get() {
            val level = payload[6].unsigned()
            val focus = payload[5].unsigned()
            val automatic = payload[7].unsigned()
            val sensitivity = AmbientSensitivity.entries.getOrNull(payload[8].unsigned())
            if (level !in 0..20 || focus !in 0..1 || automatic !in 0..1 || sensitivity == null) {
                return null
            }
            return AmbientSettings(level, focus == 1, automatic == 1, sensitivity)
        }

    fun writeSettings(expected: AmbientSettings, desired: AmbientSettings): ByteArray? {
        val latest = settings ?: return null
        if (mode != AmbientMode.AMBIENT_SOUND || expected == desired) return null
        val levelChanged = desired.level != expected.level
        val auto = if (desired.automatic !=
            expected.automatic
        ) {
            desired.automatic
        } else {
            latest.automatic
        }
        if (levelChanged && (desired.level !in 1..20 || auto)) return null
        val sensitivityChanged = desired.sensitivity != expected.sensitivity
        if (sensitivityChanged && !auto) return null
        return payload.copyOf().apply {
            this[0] = NC_ASM_SET.toByte()
            this[2] = 1
            if (desired.voiceFocus !=
                expected.voiceFocus
            ) {
                this[5] = if (desired.voiceFocus) 1 else 0
            }
            if (levelChanged) this[6] = desired.level.toByte()
            if (desired.automatic != expected.automatic) this[7] = if (auto) 1 else 0
            if (sensitivityChanged) this[8] = desired.sensitivity.ordinal.toByte()
        }
    }

    fun writeTransparencyPreset(preset: AmbientSettings): ByteArray? {
        if (settings == null || !preset.validAsPreset()) return null
        return writeMode(AmbientMode.AMBIENT_SOUND).apply {
            this[5] = if (preset.voiceFocus) 1 else 0
            this[7] = if (preset.automatic) 1 else 0
            if (preset.automatic) {
                this[8] = preset.sensitivity.ordinal.toByte()
            } else {
                this[6] = preset.level.toByte()
            }
        }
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
