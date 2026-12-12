package io.github.extrbxy.soundbridge.device

enum class AmbientSensitivity { STANDARD, HIGH, LOW }

data class AmbientSettings(
    val level: Int,
    val voiceFocus: Boolean,
    val automatic: Boolean,
    val sensitivity: AmbientSensitivity
)

data class EqualizerState(
    val preset: Int,
    val bands: List<Int>,
    val supportedPresets: List<Int>,
    val frequencies: List<Int>,
    val maxLevel: Int,
    val customPreset: Int?
)

enum class SettingsIssue {
    UNAVAILABLE,
    REJECTED,
    FAILED,
    LINK_UNVERIFIED,
    PEER_UNVERIFIED,
    POWER_UNVERIFIED
}
