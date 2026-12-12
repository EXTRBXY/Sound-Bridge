package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.HeadphoneMedia
import io.github.extrbxy.soundbridge.device.MediaAction
import io.github.extrbxy.soundbridge.device.VolumeChannel

internal class Xm6Media(features: Set<Int>) {
    val player: Int? = when {
        0xa3 in features -> 2
        0xa1 in features || 0xa2 in features -> 1
        0xa4 in features -> 3
        else -> null
    }
    private val muteLayout = 0xa2 in features && 0xa1 !in features && 0xa3 !in features

    fun volumeInquiry(channel: VolumeChannel): Int? {
        if (player == null || (player == 3 && channel == VolumeChannel.CALL)) return null
        return (if (muteLayout) 0x30 else 0x20) + if (channel == VolumeChannel.CALL) 1 else 0
    }

    fun action(inquiry: Int, action: MediaAction): ByteArray = byteArrayOf(
        0xa4.toByte(),
        inquiry.toByte(),
        0,
        when (action) {
            MediaAction.PLAY -> 7
            MediaAction.PAUSE -> 1
            MediaAction.PREVIOUS -> 3
            MediaAction.NEXT -> 2
        }
    )

    fun update(before: HeadphoneMedia, payload: ByteArray): HeadphoneMedia {
        if (player == null || payload.size < 3) return before
        val inquiry = payload[1].unsigned()
        return when (payload[0].unsigned()) {
            RET_STATE, EVENT_STATE -> {
                if (inquiry != player) return before
                val size = if (player == 2) 6 else 5
                if (payload.size != size || payload[2].unsigned() > 1 ||
                    payload[3].unsigned() > 3 || payload[4].unsigned() > 1 ||
                    (player == 2 && payload[5].unsigned() > 1)
                ) {
                    return before
                }
                val inCall = if (player == 3) null else payload[4].unsigned() == 1
                val enabled = payload[2].unsigned() == 0 &&
                    (player == 1 || payload.last().unsigned() == 0)
                val playing = when (payload[3].unsigned()) {
                    1 -> true
                    2, 3 -> false
                    else -> null
                }
                before.copy(
                    controlAvailable = enabled && inCall != true,
                    inCall = inCall,
                    playing = playing.takeIf { enabled && inCall != true }
                )
            }

            RET_VOLUME, EVENT_VOLUME -> {
                val expectedSize = if (muteLayout) 4 else 3
                if (payload.size != expectedSize) return before
                // Don't change a muted stream: not all variants expose a safe mute write.
                val volume = payload[2].unsigned().takeIf {
                    it <= 100 && (!muteLayout || payload[3].unsigned() == 1)
                }
                when (inquiry) {
                    volumeInquiry(VolumeChannel.MUSIC) -> before.copy(musicVolume = volume)
                    volumeInquiry(VolumeChannel.CALL) -> before.copy(callVolume = volume)
                    else -> before
                }
            }

            else -> before
        }
    }

    companion object {
        const val GET_STATE = 0xa2
        const val RET_STATE = 0xa3
        const val EVENT_STATE = 0xa5
        const val GET_VOLUME = 0xa6
        const val RET_VOLUME = 0xa7
        const val SET_VOLUME = 0xa8
        const val EVENT_VOLUME = 0xa9
    }
}
