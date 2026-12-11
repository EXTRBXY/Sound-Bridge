package dev.soundbridge.poc.device

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProbeControllerTest {
    @Test
    fun `cold tile click reads headset first and drops queued repeat taps`() = runTest {
        val session = FakeSession()
        val controller = ProbeController(backgroundScope, selection, {}, { null }) { session }
        controller.setTileVisible(true)
        controller.changeMode()
        controller.changeMode()
        runCurrent()

        assertEquals(1, session.reads)
        assertEquals(listOf(AmbientMode.OFF), session.targets)
        assertEquals(AmbientMode.AMBIENT_SOUND, controller.state.value.mode)
        assertTrue(controller.state.value.pending)
        session.result.complete(AmbientMode.OFF)
        runCurrent()
        assertEquals(AmbientMode.OFF, controller.state.value.mode)
        assertFalse(controller.state.value.pending)
    }

    @Test
    fun `handoff closes socket and blocks reopening until an explicit resume`() = runTest {
        val first = FakeSession()
        val second = FakeSession()
        val opened = listOf(first, second).iterator()
        val controller = ProbeController(backgroundScope, selection, {}, { null }) { opened.next() }
        controller.setScreenVisible(true)
        runCurrent()
        controller.handOff()
        controller.setTileVisible(true)
        controller.changeMode()
        runCurrent()

        assertTrue(first.closed)
        assertEquals(Pause.SONY_HANDOFF, controller.state.value.selection.pause)
        assertNull(controller.state.value.mode)
        assertEquals(0, second.reads)

        controller.resume()
        runCurrent()
        assertEquals(1, second.reads)
    }

    @Test
    fun `closing the last surface clears the confirmed mode`() = runTest {
        val session = FakeSession()
        val controller = ProbeController(backgroundScope, selection, {}, { null }) { session }
        controller.setTileVisible(true)
        controller.setScreenVisible(true)
        runCurrent()
        controller.setScreenVisible(false)
        assertEquals(AmbientMode.AMBIENT_SOUND, controller.state.value.mode)
        controller.setTileVisible(false)
        runCurrent()
        assertNull(controller.state.value.mode)
        assertTrue(session.closed)
    }

    private class FakeSession : DeviceSession {
        val targets = mutableListOf<AmbientMode>()
        val result = CompletableDeferred<AmbientMode>()
        var reads = 0
        var closed = false

        override suspend fun monitor(onMode: (AmbientMode?) -> Unit) = awaitCancellation()

        override suspend fun synchronize(): AmbientMode {
            reads++
            return AmbientMode.AMBIENT_SOUND
        }

        override suspend fun readMode(): AmbientMode = AmbientMode.AMBIENT_SOUND

        override suspend fun setMode(target: AmbientMode): AmbientMode {
            targets += target
            return result.await()
        }

        override fun close() {
            closed = true
        }
    }

    companion object {
        private val selection = ProbeSelection(DeviceTarget("test-id", "Test headset"))
    }
}
