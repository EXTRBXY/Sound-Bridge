package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.HeadphonePeer
import java.util.UUID

internal class Xm6Peers {
    var inquiry: Int? = null
        private set

    private var canSwitch = false
    var pairingInquiry: Int? = null
        private set
    private var entries = emptyMap<String, String>()

    fun bind(features: Set<Int>) {
        canSwitch = 0x31 in features
        // The inquiry-scan route for the documented Classic device manager.
        pairingInquiry = when {
            0x32 in features || 0x33 in features -> 2
            0x30 in features -> 0
            else -> null
        }
        inquiry = when {
            0x32 in features || 0x33 in features -> 2
            0x30 in features -> 0
            else -> null
        }
    }

    fun parse(payload: ByteArray, commit: Boolean = true): List<HeadphonePeer>? {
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
        val keys = mutableMapOf<String, String>()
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
                val address = payload.decodeToString(position, statusIndex).uppercase()
                val key = if (address.matches(bluetoothAddress)) {
                    if (address in keys) return null
                    (entries[address] ?: UUID.randomUUID().toString()).also { keys[address] = it }
                } else {
                    null
                }
                add(
                    HeadphonePeer(
                        name,
                        connected,
                        connected && slot == source,
                        key.takeIf { connected && canSwitch },
                        key
                    )
                )
                position = end
            }
        }
        if (position != payload.lastIndex) return null
        if (commit) entries = keys
        return devices
    }

    fun pairingStatus(payload: ByteArray): Boolean? {
        val wanted = pairingInquiry ?: return null
        if (payload.size != 4 || payload[1].unsigned() != wanted ||
            payload[0].unsigned() !in pairingResponses ||
            payload[2].unsigned() !in 0..1 || payload[3].unsigned() !in 0..1
        ) {
            return null
        }
        return payload[2].unsigned() == 1 && payload[3].unsigned() == 0
    }

    fun pairingPacket(): ByteArray? {
        val inquiry = pairingInquiry ?: return null
        return byteArrayOf(0x34, inquiry.toByte(), 1, 0)
    }

    fun sourcePacket(key: String): ByteArray? {
        val address = addressOf(key) ?: return null
        return byteArrayOf(0x3c, 1) + address.encodeToByteArray()
    }

    fun connectPacket(key: String): ByteArray? {
        val route = inquiry ?: return null
        val address = addressOf(key) ?: return null
        // CONNECT only; the adjacent actions are disconnect and unpair.
        return byteArrayOf(0x3c, route.toByte(), 1) + address.encodeToByteArray()
    }

    private fun addressOf(key: String): String? =
        entries.entries.firstOrNull { it.value == key }?.key

    companion object {
        const val GET = 0x36
        const val RET = 0x37
        const val EVENT = 0x39
        const val GET_PAIRING = 0x32
        const val RET_PAIRING = 0x33
        const val EVENT_PAIRING = 0x35
        private val pairingResponses = setOf(RET_PAIRING, EVENT_PAIRING)
        private val bluetoothAddress = Regex("[0-9A-F]{2}(:[0-9A-F]{2}){5}")
    }
}
