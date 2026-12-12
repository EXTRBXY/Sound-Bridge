package io.github.extrbxy.soundbridge.device

enum class AudioCodec(val label: String) {
    SBC("SBC"),
    AAC("AAC"),
    LDAC("LDAC"),
    APTX("aptX"),
    APTX_HD("aptX HD"),
    LC3("LC3")
}

enum class StatusQuery { BATTERY, CODEC, FIRMWARE, DSEE }

data class HeadphoneBattery(val percent: Int, val charging: Boolean)

data class HeadphoneStatus(
    val battery: HeadphoneBattery? = null,
    val codec: AudioCodec? = null,
    val firmware: String? = null,
    val dseeAuto: Boolean? = null
)
