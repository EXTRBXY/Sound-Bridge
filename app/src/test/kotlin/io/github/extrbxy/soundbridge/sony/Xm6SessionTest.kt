package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.AmbientMode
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

    private class ScriptedHeadset : ByteTransport {
        private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
        private var replySequence = 0
        var sentSet: ByteArray? = null
        var modeReads = 0
        var acknowledgedReplies = 0
        var ignoreModeRead = false
        var ignoreEqualizerCapability = false
        var applyEqualizer = false
        var equalizerReads = 0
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
            when (frame.payload[0].unsigned()) {
                0x00 -> reply(byteArrayOf(0x01, 0, 0, 0, 0, 1, 0, 1))

                0x04 -> {
                    val model = "WH-1000XM6".encodeToByteArray()
                    reply(byteArrayOf(0x05, 0x01, model.size.toByte()) + model)
                }

                0x06 -> reply(byteArrayOf(0x07, 0, 1, 0x6d, 0))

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

        private suspend fun reply(payload: ByteArray) {
            incoming.send(MdrFrame(0x0c, replySequence, payload).encode())
            replySequence = replySequence xor 1
        }

        override fun close() {
            incoming.close()
        }
    }
}
