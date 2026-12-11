package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.EqualizerState

internal object Xm6Equalizer {
    const val INQUIRY = 0x04
    const val GET_CAPABILITY = 0x50
    const val RET_CAPABILITY = 0x51
    const val GET = 0x56
    const val RET = 0x57
    const val SET = 0x58
    const val BAND_COUNT = 10
    private val frequencies = listOf(31, 63, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    data class Capability(val maxLevel: Int, val presets: List<Int>)

    fun capability(payload: ByteArray): Capability? {
        if (!header(payload, RET_CAPABILITY) || payload.size < 5) return null
        val count = payload[4].unsigned()
        val maxLevel = payload[3].unsigned() - 1
        if (payload[2].unsigned() != BAND_COUNT || maxLevel != 12 ||
            count == 0 || payload.size != 5 + count * 2
        ) {
            return null
        }
        val presets = (5 until payload.size step 2).map { payload[it].unsigned() }
        if (presets.distinct().size != count) return null
        return Capability(maxLevel, presets)
    }

    fun reading(payload: ByteArray, capability: Capability): EqualizerState? {
        if (!header(payload, RET) || payload.size < 4) return null
        val preset = payload[2].unsigned()
        val bandCount = payload[3].unsigned()
        if (bandCount !in listOf(0, BAND_COUNT) || payload.size != 4 + bandCount) return null
        val bands = payload.drop(4).map { it.unsigned() }
        if (bands.any { it !in 0..capability.maxLevel }) return null
        val custom = preset.takeIf { isCustom(it) && it in capability.presets }
            ?: capability.presets.firstOrNull(::isCustom)
        return EqualizerState(
            preset,
            bands,
            capability.presets,
            frequencies,
            capability.maxLevel,
            custom
        )
    }

    fun write(state: EqualizerState, preset: Int, bands: List<Int>?): ByteArray? {
        if (preset !in state.supportedPresets) return null
        if (bands != null &&
            (
                !isCustom(preset) || bands.size != BAND_COUNT || bands.any {
                    it !in 0..state.maxLevel
                }
                )
        ) {
            return null
        }
        val values = bands.orEmpty()
        return byteArrayOf(SET.toByte(), INQUIRY.toByte(), preset.toByte(), values.size.toByte()) +
            values.map(Int::toByte).toByteArray()
    }

    fun isCustom(preset: Int): Boolean = preset in 0xa0..0xa4

    private fun header(payload: ByteArray, command: Int): Boolean =
        payload.getOrNull(0)?.unsigned() == command && payload.getOrNull(1)?.unsigned() == INQUIRY
}
