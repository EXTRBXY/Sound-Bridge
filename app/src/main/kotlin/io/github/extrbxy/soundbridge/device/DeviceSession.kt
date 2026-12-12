package io.github.extrbxy.soundbridge.device

import java.io.Closeable
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

enum class AmbientMode {
    NOISE_CANCELLING,
    AMBIENT_SOUND,
    OFF
    ;

    fun next(): AmbientMode = when (this) {
        NOISE_CANCELLING -> AMBIENT_SOUND
        AMBIENT_SOUND -> OFF
        OFF -> NOISE_CANCELLING
    }
}

interface DeviceSession : Closeable {
    suspend fun monitor(onMode: (AmbientMode?) -> Unit)

    suspend fun synchronize(): AmbientMode

    suspend fun readMode(): AmbientMode

    suspend fun setMode(target: AmbientMode): AmbientMode

    val ambientSettings: AmbientSettings? get() = null

    suspend fun applyTransparencyPreset(
        preset: AmbientSettings,
        onWriteAllowed: () -> Boolean
    ): AmbientMode? = null

    suspend fun setAmbientSettings(
        expected: AmbientSettings,
        desired: AmbientSettings
    ): AmbientMode = readMode()

    val soundPressureIntervalMillis: Long get() = 3_000

    suspend fun readSoundPressure(): SoundPressure = SoundPressure.Unavailable.UNSUPPORTED

    val statusUpdates: Flow<HeadphoneStatus> get() = emptyFlow()

    suspend fun readStatus(query: StatusQuery) = Unit

    suspend fun setDsee(auto: Boolean): Boolean? = null

    /** The callback grants the one write; it can refuse if foreground control ended. */
    suspend fun writeLinkSetting(
        change: LinkChange,
        onWriteStarted: () -> Boolean
    ): SettingsIssue? = SettingsIssue.UNAVAILABLE

    /** This operation is read-only and can run on a newly opened session. */
    suspend fun verifyLinkSetting(change: LinkChange): SettingsIssue? =
        SettingsIssue.LINK_UNVERIFIED

    suspend fun controlMedia(action: MediaAction): SettingsIssue? = SettingsIssue.UNAVAILABLE

    suspend fun setVolume(channel: VolumeChannel, value: Int): SettingsIssue? =
        SettingsIssue.UNAVAILABLE

    suspend fun startClassicPairing(): SettingsIssue? = SettingsIssue.UNAVAILABLE

    suspend fun switchSource(key: String): SettingsIssue? = SettingsIssue.UNAVAILABLE

    suspend fun connectPeer(key: String, onWriteStarted: () -> Boolean): SettingsIssue? =
        SettingsIssue.UNAVAILABLE

    suspend fun powerOff(onWriteStarted: () -> Boolean): Boolean = false

    suspend fun setListening(change: ListeningChange): SettingsIssue? = SettingsIssue.UNAVAILABLE

    suspend fun setSafeListening(
        change: SafeListeningChange,
        onWriteAllowed: () -> Boolean
    ): SettingsIssue? = SettingsIssue.UNAVAILABLE

    suspend fun setControl(change: ControlChange): SettingsIssue? = SettingsIssue.UNAVAILABLE

    suspend fun readEqualizer(): EqualizerState? = null

    suspend fun setEqualizer(preset: Int, bands: List<Int>?): EqualizerState? = null
}

class UnsupportedDeviceException : IOException()
