package io.github.extrbxy.soundbridge.device

enum class HeadphoneToggle {
    TOUCH,
    AUTO_PAUSE,
    HEAD_GESTURES,
    SIDETONE,
    SPEAK_TO_CHAT,
    VOICE_GUIDANCE,
    MULTIPOINT
}

enum class ConversationSensitivity { AUTO, HIGH, LOW }

enum class ConversationTimeout { SHORT, STANDARD, LONG, MANUAL }

enum class PowerMode { WHEN_REMOVED, OFF }

enum class ButtonCycle { ALL, NC_AMBIENT, NC_OFF, AMBIENT_OFF }

data class HeadphoneControls(
    val toggles: Map<HeadphoneToggle, Boolean> = emptyMap(),
    val sensitivity: ConversationSensitivity? = null,
    val timeout: ConversationTimeout? = null,
    val powerMode: PowerMode? = null,
    val buttonCycle: ButtonCycle? = null,
    val voiceVolume: Int? = null,
    val voiceLanguageTag: String? = null
)

sealed interface ControlChange {
    data class Toggle(val setting: HeadphoneToggle, val enabled: Boolean) : ControlChange
    data class Sensitivity(val value: ConversationSensitivity) : ControlChange
    data class Timeout(val value: ConversationTimeout) : ControlChange
    data class Power(val value: PowerMode) : ControlChange
    data class Cycle(val value: ButtonCycle) : ControlChange
    data class VoiceVolume(val value: Int) : ControlChange
}

internal fun ControlChange.isAvailable(controls: HeadphoneControls): Boolean = when (this) {
    is ControlChange.Toggle -> setting in controls.toggles
    is ControlChange.Sensitivity -> controls.sensitivity != null
    is ControlChange.Timeout -> controls.timeout != null
    is ControlChange.Power -> controls.powerMode != null
    is ControlChange.Cycle -> controls.buttonCycle != null
    is ControlChange.VoiceVolume -> controls.voiceVolume != null && value in -2..2
}

internal fun ControlChange.clear(controls: HeadphoneControls): HeadphoneControls = when (this) {
    is ControlChange.Toggle -> controls.copy(toggles = controls.toggles - setting)

    is ControlChange.Sensitivity, is ControlChange.Timeout -> controls.copy(
        sensitivity = null,
        timeout = null
    )

    is ControlChange.Power -> controls.copy(powerMode = null)

    is ControlChange.Cycle -> controls.copy(buttonCycle = null)

    is ControlChange.VoiceVolume -> controls.copy(voiceVolume = null)
}

internal fun ControlChange.matches(controls: HeadphoneControls): Boolean = when (this) {
    is ControlChange.Toggle -> controls.toggles[setting] == enabled
    is ControlChange.Sensitivity -> controls.sensitivity == value
    is ControlChange.Timeout -> controls.timeout == value
    is ControlChange.Power -> controls.powerMode == value
    is ControlChange.Cycle -> controls.buttonCycle == value
    is ControlChange.VoiceVolume -> controls.voiceVolume == value
}
