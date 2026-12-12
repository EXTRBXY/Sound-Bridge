package io.github.extrbxy.soundbridge.device

data class SafeListeningMode(val recordingEnabled: Boolean, val previewEnabled: Boolean)

data class SafeListeningStatus(val available: Boolean? = null, val mode: SafeListeningMode? = null)

enum class SafeListeningPreset(val mode: SafeListeningMode) {
    OFF(SafeListeningMode(recordingEnabled = false, previewEnabled = false)),
    PREVIEW(SafeListeningMode(recordingEnabled = false, previewEnabled = true)),
    RECORDING(SafeListeningMode(recordingEnabled = true, previewEnabled = false))
}

data class SafeListeningChange(val expected: SafeListeningMode, val preset: SafeListeningPreset)
