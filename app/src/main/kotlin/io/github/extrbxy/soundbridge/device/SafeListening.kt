package io.github.extrbxy.soundbridge.device

data class SafeListeningMode(val recordingEnabled: Boolean, val previewEnabled: Boolean)

data class SafeListeningStatus(val available: Boolean? = null, val mode: SafeListeningMode? = null)
