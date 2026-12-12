package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.AmbientSettings
import io.github.extrbxy.soundbridge.device.DeviceSession
import io.github.extrbxy.soundbridge.device.EqualizerState
import io.github.extrbxy.soundbridge.device.HeadphoneStatus
import io.github.extrbxy.soundbridge.device.SoundPressure
import io.github.extrbxy.soundbridge.device.StatusQuery
import io.github.extrbxy.soundbridge.device.UnsupportedDeviceException
import io.github.extrbxy.soundbridge.transport.ByteTransport
import java.io.EOFException
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** One MDR session, confined to its caller's dispatcher. The monitor owns reads. */
internal class Xm6Session(private val transport: ByteTransport) : DeviceSession {
    private val wire = Mutex()
    private var sendSequence = 0
    private var lastReceiveSequence: Int? = null
    private var pending: Exchange? = null
    private var current: NcAsm? = null
    private var initialized = false
    private val status = MutableStateFlow(HeadphoneStatus())
    override val statusUpdates = status.asStateFlow()
    private var features = emptySet<Int>()
    private var supportsTable2 = false
    private var pressureProfileChecked = false
    private var pressureInquiry: Int? = null
    private var pressureInterval: Long? = null

    override val soundPressureIntervalMillis: Long get() = pressureInterval ?: 3_000L
    private var equalizerProfile: Xm6Equalizer.Capability? = null

    override val ambientSettings: AmbientSettings? get() = current?.settings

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
        supportsTable2 = protocol[7] == 0.toByte()

        val model = request(byteArrayOf(0x04, 0x01), 0x05)
        if (model.size < 3 ||
            model[2].unsigned() != model.size - 3
        ) {
            throw UnsupportedDeviceException()
        }
        if (!model.decodeToString(3, model.size).trim().equals("WH-1000XM6", ignoreCase = true)) {
            throw UnsupportedDeviceException()
        }

