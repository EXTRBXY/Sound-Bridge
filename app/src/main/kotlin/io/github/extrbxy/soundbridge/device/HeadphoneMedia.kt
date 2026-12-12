package io.github.extrbxy.soundbridge.device

enum class MediaAction { PLAY, PAUSE, PREVIOUS, NEXT }

enum class VolumeChannel { MUSIC, CALL }

data class HeadphoneMedia(
    val controlAvailable: Boolean = false,
    val playing: Boolean? = null,
    val inCall: Boolean? = null,
    val musicVolume: Int? = null,
    val callVolume: Int? = null
) {
    fun volume(channel: VolumeChannel): Int? =
        if (channel == VolumeChannel.MUSIC) musicVolume else callVolume

    fun canAdjust(channel: VolumeChannel): Boolean =
        volume(channel) != null && inCall == (channel == VolumeChannel.CALL)
}

data class HeadphonePeer(
    val name: String,
    val connected: Boolean,
    val audioSource: Boolean,
    val sourceKey: String? = null,
    val connectionKey: String? = null
)
