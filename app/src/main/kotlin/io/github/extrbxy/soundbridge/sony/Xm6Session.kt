package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.DeviceSession
import io.github.extrbxy.soundbridge.device.UnsupportedDeviceException
import io.github.extrbxy.soundbridge.transport.ByteTransport
import java.io.EOFException
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/** One MDR session, confined to its caller's dispatcher. The monitor owns reads. */
internal class Xm6Session(private val transport: ByteTransport) : DeviceSession {
    private val wire = Mutex()
    private var sendSequence = 0
    private var lastReceiveSequence: Int? = null
    private var pending: Exchange? = null
    private var current: NcAsm? = null
    private var initialized = false

    override suspend fun monitor(onMode: (AmbientMode?) -> Unit) {
        val decoder = MdrFrameDecoder()
        val bytes = ByteArray(1024)
        while (true) {
            val count = transport.read(bytes)
            if (count < 0) throw EOFException()
            for (frame in decoder.accept(bytes, count)) handle(frame, onMode)
        }
    }

    override suspend fun synchronize(): AmbientMode {
        // Some Android implementations of this Sony service need a short pause after SDP opens.
        delay(500)
        val protocol = request(byteArrayOf(0x00, 0x00), 0x01)
        if (protocol.size != 8 || protocol[6] != 0.toByte()) throw UnsupportedDeviceException()

        val model = request(byteArrayOf(0x04, 0x01), 0x05)
        if (model.size < 3 ||
            model[2].unsigned() != model.size - 3
        ) {
            throw UnsupportedDeviceException()
        }
        if (!model.decodeToString(3, model.size).trim().equals("WH-1000XM6", ignoreCase = true)) {
            throw UnsupportedDeviceException()
        }

        val functions = request(byteArrayOf(0x06, 0x00), 0x07)
        if (functions.size < 3 || functions.size != 3 + 2 * functions[2].unsigned()) {
            throw UnsupportedDeviceException()
        }
        if ((3 until functions.size step 2).none { functions[it].unsigned() == 0x6d }) {
            throw UnsupportedDeviceException()
        }

        val ambient = readSettledMode()
        initialized = true
        return ambient.mode
    }

    override suspend fun setMode(target: AmbientMode): AmbientMode {
        check(initialized)
        val before = current ?: readSettledMode()
        if (before.mode != target) exchange(before.writeMode(target), responseCommand = null)
        // ACK only acknowledges delivery. Read back the headset's settled setting.
        return readSettledMode().mode
    }

    override suspend fun readMode(): AmbientMode = readSettledMode().mode

    override fun close() = transport.close()

    private suspend fun readSettledMode(): NcAsm {
        repeat(3) { attempt ->
            if (attempt > 0) delay(150)
            val response =
                request(byteArrayOf(NC_ASM_GET.toByte(), XM6_INQUIRY.toByte()), NC_ASM_RET)
            val reading = NcAsm.parse(response) ?: throw UnsupportedDeviceException()
            if (reading.settled) {
                current = reading
                return reading
            }
        }
        throw IOException("NC/ASM state did not settle")
    }

    private suspend fun handle(frame: MdrFrame, onMode: (AmbientMode?) -> Unit) {
        val exchange = pending
        if (frame.type == ACK) {
            if (exchange != null && frame.payload.isEmpty() &&
                frame.sequence == exchange.ackSequence
            ) {
                exchange.ack.complete(Unit)
            }
            return
        }
        if (frame.type != TABLE_1 && frame.type != TABLE_2) return

        send(MdrFrame(ACK, frame.sequence xor 1, byteArrayOf()))
        val repeated = frame.sequence == lastReceiveSequence
        lastReceiveSequence = frame.sequence
        val command = frame.payload.firstOrNull()?.unsigned()
        if (frame.type != TABLE_1 || command == null) return
        if (command == NC_ASM_NOTIFY) {
            val reading = NcAsm.parse(frame.payload)
            if (reading?.settled != false) {
                current = reading
                if (initialized) onMode(reading?.mode)
            }
        } else if (!repeated && exchange != null && exchange.responseCommand == command) {
            if (frame.payload.getOrNull(1)?.unsigned() == exchange.inquiry) {
                exchange.response.complete(frame.payload)
            }
        }
    }

    private suspend fun request(payload: ByteArray, responseCommand: Int): ByteArray =
        requireNotNull(exchange(payload, responseCommand))

    private suspend fun exchange(payload: ByteArray, responseCommand: Int?): ByteArray? {
        check(pending == null)
        val exchange = Exchange(sendSequence xor 1, responseCommand, payload[1].unsigned())
        pending = exchange
        try {
            return withTimeout(2_000) {
                send(MdrFrame(TABLE_1, sendSequence, payload))
                exchange.ack.await()
                sendSequence = exchange.ackSequence
                if (responseCommand == null) null else exchange.response.await()
            }
        } finally {
            pending = null
        }
    }

    private suspend fun send(frame: MdrFrame) = wire.withLock { transport.write(frame.encode()) }

    private class Exchange(val ackSequence: Int, val responseCommand: Int?, val inquiry: Int) {
        val ack = CompletableDeferred<Unit>()
        val response = CompletableDeferred<ByteArray>()
    }

    companion object {
        val SERVICE: UUID = UUID.fromString("956C7B26-D49A-4BA8-B03F-B17D393CB6E2")
        private const val ACK = 0x01
        private const val TABLE_1 = 0x0c
        private const val TABLE_2 = 0x0e
    }
}
