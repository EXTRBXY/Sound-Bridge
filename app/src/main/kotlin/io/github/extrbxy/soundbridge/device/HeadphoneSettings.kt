package io.github.extrbxy.soundbridge.device

enum class AmbientSensitivity { STANDARD, HIGH, LOW }

data class AmbientSettings(
    val level: Int,
    val voiceFocus: Boolean,
    val automatic: Boolean,
    val sensitivity: AmbientSensitivity
)

internal fun AmbientSettings.validAsPreset(): Boolean =
    if (automatic) level in 0..20 else level in 1..20

internal fun AmbientSettings.matchesPreset(preset: AmbientSettings): Boolean =
    automatic == preset.automatic && voiceFocus == preset.voiceFocus &&
        if (preset.automatic) sensitivity == preset.sensitivity else level == preset.level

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
