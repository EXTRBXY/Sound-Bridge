package io.github.extrbxy.soundbridge.transport

import java.io.Closeable

interface ByteTransport : Closeable {
    suspend fun read(buffer: ByteArray): Int

    suspend fun write(bytes: ByteArray)
}
