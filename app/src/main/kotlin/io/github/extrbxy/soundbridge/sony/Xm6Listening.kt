package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.BgmRoom
import io.github.extrbxy.soundbridge.device.ListeningMode
import io.github.extrbxy.soundbridge.device.ListeningSettings

internal class Xm6Listening(features: Set<Int>) {
    val bgmInquiry = when {
        0xeb in features -> 9
        0xe4 in features || 0xe6 in features -> 3
        else -> null
    }
    val cinemaInquiry = 4.takeIf { 0xe5 in features || 0xe6 in features }
    val bgmRestrictedOnLe = 0x45 in features

    private val available = buildSet {
        if (bgmInquiry != null) add(ListeningMode.BGM)
        if (cinemaInquiry != null) add(ListeningMode.CINEMA)
        if (isNotEmpty()) add(ListeningMode.STANDARD)
    }

    fun empty() = ListeningSettings(
        available = available,
        bgmRestrictedOnLe = bgmRestrictedOnLe
    )

    fun update(before: ListeningSettings, payload: ByteArray): ListeningSettings {
        if (payload.size < 3 || payload[0].unsigned() !in replies || payload[2].unsigned() > 1) {
            return before
        }
        val inquiry = payload[1].unsigned()
        val on = payload[2].unsigned() == 0
        return when {
            inquiry == bgmInquiry && payload.size == 4 -> {
                val room = BgmRoom.entries.getOrNull(payload[3].unsigned()) ?: return before
                before.copy(
                    available = available,
                    bgmEnabled = on,
                    room = room,
                    bgmRestrictedOnLe = bgmRestrictedOnLe
                )
            }

            inquiry == cinemaInquiry && payload.size == 3 ->
                before.copy(
                    available = available,
                    cinemaEnabled = on,
                    bgmRestrictedOnLe = bgmRestrictedOnLe
                )

            else -> before
        }
    }

    fun bgm(enabled: Boolean, room: BgmRoom): ByteArray? {
        val inquiry = bgmInquiry ?: return null
        return byteArrayOf(
            Xm6Status.SET_AUDIO.toByte(),
            inquiry.toByte(),
            if (enabled) 0 else 1,
            room.ordinal.toByte()
        )
    }

    fun cinema(enabled: Boolean): ByteArray? {
        val inquiry = cinemaInquiry ?: return null
        return byteArrayOf(Xm6Status.SET_AUDIO.toByte(), inquiry.toByte(), if (enabled) 0 else 1)
    }

    companion object {
        private val replies = setOf(Xm6Status.RET_AUDIO, Xm6Status.NOTIFY_AUDIO)
    }
}
