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

    suspend fun setAmbientSettings(
        expected: AmbientSettings,
        desired: AmbientSettings
    ): AmbientMode = readMode()

    val soundPressureIntervalMillis: Long get() = 3_000

    suspend fun readSoundPressure(): SoundPressure = SoundPressure.Unavailable.UNSUPPORTED

    val statusUpdates: Flow<HeadphoneStatus> get() = emptyFlow()

    suspend fun readStatus(query: StatusQuery) = Unit

    suspend fun setDsee(auto: Boolean): Boolean? = null

    suspend fun readEqualizer(): EqualizerState? = null

    suspend fun setEqualizer(preset: Int, bands: List<Int>?): EqualizerState? = null
}

class UnsupportedDeviceException : IOException()
