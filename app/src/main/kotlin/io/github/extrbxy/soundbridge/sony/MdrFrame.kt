package io.github.extrbxy.soundbridge.sony

private const val START = 0x3e
private const val END = 0x3c
private const val ESCAPE = 0x3d
private const val HEADER_SIZE = 6
private const val MAX_PAYLOAD_SIZE = 4096

internal class MdrFrame(val type: Int, val sequence: Int, val payload: ByteArray) {
    fun encode(): ByteArray {
        require(sequence in 0..1)
        require(payload.size <= MAX_PAYLOAD_SIZE)
        val body = ByteArray(HEADER_SIZE + payload.size + 1)
        body[0] = type.toByte()
        body[1] = sequence.toByte()
        for (index in 0..3) {
            body[2 + index] = (payload.size ushr (24 - index * 8)).toByte()
        }
        payload.copyInto(body, HEADER_SIZE)
        body[body.lastIndex] = checksum(body, body.lastIndex).toByte()

        val encoded = ByteArray(body.size * 2 + 2)
        var size = 0
        encoded[size++] = START.toByte()
        for (item in body) {
            val value = item.unsigned()
            if (value in END..START) {
                encoded[size++] = ESCAPE.toByte()
                encoded[size++] = (value - 0x10).toByte()
            } else {
                encoded[size++] = item
            }
        }
        encoded[size++] = END.toByte()
        return encoded.copyOf(size)
    }
}

internal class MdrFrameDecoder {
    private val body = ByteArray(HEADER_SIZE + MAX_PAYLOAD_SIZE + 1)
    private var bodySize = 0
    private var receiving = false
    private var escaped = false

    fun accept(buffer: ByteArray, count: Int): List<MdrFrame> = buildList {
        for (index in 0 until count) {
            val value = buffer[index].unsigned()
            when {
                value == START -> {
                    bodySize = 0
                    receiving = true
                    escaped = false
                }

                !receiving -> Unit

                value == END -> {
                    if (!escaped) decode()?.let(::add)
                    receiving = false
                }

                escaped -> {
                    if (value in (END - 0x10)..(START - 0x10)) {
                        append(value + 0x10)
                    } else {
                        receiving = false
                    }
                    escaped = false
                }

                value == ESCAPE -> escaped = true

                else -> append(value)
            }
        }
    }

    private fun append(value: Int) {
        if (bodySize == body.size) {
            receiving = false
        } else {
            body[bodySize++] = value.toByte()
        }
    }

    private fun decode(): MdrFrame? {
        if (bodySize < HEADER_SIZE + 1) return null
        val payloadLength = bodySize - HEADER_SIZE - 1
        var declaredLength = 0L
        for (index in 2 until HEADER_SIZE) {
            declaredLength = (declaredLength shl 8) or body[index].unsigned().toLong()
        }
        val sequence = body[1].unsigned()
        if (declaredLength != payloadLength.toLong() || sequence !in 0..1) return null
        if (checksum(body, bodySize - 1) != body[bodySize - 1].unsigned()) return null
        return MdrFrame(body[0].unsigned(), sequence, body.copyOfRange(HEADER_SIZE, bodySize - 1))
    }
}

private fun checksum(bytes: ByteArray, end: Int): Int {
    var sum = 0
    for (index in 0 until end) sum += bytes[index].unsigned()
    return sum and 0xff
}

internal fun Byte.unsigned(): Int = toInt() and 0xff
