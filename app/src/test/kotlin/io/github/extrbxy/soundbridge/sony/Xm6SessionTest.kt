package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.AudioCodec
import io.github.extrbxy.soundbridge.device.HeadphoneBattery
import io.github.extrbxy.soundbridge.device.HeadphoneStatus
import io.github.extrbxy.soundbridge.device.SoundPressure
import io.github.extrbxy.soundbridge.device.StatusQuery
import io.github.extrbxy.soundbridge.transport.ByteTransport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Xm6SessionTest {
    @Test
    fun `waits for read back and preserves ambient parameters on SET`() = runTest {
        val headset = ScriptedHeadset()
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        assertEquals(AmbientMode.NOISE_CANCELLING, session.synchronize())

        // The headset ACKs the writes but keeps the previous state.
        assertEquals(AmbientMode.NOISE_CANCELLING, session.setMode(AmbientMode.AMBIENT_SOUND))
        assertArrayEquals(byteArrayOf(0x68, 0x19, 1, 1, 1, 1, 12, 1, 2), headset.sentSet)
        assertEquals(2, headset.modeReads)
        assertEquals(5, headset.acknowledgedReplies)
    }

    @Test
    fun `publishes settled external events and ignores interim events`() = runTest {
        val headset = ScriptedHeadset()
        val session = Xm6Session(headset)
        val events = mutableListOf<AmbientMode?>()
        backgroundScope.launch { session.monitor(events::add) }
        session.synchronize()

        headset.notify(settled = false, enabled = 0)
        runCurrent()
        assertTrue(events.isEmpty())
        headset.notify(settled = true, enabled = 0)
        runCurrent()
        assertEquals(listOf(AmbientMode.OFF), events)
    }

    @Test
    fun `times out on missing mode response without reporting success`() = runTest {
        val headset = ScriptedHeadset()
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        headset.ignoreModeRead = true
        val result = runCatching { session.setMode(AmbientMode.OFF) }
        assertTrue(result.exceptionOrNull() is TimeoutCancellationException)
        assertEquals(2, headset.modeReads)
    }

    @Test
    fun `EQ ACK is not treated as confirmation and subsequent writes are read back`() = runTest {
        val headset = ScriptedHeadset()
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        assertEquals(0, session.readEqualizer()?.preset)

        val target = List(10) { 7 }
        assertEquals(0, session.setEqualizer(0xa0, target)?.preset)
        assertEquals(5, headset.equalizerReads)

        headset.applyEqualizer = true
        val confirmed = session.setEqualizer(0xa0, target)
        assertEquals(0xa0, confirmed?.preset)
        assertEquals(target, confirmed?.bands)
        assertEquals(7, headset.equalizerReads)
    }

    @Test
    fun `acknowledged but unavailable EQ does not prevent reading the mode`() = runTest {
        val headset = ScriptedHeadset()
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        headset.ignoreEqualizerCapability = true

        assertEquals(null, session.readEqualizer())
        assertEquals(AmbientMode.NOISE_CANCELLING, session.readMode())
    }

    @Test
    fun `sound pressure reads table two only and does not change logging`() = runTest {
        val headset = ScriptedHeadset(supportsTable2 = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()

        assertTrue(headset.table2Requests.isEmpty())
        assertEquals(SoundPressure.Level(73), session.readSoundPressure())
        assertEquals(5_000L, session.soundPressureIntervalMillis)
        assertEquals(
            listOf(listOf(0x06, 0), listOf(0x50, 2), listOf(0x5a, 2)),
            headset.table2Requests
        )
        headset.pressureLevel = 0xff
        assertEquals(SoundPressure.Unavailable.NOT_PLAYING, session.readSoundPressure())
        assertEquals(listOf(0x5a, 2), headset.table2Requests.last())
        assertEquals(4, headset.table2Requests.size)
        assertEquals(0, session.readEqualizer()?.preset)
    }

    @Test
    fun `optional sound pressure reply can be missing without breaking modes`() = runTest {
        val headset = ScriptedHeadset(supportsTable2 = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()

        headset.ignorePressureReply = true
        assertEquals(SoundPressure.Unavailable.NO_READING, session.readSoundPressure())
        assertEquals(AmbientMode.NOISE_CANCELLING, session.readMode())
    }

    @Test
    fun `sound pressure is not requested from a headset without table two`() = runTest {
        val headset = ScriptedHeadset()
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()

        assertEquals(SoundPressure.Unavailable.UNSUPPORTED, session.readSoundPressure())
        assertTrue(headset.table2Requests.isEmpty())
    }

    @Test
    fun `sound pressure does not turn status bytes into a reading`() {
        assertEquals(
            SoundPressure.Unavailable.IN_CALL,
            Xm6SoundPressure.level(byteArrayOf(0x5b, 2, 0xff.toByte(), 1), 2)
        )
        assertEquals(
            SoundPressure.Unavailable.NOT_WORN,
            Xm6SoundPressure.level(byteArrayOf(0x5b, 2, 0xff.toByte(), 2), 2)
        )
        assertEquals(
            SoundPressure.Unavailable.NO_READING,
            Xm6SoundPressure.level(byteArrayOf(0x5b, 0, 68, 0), 2)
        )
    }

    @Test
    fun `status uses capability advertised battery layout and updates from headset events`() =
        runTest {
            val headset = ScriptedHeadset(supportsStatus = true)
            val session = Xm6Session(headset)
            backgroundScope.launch { session.monitor {} }
            session.synchronize()
            StatusQuery.entries.forEach { session.readStatus(it) }
            val state = session.statusUpdates
            assertEquals(
                HeadphoneStatus(HeadphoneBattery(64, true), AudioCodec.LDAC, "3.1.5", false),
                state.value
            )
            headset.notifyStatus(byteArrayOf(0x25, 8, 63, 0, 10))
            headset.notifyStatus(byteArrayOf(0x15, 2, 0))
            runCurrent()
            assertEquals(HeadphoneBattery(63, false), state.value.battery)
            assertEquals(null, state.value.codec)
            headset.notifyStatus(byteArrayOf(0x25, 8, 101, 0, 10))
            runCurrent()
            assertEquals(HeadphoneBattery(63, false), state.value.battery)
        }

    @Test
    fun `DSEE is changed only on supporting headsets and confirmed by readback`() = runTest {
        val headset = ScriptedHeadset(supportsStatus = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        session.readStatus(StatusQuery.DSEE)

        assertEquals(false, session.setDsee(true))
        assertEquals(false, session.statusUpdates.value.dseeAuto)
        headset.applyDsee = true
        assertEquals(true, session.setDsee(true))
        assertEquals(true, session.statusUpdates.value.dseeAuto)
        assertEquals(2, headset.dseeWrites)
    }

    @Test
    fun `unadvertised status features do not send commands`() = runTest {
        val headset = ScriptedHeadset()
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        session.readStatus(StatusQuery.BATTERY)
        session.readStatus(StatusQuery.CODEC)
        session.readStatus(StatusQuery.DSEE)
        assertEquals(null, session.setDsee(true))
        assertEquals(HeadphoneStatus(), session.statusUpdates.value)
        assertEquals(0, headset.dseeWrites)
    }

    private class ScriptedHeadset(
        private val supportsTable2: Boolean = false,
        private val supportsStatus: Boolean = false
    ) : ByteTransport {
        private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
        private var replySequence = 0
        var sentSet: ByteArray? = null
        var modeReads = 0
        var acknowledgedReplies = 0
        var ignoreModeRead = false
        var ignoreEqualizerCapability = false
        var applyEqualizer = false
        var equalizerReads = 0
        var applyDsee = false
        var dseeWrites = 0
        private var dsee: Byte = 0
        var pressureLevel = 73
        var ignorePressureReply = false
        val table2Requests = mutableListOf<List<Int>>()
        private var eq = byteArrayOf(0x57, 4, 0, 10) + ByteArray(10) { 6 }

        override suspend fun read(buffer: ByteArray): Int {
            val bytes = incoming.receiveCatching().getOrNull() ?: return -1
            bytes.copyInto(buffer)
            return bytes.size
        }

        override suspend fun write(bytes: ByteArray) {
            val frame = MdrFrameDecoder().accept(bytes, bytes.size).single()
            if (frame.type == 1) {
                acknowledgedReplies++
                return
            }
            incoming.send(MdrFrame(1, frame.sequence xor 1, byteArrayOf()).encode())
            if (frame.type == 0x0e) {
                table2Requests += frame.payload.map(Byte::unsigned)
                when (frame.payload[0].unsigned()) {
                    0x06 -> reply(byteArrayOf(0x07, 0, 1, 0x52, 0), table = 0x0e)

                    0x50 -> reply(byteArrayOf(0x51, 2, 1, 0, 0, 0, 1, 5, 1), table = 0x0e)

                    0x5a -> if (!ignorePressureReply) {
                        reply(byteArrayOf(0x5b, 2, 100, 0))
                        reply(byteArrayOf(0x5b, 2, pressureLevel.toByte(), 0), table = 0x0e)
                    }

                    else -> error("Unexpected table 2 command")
                }
                return
            }
            when (frame.payload[0].unsigned()) {
                0x00 -> reply(
                    byteArrayOf(0x01, 0, 0, 0, 0, 1, 0, if (supportsTable2) 0 else 1)
                )

                0x04 -> {
                    val inquiry = frame.payload[1]
                    val value = (if (inquiry == 1.toByte()) "WH-1000XM6" else "3.1.5")
                        .encodeToByteArray()
                    reply(byteArrayOf(0x05, inquiry, value.size.toByte()) + value)
                }

                0x06 -> reply(
                    if (supportsStatus) {
                        byteArrayOf(0x07, 0, 4, 0x6d, 0, 0x28, 0, 0x12, 0, 0xe2.toByte(), 0)
                    } else {
                        byteArrayOf(0x07, 0, 1, 0x6d, 0)
                    }
                )

                0x22 -> {
                    assertArrayEquals(byteArrayOf(0x22, 8), frame.payload)
                    reply(byteArrayOf(0x23, 8, 64, 1, 10))
                }

                0x12 -> reply(byteArrayOf(0x13, 2, 0x10))

                0xe6 -> reply(byteArrayOf(0xe7.toByte(), 1, dsee))

                0xe8 -> {
                    dseeWrites++
                    if (applyDsee) dsee = frame.payload[2]
                }

                NC_ASM_GET -> {
                    modeReads++
                    if (!ignoreModeRead) {
                        reply(
                            byteArrayOf(NC_ASM_RET.toByte(), 0x19, 1, 1, 0, 1, 12, 1, 2)
                        )
                    }
                }

                Xm6Equalizer.GET_CAPABILITY -> {
                    if (!ignoreEqualizerCapability) {
                        reply(byteArrayOf(0x51, 4, 10, 13, 2, 0, 0, 0xa0.toByte(), 0))
                    }
                }

                Xm6Equalizer.GET -> {
                    equalizerReads++
                    reply(eq)
                }

                Xm6Equalizer.SET -> {
                    if (applyEqualizer) {
                        eq = frame.payload.copyOf().apply { this[0] = 0x57 }
                    }
                }

                NC_ASM_SET -> sentSet = frame.payload

                else -> error("Unexpected command")
            }
        }

        suspend fun notify(settled: Boolean, enabled: Byte) {
            val status: Byte = if (settled) 1 else 0
            reply(byteArrayOf(NC_ASM_NOTIFY.toByte(), 0x19, status, enabled, 0, 1, 12, 1, 2))
        }

        suspend fun notifyStatus(payload: ByteArray) = reply(payload)

        private suspend fun reply(payload: ByteArray, table: Int = 0x0c) {
            incoming.send(MdrFrame(table, replySequence, payload).encode())
            replySequence = replySequence xor 1
        }

        override fun close() {
            incoming.close()
        }
    }
}
