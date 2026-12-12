package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.HeadphonePeer

internal class Xm6Peers {
    var inquiry: Int? = null
        private set

    fun bind(features: Set<Int>) {
        inquiry = when {
            0x32 in features || 0x33 in features -> 2
            0x30 in features -> 0
            else -> null
        }
    }

    fun parse(payload: ByteArray): List<HeadphonePeer>? {
        val wanted = inquiry ?: return null
        if (payload.size < 4 || payload[1].unsigned() != wanted ||
            payload[0].unsigned() !in setOf(RET, EVENT)
        ) {
            return null
        }
        val count = payload[2].unsigned()
        val source = payload.last().unsigned()
        if (count > 32 || source !in 0..2) return null
        val classBytes = if (wanted == 2) 3 else 0
        var position = 3
        val activeSlots = mutableSetOf<Int>()
        val devices = buildList {
            repeat(count) {
                val statusIndex = position + 17
                val lengthIndex = statusIndex + 1 + classBytes
                if (lengthIndex >= payload.lastIndex) return null
                val slot = payload[statusIndex].unsigned()
                val nameLength = payload[lengthIndex].unsigned()
                val end = lengthIndex + 1 + nameLength
                if (slot !in 0..2 || nameLength > 128 || end > payload.lastIndex ||
                    (slot != 0 && !activeSlots.add(slot))
                ) {
                    return null
                }
                val name = payload.decodeToString(lengthIndex + 1, end)
                    .filterNot(Char::isISOControl).trim()
                val connected = slot != 0
                add(HeadphonePeer(name, connected, audioSource = connected && slot == source))
                position = end
            }
        }
        return devices.takeIf { position == payload.lastIndex }
    }

    companion object {
        const val GET = 0x36
        const val RET = 0x37
        const val EVENT = 0x39
    }
}
