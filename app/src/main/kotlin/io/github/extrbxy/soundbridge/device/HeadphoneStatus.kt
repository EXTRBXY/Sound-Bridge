package io.github.extrbxy.soundbridge.device

enum class AudioCodec(val label: String) {
    SBC("SBC"),
    AAC("AAC"),
    LDAC("LDAC"),
    APTX("aptX"),
    APTX_HD("aptX HD"),
    LC3("LC3")
}

enum class StatusQuery(val settingsOnly: Boolean = false) {
    BATTERY,
    CODEC,
    FIRMWARE,
    DSEE,
    CONNECTION_PRIORITY(true),
    MEDIA_STATE(true),
    MUSIC_VOLUME(true),
    CALL_VOLUME(true),
    DSEE_ACTIVE(true),
    BGM_MODE(true),
    CINEMA_MODE(true),
    AUTO_PAUSE(true),
    HEAD_GESTURES(true),
    SPEAK_TO_CHAT(true),
    CONVERSATION_OPTIONS(true),
    BUTTON_CYCLE(true),
    AUTO_POWER(true),
    CALL_MONITOR(true),
    GENERAL_1_PROFILE(true),
    GENERAL_1_STATE(true),
    GENERAL_2_PROFILE(true),
    GENERAL_2_STATE(true),
    GENERAL_3_PROFILE(true),
    GENERAL_3_STATE(true),
    GENERAL_4_PROFILE(true),
    GENERAL_4_STATE(true),
    VOICE_PROFILE(true),
    VOICE_ENABLED(true),
    VOICE_VOLUME(true),
    PEERS(true),
    PAIRING_MODE(true),
    SAFE_LISTENING(true)
}

enum class ConnectionPriority { SOUND_QUALITY, STABILITY, LOW_LATENCY }

data class HeadphoneBattery(val percent: Int, val charging: Boolean)

data class HeadphoneStatus(
    val battery: HeadphoneBattery? = null,
    val codec: AudioCodec? = null,
    val firmware: String? = null,
    val dseeAuto: Boolean? = null,
    val dseeActive: Boolean? = null,
    val controls: HeadphoneControls = HeadphoneControls(),
    val media: HeadphoneMedia = HeadphoneMedia(),
    val peers: List<HeadphonePeer>? = null,
    val connectionPriority: ConnectionPriority? = null,
    val listening: ListeningSettings = ListeningSettings(),
    val canPowerOff: Boolean = false,
    val pairingMode: Boolean? = null,
    val safeListening: SafeListeningStatus = SafeListeningStatus()
)

internal fun HeadphoneStatus.canConnectPeer(): Boolean = media.inCall == false &&
    codec != AudioCodec.LC3 &&
    connectionPriority != ConnectionPriority.LOW_LATENCY &&
    (codec != null || connectionPriority != null) &&
    pairingMode != true &&
    controls.toggles[HeadphoneToggle.MULTIPOINT] == true &&
    peers?.count { it.connected } == 1

internal fun HeadphoneStatus.canStartClassicPairing(): Boolean {
    if (media.inCall == true || codec == AudioCodec.LC3 ||
        connectionPriority == ConnectionPriority.LOW_LATENCY
    ) {
        return false
    }
    return pairingMode == false && (codec != null || connectionPriority != null)
}
