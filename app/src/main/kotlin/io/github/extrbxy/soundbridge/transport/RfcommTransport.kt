package io.github.extrbxy.soundbridge.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

class RfcommTransport private constructor(private val socket: BluetoothSocket) : ByteTransport {
    override suspend fun read(buffer: ByteArray): Int =
        socketCall { socket.inputStream.read(buffer) }

    override suspend fun write(bytes: ByteArray) {
        socketCall { socket.outputStream.write(bytes) }
    }

    override fun close() {
        try {
            socket.close()
        } catch (_: IOException) {
            // The socket may already have been closed by cancellation or the Bluetooth stack.
        }
    }

    private suspend fun <T> socketCall(operation: () -> T): T =
        suspendCancellableCoroutine { continuation ->
            // Closing the BluetoothSocket unblocks connect and I/O.
            continuation.invokeOnCancellation { close() }
            Dispatchers.IO.dispatch(continuation.context) {
                if (continuation.isActive) continuation.resumeWith(runCatching(operation))
            }
        }

    companion object {
        // The caller checks permission and handles revocation.
        @SuppressLint("MissingPermission")
        suspend fun connect(device: BluetoothDevice, service: UUID): RfcommTransport {
            val transport = RfcommTransport(device.createRfcommSocketToServiceRecord(service))
            try {
                withTimeout(5_000) { transport.socketCall { transport.socket.connect() } }
                return transport
            } catch (failure: Exception) {
                transport.close()
                throw failure
            }
        }
    }
}