        val capabilities = request(byteArrayOf(0x06, 0x00), 0x07)
        if (capabilities.size < 3 || capabilities.size != 3 + 2 * capabilities[2].unsigned()) {
            throw UnsupportedDeviceException()
        }
        features = (3 until capabilities.size step 2).map { capabilities[it].unsigned() }.toSet()
        if (0x6d !in features) {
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

    override suspend fun setAmbientSettings(
        expected: AmbientSettings,
        desired: AmbientSettings
    ): AmbientMode {
        check(initialized)
        val before = readSettledMode()
        val command = before.writeSettings(expected, desired) ?: return before.mode
        exchange(command, responseCommand = null)
        return readSettledMode().mode
    }

    override suspend fun readSoundPressure(): SoundPressure {
        check(initialized)
        if (!supportsTable2) return SoundPressure.Unavailable.UNSUPPORTED
        if (!pressureProfileChecked) {
            val support = exchange(
                byteArrayOf(Xm6SoundPressure.GET_SUPPORT.toByte(), 0),
                Xm6SoundPressure.RET_SUPPORT,
                optionalReply = true,
                table = TABLE_2
            ) ?: return SoundPressure.Unavailable.NO_READING
            pressureInquiry = Xm6SoundPressure.inquiry(support)
            pressureProfileChecked = true
        }
        val inquiry = pressureInquiry ?: return SoundPressure.Unavailable.UNSUPPORTED
        if (pressureInterval == null) {
            val capability = exchange(
                byteArrayOf(Xm6SoundPressure.GET_CAPABILITY.toByte(), inquiry.toByte()),
                Xm6SoundPressure.RET_CAPABILITY,
                optionalReply = true,
                table = TABLE_2
            ) ?: return SoundPressure.Unavailable.NO_READING
            pressureInterval = Xm6SoundPressure.intervalMillis(capability, inquiry)
                ?: return SoundPressure.Unavailable.NO_READING
        }
        val response = exchange(
            byteArrayOf(Xm6SoundPressure.GET_LEVEL.toByte(), inquiry.toByte()),
            Xm6SoundPressure.RET_LEVEL,
            optionalReply = true,
            table = TABLE_2
        ) ?: return SoundPressure.Unavailable.NO_READING
        return Xm6SoundPressure.level(response, inquiry)
    }

    override suspend fun readStatus(query: StatusQuery) {
        check(initialized)
        when (query) {
            StatusQuery.BATTERY -> {
                val inquiry = when {
                    Xm6Status.BATTERY_FEATURE in features -> Xm6Status.BATTERY
                    Xm6Status.BATTERY_THRESHOLD_FEATURE in features -> Xm6Status.BATTERY_THRESHOLD
                    else -> return
                }
                readStatusParam(Xm6Status.GET_POWER, inquiry, Xm6Status.RET_POWER)
            }

            StatusQuery.CODEC -> {
                if (Xm6Status.CODEC_FEATURE !in features) return
                readStatusParam(Xm6Status.GET_COMMON, Xm6Status.CODEC, Xm6Status.RET_COMMON)
            }

            StatusQuery.FIRMWARE -> {
                readStatusParam(Xm6Status.GET_DEVICE, Xm6Status.FIRMWARE, Xm6Status.RET_DEVICE)
            }

            StatusQuery.DSEE -> {
                if (Xm6Status.DSEE_FEATURE !in features) return
                readStatusParam(Xm6Status.GET_AUDIO, Xm6Status.UPSCALING, Xm6Status.RET_AUDIO)
            }
        }
    }

    override suspend fun setDsee(auto: Boolean): Boolean? {
        check(initialized)
        if (Xm6Status.DSEE_FEATURE !in features) return null
        // Recovery can forward a never-sent user command onto a fresh session.
        val before = status.value.dseeAuto ?: readStatusParam(
            Xm6Status.GET_AUDIO,
            Xm6Status.UPSCALING,
            Xm6Status.RET_AUDIO
        )?.let { Xm6Status.update(HeadphoneStatus(), it, features).dseeAuto } ?: return null
        if (before == auto) return before
        exchange(
            byteArrayOf(
                Xm6Status.SET_AUDIO.toByte(),
                Xm6Status.UPSCALING.toByte(),
                if (auto) 1 else 0
            ),
            responseCommand = null
        )
        var actual: Boolean? = null
        repeat(3) { attempt ->
            if (attempt != 0) delay(150)
            val reply =
                readStatusParam(Xm6Status.GET_AUDIO, Xm6Status.UPSCALING, Xm6Status.RET_AUDIO)
            actual = reply?.let { Xm6Status.update(HeadphoneStatus(), it, features).dseeAuto }
            if (actual == auto) return actual
        }
        if (actual == null) status.value = status.value.copy(dseeAuto = null)
        return actual
    }

    private suspend fun readStatusParam(command: Int, inquiry: Int, response: Int): ByteArray? =
        exchange(
            byteArrayOf(command.toByte(), inquiry.toByte()),
            response,
            optionalReply = true
        )

    override suspend fun readEqualizer(): EqualizerState? {
        check(initialized)
        // A verified, non-mutating EQ capability reply gates any writes on this XM6 session.
        val profile = equalizerProfile ?: run {
            val reply = exchange(
                equalizerQuery(Xm6Equalizer.GET_CAPABILITY),
                Xm6Equalizer.RET_CAPABILITY,
                optionalReply = true
            ) ?: return null
            Xm6Equalizer.capability(reply)?.also { equalizerProfile = it } ?: return null
        }
        return Xm6Equalizer.reading(
            request(equalizerQuery(Xm6Equalizer.GET), Xm6Equalizer.RET),
            profile
        )
    }

    override suspend fun setEqualizer(preset: Int, bands: List<Int>?): EqualizerState? {
        val before = readEqualizer() ?: return null
        val command = Xm6Equalizer.write(before, preset, bands) ?: return before
        if (preset == before.preset && (bands == null || bands == before.bands)) return before
        exchange(command, responseCommand = null)
        // The headset may still be applying a curve after the transport ACK.
        var actual: EqualizerState? = null
        repeat(3) { attempt ->
            if (attempt != 0) delay(150)
            val read = readEqualizer() ?: return null
            if (read.preset == preset && (bands == null || read.bands == bands)) return read
            actual = read
        }
        return actual
    }

    private fun equalizerQuery(command: Int): ByteArray =
        byteArrayOf(command.toByte(), Xm6Equalizer.INQUIRY.toByte())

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
        if (command == null) return
        if (!repeated && frame.type == TABLE_1 && initialized &&
            (
                command in statusNotifications ||
                    (
                        exchange?.table == TABLE_1 && command == exchange.responseCommand &&
                            frame.payload.getOrNull(1)?.unsigned() == exchange.inquiry
                        )
                )
        ) {
            status.value = Xm6Status.update(status.value, frame.payload, features)
        }
        if (frame.type == TABLE_1 && command == NC_ASM_NOTIFY) {
            val reading = NcAsm.parse(frame.payload)
            if (reading?.settled != false) {
                current = reading
                if (initialized) onMode(reading?.mode)
            }
        } else if (!repeated && exchange != null && frame.type == exchange.table &&
            exchange.responseCommand == command
        ) {
            if (frame.payload.getOrNull(1)?.unsigned() == exchange.inquiry) {
                exchange.response.complete(frame.payload)
            }
        }
    }

    private suspend fun request(payload: ByteArray, responseCommand: Int): ByteArray =
        requireNotNull(exchange(payload, responseCommand))

    private suspend fun exchange(
        payload: ByteArray,
        responseCommand: Int?,
        optionalReply: Boolean = false,
        table: Int = TABLE_1
    ): ByteArray? {
        check(pending == null)
        val exchange = Exchange(sendSequence xor 1, responseCommand, payload[1].unsigned(), table)
        pending = exchange
        try {
            withTimeout(2_000) {
                send(MdrFrame(table, sendSequence, payload))
                exchange.ack.await()
            }
            sendSequence = exchange.ackSequence
            return when {
                responseCommand == null -> null
                optionalReply -> withTimeoutOrNull(1_200) { exchange.response.await() }
                else -> withTimeout(2_000) { exchange.response.await() }
            }
        } finally {
            pending = null
        }
    }

    private suspend fun send(frame: MdrFrame) = wire.withLock { transport.write(frame.encode()) }

    private class Exchange(
        val ackSequence: Int,
        val responseCommand: Int?,
        val inquiry: Int,
        val table: Int
    ) {
        val ack = CompletableDeferred<Unit>()
        val response = CompletableDeferred<ByteArray>()
    }

    companion object {
        val SERVICE: UUID = UUID.fromString("956C7B26-D49A-4BA8-B03F-B17D393CB6E2")
        private const val ACK = 0x01
        private const val TABLE_1 = 0x0c
        private const val TABLE_2 = 0x0e
        private val statusNotifications = setOf(
            Xm6Status.NOTIFY_POWER,
            Xm6Status.NOTIFY_COMMON,
            Xm6Status.NOTIFY_AUDIO
        )
    }
}
