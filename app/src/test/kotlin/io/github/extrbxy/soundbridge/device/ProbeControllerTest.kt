package io.github.extrbxy.soundbridge.device

import java.io.EOFException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProbeControllerTest {
    @Test
    fun `adaptive mode does not start a socket or survive loss of foreground eligibility`() =
        runTest {
            val session = FakeSession()
            var opened = 0
            val controller = ProbeController(backgroundScope, selection, {}, { null }) {
                opened++
                session
            }
            controller.requestAdaptiveMode(AmbientMode.OFF) { true }
            runCurrent()
            assertEquals(0, opened)

            controller.setSurfaceVisible(screen, true)
            runCurrent()
            var foreground = true
            controller.requestAdaptiveMode(AmbientMode.OFF) { foreground }
            foreground = false
            runCurrent()
            assertTrue(session.targets.isEmpty())
            assertFalse(controller.state.value.pending)

            foreground = true
            controller.requestAdaptiveMode(AmbientMode.OFF) { foreground }
            runCurrent()
            assertEquals(listOf(AmbientMode.OFF), session.targets)
            assertEquals(AmbientMode.AMBIENT_SOUND, controller.state.value.mode)
            session.result.complete(AmbientMode.OFF)
            runCurrent()
            assertEquals(AmbientMode.OFF, controller.state.value.mode)
        }

    @Test
    fun `an explicit background lease retains only the current socket and releases it on stop`() =
        runTest {
            var opened = 0
            val session = FakeSession()
            val controller = ProbeController(backgroundScope, selection, {}, { null }) {
                opened++
                session
            }
            val service = Any()
            assertFalse(controller.setAdaptiveSessionLease(service, true))
            runCurrent()
            assertEquals(0, opened)

            controller.setSurfaceVisible(screen, true)
            runCurrent()
            assertTrue(controller.setAdaptiveSessionLease(service, true))
            controller.setSurfaceVisible(screen, false)
            runCurrent()
            assertFalse(session.closed)
            assertEquals(ControlStatus.READY, controller.state.value.status)

            controller.requestAdaptiveMode(AmbientMode.OFF) { true }
            runCurrent()
            assertEquals(listOf(AmbientMode.OFF), session.targets)
            session.result.complete(AmbientMode.OFF)
            runCurrent()
            controller.setAdaptiveSessionLease(service, false)
            runCurrent()
            assertTrue(session.closed)
            assertEquals(1, opened)
            assertEquals(ControlStatus.IDLE, controller.state.value.status)
        }

    @Test
    fun `waiting automatic mode is discarded after telemetry resets the connection`() = runTest {
        val first = FakeSession().apply { timedOutQuery = StatusQuery.BATTERY }
        val fresh = FakeSession()
        val sessions = listOf(first, fresh).iterator()
        val controller =
            ProbeController(backgroundScope, selection, {}, { null }) { sessions.next() }
        controller.setSurfaceVisible(screen, true, showHeadphoneStatus = true)
        runCurrent()
        controller.requestAdaptiveMode(AmbientMode.OFF) { true }
        assertTrue(controller.state.value.pending)
        advanceTimeBy(101)
        runCurrent()
        assertTrue(first.closed)
        assertTrue(first.targets.isEmpty())
        assertTrue(fresh.targets.isEmpty())
        assertFalse(controller.state.value.pending)
    }

    @Test
    fun `cold tile click reads headset first and drops queued repeat taps`() = runTest {
        val session = FakeSession()
        val controller = ProbeController(backgroundScope, selection, {}, { null }) { session }
        controller.setSurfaceVisible(tile, true)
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
        controller.setSurfaceVisible(screen, true)
        runCurrent()
        controller.handOff()
        controller.setSurfaceVisible(tile, true)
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
        controller.setSurfaceVisible(tile, true)
        controller.setSurfaceVisible(screen, true)
        runCurrent()
        controller.setSurfaceVisible(screen, false)
        assertEquals(AmbientMode.AMBIENT_SOUND, controller.state.value.mode)
        controller.setSurfaceVisible(tile, false)
        runCurrent()
        assertNull(controller.state.value.mode)
        assertTrue(session.closed)
    }

    @Test
    fun `closing the previous activity keeps the replacement activity connected`() = runTest {
        val session = FakeSession()
        val controller = ProbeController(backgroundScope, selection, {}, { null }) { session }
        val replacement = Any()
        controller.setSurfaceVisible(screen, true)
        runCurrent()
        controller.setSurfaceVisible(replacement, true)
        controller.setSurfaceVisible(screen, false)
        runCurrent()

        assertEquals(1, session.reads)
        assertEquals(AmbientMode.AMBIENT_SOUND, controller.state.value.mode)
        controller.changeMode(AmbientMode.NOISE_CANCELLING)
        runCurrent()
        session.result.complete(AmbientMode.NOISE_CANCELLING)
        runCurrent()
        assertFalse(session.closed)
        assertEquals(AmbientMode.NOISE_CANCELLING, controller.state.value.mode)

        controller.setSurfaceVisible(replacement, false)
        runCurrent()
        assertTrue(session.closed)
    }

    @Test
    fun `mode picker keeps its session when both tiles stop listening`() = runTest {
        val session = FakeSession()
        val controller = ProbeController(backgroundScope, selection, {}, { null }) { session }
        val pickerTile = Any()
        val dialog = Any()
        controller.setSurfaceVisible(tile, true)
        controller.setSurfaceVisible(pickerTile, true)
        controller.setSurfaceVisible(dialog, true)
        runCurrent()
        controller.setSurfaceVisible(pickerTile, false)
        controller.setSurfaceVisible(tile, false)
        runCurrent()
        assertFalse(session.closed)
        assertEquals(1, session.reads)

        controller.changeMode(AmbientMode.NOISE_CANCELLING)
        runCurrent()
        assertEquals(listOf(AmbientMode.NOISE_CANCELLING), session.targets)
        assertEquals(AmbientMode.AMBIENT_SOUND, controller.state.value.mode)

        session.result.complete(AmbientMode.NOISE_CANCELLING)
        runCurrent()
        assertEquals(AmbientMode.NOISE_CANCELLING, controller.state.value.mode)
        controller.setSurfaceVisible(dialog, false)
        runCurrent()
        assertTrue(session.closed)
        assertNull(controller.state.value.mode)
    }

    @Test
    fun `settings share the command queue with tiles and clear when the session closes`() =
        runTest {
            val session = FakeSession()
            val controller = ProbeController(backgroundScope, selection, {}, { null }) { session }
            controller.setSurfaceVisible(screen, true)
            runCurrent()

            controller.loadSettings()
            controller.changeMode()
            runCurrent()
            assertTrue(controller.state.value.settingsPending)
            assertTrue(session.targets.isEmpty())
            val eq = EqualizerState(0, List(10) { 6 }, listOf(0, 0xa0), List(10) { it }, 12, 0xa0)
            session.settings.complete(eq)
            runCurrent()
            assertEquals(eq, controller.state.value.equalizer)
            assertFalse(controller.state.value.pending)

            controller.setSurfaceVisible(screen, false)
            runCurrent()
            assertNull(controller.state.value.equalizer)
            assertTrue(session.closed)
        }

    @Test
    fun `immediate ambient change keeps the UI baseline and waits for headsets to confirm`() =
        runTest {
            val displayed = AmbientSettings(7, false, false, AmbientSensitivity.STANDARD)
            val actual = displayed.copy(level = 12)
            val desired = displayed.copy(voiceFocus = true)
            val session = FakeSession(ambientSettings = actual)
            val controller = ProbeController(backgroundScope, selection, {}, { null }) { session }
            controller.setSurfaceVisible(screen, true)
            runCurrent()

            controller.setAmbientSettings(displayed, desired)
            controller.setAmbientSettings(displayed, displayed.copy(level = 4))
            runCurrent()
            assertEquals(listOf(displayed to desired), session.ambientWrites)
            assertTrue(controller.state.value.settingsPending)
            assertEquals(actual, controller.state.value.ambientSettings)

            val readBack = actual.copy(voiceFocus = true)
            session.ambientResult.complete(readBack)
            runCurrent()
            assertEquals(readBack, controller.state.value.ambientSettings)
            assertNull(controller.state.value.settingsIssue)
            assertFalse(controller.state.value.settingsPending)
        }

    @Test
    fun `only the visible meter polls and its result is discarded when it closes`() = runTest {
        val session = FakeSession()
        val samples = mutableListOf<SoundPressure.Level>()
        val controller = ProbeController(
            backgroundScope,
            selection,
            {},
            { null },
            onPressureSample = { samples += it }
        ) { session }
        controller.setSurfaceVisible(tile, true)
        runCurrent()

        controller.requestSoundPressure(tile)
        runCurrent()
        assertEquals(0, session.pressureReads)
        controller.setSurfaceVisible(screen, true)
        controller.setSoundPressureVisible(screen, true)
        controller.requestSoundPressure(screen)
        runCurrent()

        assertEquals(1, session.pressureReads)
        assertFalse(controller.state.value.pending)
        controller.changeMode(AmbientMode.OFF)
        assertTrue(controller.state.value.pending)
        controller.setSoundPressureVisible(screen, false)
        session.pressure.complete(SoundPressure.Level(72))
        runCurrent()
        assertNull(controller.state.value.soundPressure)
        assertTrue(samples.isEmpty())
        assertEquals(listOf(AmbientMode.OFF), session.targets)
        session.result.complete(AmbientMode.OFF)
        runCurrent()
        assertEquals(AmbientMode.OFF, controller.state.value.mode)
    }

    @Test
    fun `current headset pressure is cleared when leaving the meter`() = runTest {
        val session = FakeSession()
        val samples = mutableListOf<SoundPressure.Level>()
        val controller = ProbeController(
            backgroundScope,
            selection,
            {},
            { null },
            onPressureSample = { samples += it }
        ) { session }
        controller.setSurfaceVisible(screen, true)
        controller.setSoundPressureVisible(screen, true)
        runCurrent()

        session.pressure.complete(SoundPressure.Level(70))
        controller.requestSoundPressure(screen)
        runCurrent()
        assertEquals(SoundPressure.Level(70), controller.state.value.soundPressure)
        assertEquals(listOf(SoundPressure.Level(70)), samples)
        controller.setSurfaceVisible(screen, false)
        runCurrent()
        assertNull(controller.state.value.soundPressure)
    }

    @Test
    fun `a meter moved to settings displays measurements without adding journal samples`() =
        runTest {
            val session = FakeSession()
            val samples = mutableListOf<SoundPressure.Level>()
            val controller = ProbeController(
                backgroundScope,
                selection,
                {},
                { null },
                onPressureSample = { samples += it }
            ) { session }
            controller.setSurfaceVisible(screen, true)
            controller.setSoundPressureVisible(screen, true, recordSamples = false)
            runCurrent()

            session.pressure.complete(SoundPressure.Level(70))
            controller.requestSoundPressure(screen)
            runCurrent()
            assertEquals(SoundPressure.Level(70), controller.state.value.soundPressure)
            assertTrue(samples.isEmpty())
        }

    @Test
    fun `status queries only run in the full app and confirmed values clear on disconnect`() =
        runTest {
            val session = FakeSession()
            val controller = ProbeController(backgroundScope, selection, {}, { null }) { session }
            controller.setSurfaceVisible(tile, true)
            runCurrent()
            assertTrue(session.statusQueries.isEmpty())
            controller.setSurfaceVisible(screen, true, showHeadphoneStatus = true)
            runCurrent()
            val basic = StatusQuery.entries.filterNot(StatusQuery::settingsOnly)
            assertEquals(basic, session.statusQueries)
            session.statusUpdates.value = HeadphoneStatus(battery = HeadphoneBattery(68, false))
            runCurrent()
            assertEquals(68, controller.state.value.headphoneStatus.battery?.percent)
            controller.disconnect()
            runCurrent()
            assertEquals(HeadphoneStatus(), controller.state.value.headphoneStatus)
        }

    @Test
    fun `missing status ACK reconnects once and preserves a never sent mode tap`() = runTest {
        val first = FakeSession().apply { timedOutQuery = StatusQuery.BATTERY }
        val second = FakeSession()
        val opened = listOf(first, second).iterator()
        val controller = ProbeController(backgroundScope, selection, {}, { null }) { opened.next() }
        controller.setSurfaceVisible(screen, true, showHeadphoneStatus = true)
        runCurrent()
        controller.changeMode(AmbientMode.OFF)
        advanceTimeBy(101)
        runCurrent()

        assertTrue(first.closed)
        assertTrue(first.targets.isEmpty())
        assertEquals(listOf(AmbientMode.OFF), second.targets)
        second.result.complete(AmbientMode.OFF)
        runCurrent()
        assertEquals(AmbientMode.OFF, controller.state.value.mode)
        assertEquals(
            StatusQuery.entries.filterNot { it.settingsOnly || it == StatusQuery.BATTERY },
            second.statusQueries
        )
    }

    @Test
    fun `missing meter ACK does not keep reconnecting or lose a mode tap`() = runTest {
        val first = FakeSession().apply { pressureTimeout = true }
        val second = FakeSession()
        val opened = listOf(first, second).iterator()
        val controller = ProbeController(backgroundScope, selection, {}, { null }) { opened.next() }
        controller.setSurfaceVisible(screen, true)
        controller.setSoundPressureVisible(screen, true)
        runCurrent()
        controller.requestSoundPressure(screen)
        runCurrent()
        controller.changeMode(AmbientMode.OFF)
        advanceTimeBy(101)
        runCurrent()

        assertTrue(first.closed)
        assertEquals(listOf(AmbientMode.OFF), second.targets)
        second.result.complete(AmbientMode.OFF)
        runCurrent()
        controller.setSoundPressureVisible(screen, false)
        controller.setSoundPressureVisible(screen, true)
        controller.requestSoundPressure(screen)
        runCurrent()
        assertEquals(SoundPressure.Unavailable.NO_READING, controller.state.value.soundPressure)
        assertEquals(0, second.pressureReads)
    }

    @Test
    fun `extra controls load only on settings page and write through the queue`() = runTest {
        val session = FakeSession()
        val controller = ProbeController(backgroundScope, selection, {}, { null }) { session }
        controller.setSurfaceVisible(screen, true, showHeadphoneStatus = true)
        runCurrent()
        assertTrue(session.statusQueries.none(StatusQuery::settingsOnly))
        controller.setHeadphoneControlsVisible(screen, true)
        runCurrent()
        assertEquals(StatusQuery.entries, session.statusQueries)
        val change = ControlChange.Toggle(HeadphoneToggle.AUTO_PAUSE, false)
        controller.setControl(change)
        runCurrent()
        assertTrue(session.controlWrites.isEmpty())
        val known = HeadphoneControls(toggles = mapOf(HeadphoneToggle.AUTO_PAUSE to true))
        session.statusUpdates.value = HeadphoneStatus(controls = known)
        runCurrent()
        controller.setControl(change)
        controller.changeMode(AmbientMode.OFF)
        runCurrent()
        assertEquals(listOf(change), session.controlWrites)
        assertTrue(session.targets.isEmpty())
        assertEquals(known, controller.state.value.headphoneStatus.controls)
        session.statusUpdates.value = HeadphoneStatus(
            controls = known.copy(toggles = mapOf(HeadphoneToggle.AUTO_PAUSE to false))
        )
        session.controlResult.complete(null)
        runCurrent()
        assertTrue(change.matches(controller.state.value.headphoneStatus.controls))
        assertFalse(controller.state.value.pending)
    }

    @Test
    fun `Bluetooth write is never replayed after lost ACK`() = runTest {
        val first = FakeSession().apply { linkDrops = true }
        val fresh = FakeSession()
        val change = LinkChange.Priority(ConnectionPriority.STABILITY)
        var opens = 0
        val controller = ProbeController(backgroundScope, selection, {}, { null }) {
            when (++opens) {
                1 -> first
                2 -> throw EOFException()
                else -> fresh
            }
        }
        controller.setSurfaceVisible(screen, true, showHeadphoneStatus = true)
        runCurrent()
        first.statusUpdates.value = HeadphoneStatus(
            connectionPriority = ConnectionPriority.SOUND_QUALITY
        )
        runCurrent()
        controller.changeLinkSetting(change)
        runCurrent()
        assertTrue(first.closed)
        assertTrue(controller.state.value.pending)
        assertEquals(ControlStatus.CONNECTING, controller.state.value.status)
        assertNull(controller.state.value.headphoneStatus.connectionPriority)
        controller.changeMode(AmbientMode.OFF)
        advanceTimeBy(1_801)
        runCurrent()

        assertEquals(3, opens)
        assertEquals(listOf(change), first.linkWrites)
        assertTrue(fresh.linkWrites.isEmpty())
        assertEquals(listOf(change), fresh.linkReads)
        assertTrue(fresh.targets.isEmpty())
        assertEquals(
            ConnectionPriority.STABILITY,
            controller.state.value.headphoneStatus.connectionPriority
        )
        assertNull(controller.state.value.settingsIssue)
        assertFalse(controller.state.value.pending)
    }

    @Test
    fun `Bluetooth result stays unconfirmed after two failed reconnects`() = runTest {
        val first = FakeSession().apply { linkDrops = true }
        var opens = 0
        val controller = ProbeController(backgroundScope, selection, {}, { null }) {
            if (++opens == 1) first else throw EOFException()
        }
        controller.setSurfaceVisible(screen, true, showHeadphoneStatus = true)
        runCurrent()
        first.statusUpdates.value = HeadphoneStatus(
            connectionPriority = ConnectionPriority.SOUND_QUALITY
        )
        runCurrent()
        controller.changeLinkSetting(LinkChange.Priority(ConnectionPriority.STABILITY))
        runCurrent()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(3, opens)
        assertEquals(1, first.linkWrites.size)
        assertEquals(SettingsIssue.LINK_UNVERIFIED, controller.state.value.settingsIssue)
        assertEquals(ControlStatus.FAILED, controller.state.value.status)
    }

    @Test
    fun `leaving the app prevents silent Bluetooth reconnects`() = runTest {
        val first = FakeSession()
        var opens = 0
        val controller = ProbeController(backgroundScope, selection, {}, { null }) {
            opens++
            first
        }
        controller.setSurfaceVisible(screen, true, showHeadphoneStatus = true)
        runCurrent()
        first.statusUpdates.value = HeadphoneStatus(
            connectionPriority = ConnectionPriority.SOUND_QUALITY
        )
        runCurrent()
        controller.changeLinkSetting(LinkChange.Priority(ConnectionPriority.STABILITY))
        runCurrent()
        assertEquals(1, first.linkWrites.size)
        controller.setSurfaceVisible(screen, false)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(1, opens)
        assertEquals(SettingsIssue.LINK_UNVERIFIED, controller.state.value.settingsIssue)
    }

    @Test
    fun `power off that loses the link pauses automatic reconnect`() = runTest {
        val session = FakeSession()
        var opens = 0
        val controller = ProbeController(backgroundScope, selection, {}, { null }) {
            opens++
            session
        }
        session.statusUpdates.value = HeadphoneStatus(canPowerOff = true)
        controller.setSurfaceVisible(screen, true, showHeadphoneStatus = true)
        runCurrent()
        controller.powerOffHeadphones()
        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(1, opens)
        assertEquals(1, session.powerOffWrites)
        assertEquals(Pause.MANUAL, controller.state.value.selection.pause)
        assertEquals(SettingsIssue.POWER_UNVERIFIED, controller.state.value.settingsIssue)
        assertTrue(session.closed)
    }

    private class FakeSession(override var ambientSettings: AmbientSettings? = null) :
        DeviceSession {
        val targets = mutableListOf<AmbientMode>()
        val result = CompletableDeferred<AmbientMode>()
        val settings = CompletableDeferred<EqualizerState?>()
        val ambientResult = CompletableDeferred<AmbientSettings>()
        val pressure = CompletableDeferred<SoundPressure>()
        var pressureReads = 0
        var pressureTimeout = false
        var timedOutQuery: StatusQuery? = null
        override val statusUpdates = MutableStateFlow(HeadphoneStatus())
        val statusQueries = mutableListOf<StatusQuery>()
        var powerOffWrites = 0

        override suspend fun powerOff(onWriteStarted: () -> Boolean): Boolean {
            if (!onWriteStarted()) return false
            powerOffWrites++
            throw EOFException()
        }

        val linkWrites = mutableListOf<LinkChange>()
        val linkReads = mutableListOf<LinkChange>()
        var linkDrops = false

        override suspend fun writeLinkSetting(
            change: LinkChange,
            onWriteStarted: () -> Boolean
        ): SettingsIssue? {
            if (!onWriteStarted()) return SettingsIssue.UNAVAILABLE
            linkWrites += change
            if (linkDrops) throw EOFException()
            return null
        }

        override suspend fun verifyLinkSetting(change: LinkChange): SettingsIssue? {
            linkReads += change
            if (change is LinkChange.Priority) {
                statusUpdates.value = HeadphoneStatus(connectionPriority = change.mode)
            }
            return null
        }

        val controlWrites = mutableListOf<ControlChange>()
        val controlResult = CompletableDeferred<SettingsIssue?>()

        override suspend fun setControl(change: ControlChange): SettingsIssue? {
            controlWrites += change
            return controlResult.await()
        }

        override suspend fun readStatus(query: StatusQuery) {
            statusQueries += query
            if (query == timedOutQuery) withTimeout(100) { awaitCancellation() }
        }

        val ambientWrites = mutableListOf<Pair<AmbientSettings, AmbientSettings>>()
        override suspend fun readEqualizer(): EqualizerState? = settings.await()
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

        override suspend fun readSoundPressure(): SoundPressure {
            pressureReads++
            if (pressureTimeout) withTimeout(100) { awaitCancellation() }
            return pressure.await()
        }

        override suspend fun setAmbientSettings(
            expected: AmbientSettings,
            desired: AmbientSettings
        ): AmbientMode {
            ambientWrites += expected to desired
            ambientSettings = ambientResult.await()
            return AmbientMode.AMBIENT_SOUND
        }

        override fun close() {
            closed = true
        }
    }

    companion object {
        private val screen = Any()
        private val tile = Any()
        private val selection = ProbeSelection(DeviceTarget("test-id", "Test headset"))
    }
}
