package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.AmbientSensitivity
import io.github.extrbxy.soundbridge.device.AmbientSettings
import io.github.extrbxy.soundbridge.device.AudioCodec
import io.github.extrbxy.soundbridge.device.BgmRoom
import io.github.extrbxy.soundbridge.device.ButtonCycle
import io.github.extrbxy.soundbridge.device.ConnectionPriority
import io.github.extrbxy.soundbridge.device.ControlChange
import io.github.extrbxy.soundbridge.device.ConversationSensitivity
import io.github.extrbxy.soundbridge.device.ConversationTimeout
import io.github.extrbxy.soundbridge.device.HeadphoneBattery
import io.github.extrbxy.soundbridge.device.HeadphonePeer
import io.github.extrbxy.soundbridge.device.HeadphoneStatus
import io.github.extrbxy.soundbridge.device.HeadphoneToggle
import io.github.extrbxy.soundbridge.device.LinkChange
import io.github.extrbxy.soundbridge.device.ListeningChange
import io.github.extrbxy.soundbridge.device.ListeningMode
import io.github.extrbxy.soundbridge.device.MediaAction
import io.github.extrbxy.soundbridge.device.PowerMode
import io.github.extrbxy.soundbridge.device.SafeListeningChange
import io.github.extrbxy.soundbridge.device.SafeListeningMode
import io.github.extrbxy.soundbridge.device.SafeListeningPreset
import io.github.extrbxy.soundbridge.device.SettingsIssue
import io.github.extrbxy.soundbridge.device.SoundPressure
import io.github.extrbxy.soundbridge.device.StatusQuery
import io.github.extrbxy.soundbridge.device.VolumeChannel
import io.github.extrbxy.soundbridge.device.matches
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
    fun `place transparency sends one packet and confirms active fields`() = runTest {
        val headset = ScriptedHeadset()
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        val manual = AmbientSettings(7, false, false, AmbientSensitivity.HIGH)
        assertEquals(null, session.applyTransparencyPreset(manual) { false })
        assertTrue(headset.ambientWrites.isEmpty())

        assertEquals(AmbientMode.NOISE_CANCELLING, session.applyTransparencyPreset(manual) { true })
        assertEquals(1, headset.ambientWrites.size)
        assertArrayEquals(byteArrayOf(0x68, 0x19, 1, 1, 1, 0, 7, 0, 2), headset.sentSet)
        assertEquals(
            AmbientSettings(12, true, true, AmbientSensitivity.LOW),
            session.ambientSettings
        )

        headset.applyAmbientPreset = true
        assertEquals(AmbientMode.AMBIENT_SOUND, session.applyTransparencyPreset(manual) { true })
        assertEquals(2, headset.ambientWrites.size)
        assertEquals(manual.copy(sensitivity = AmbientSensitivity.LOW), session.ambientSettings)
        assertEquals(AmbientMode.AMBIENT_SOUND, session.applyTransparencyPreset(manual) { true })
        assertEquals(2, headset.ambientWrites.size)

        val automatic = AmbientSettings(19, true, true, AmbientSensitivity.HIGH)
        assertEquals(AmbientMode.AMBIENT_SOUND, session.applyTransparencyPreset(automatic) { true })
        assertEquals(3, headset.ambientWrites.size)
        assertArrayEquals(byteArrayOf(0x68, 0x19, 1, 1, 1, 1, 7, 1, 1), headset.sentSet)
        assertEquals(automatic.copy(level = 7), session.ambientSettings)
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
            StatusQuery.entries.filterNot(StatusQuery::settingsOnly).forEach {
                session.readStatus(it)
            }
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
    fun `DSEE real processing status is independent of its saved Auto setting`() = runTest {
        val headset = ScriptedHeadset(supportsStatus = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        session.readStatus(StatusQuery.DSEE)
        assertEquals(false, session.statusUpdates.value.dseeAuto)
        session.readStatus(StatusQuery.DSEE_ACTIVE)
        assertEquals(true, session.statusUpdates.value.dseeActive)
        headset.notifyStatus(byteArrayOf(0xe5.toByte(), 1, 1))
        runCurrent()
        assertEquals(false, session.statusUpdates.value.dseeActive)
        assertEquals(false, session.statusUpdates.value.dseeAuto)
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

    @Test
    fun `writes each setting with readback, retaining unrelated bytes`() = runTest {
        val headset = ScriptedHeadset(supportsControls = true)
        val session = Xm6Session(headset)
        val modes = mutableListOf<AmbientMode?>()
        backgroundScope.launch { session.monitor(modes::add) }
        session.synchronize()
        StatusQuery.entries.filter(StatusQuery::settingsOnly).forEach { session.readStatus(it) }

        val cases = listOf(
            ControlChange.Toggle(HeadphoneToggle.TOUCH, false) to listOf(0xd8, 0xd1, 0, 1),
            ControlChange.Toggle(HeadphoneToggle.SIDETONE, true) to listOf(0xd8, 0xd4, 0, 0),
            ControlChange.Toggle(HeadphoneToggle.AUTO_PAUSE, false) to listOf(0xf8, 1, 1),
            ControlChange.Toggle(HeadphoneToggle.HEAD_GESTURES, true) to listOf(0xf8, 0x0f, 0),
            ControlChange.Toggle(HeadphoneToggle.SPEAK_TO_CHAT, true) to listOf(0xf8, 0x0c, 0, 1),
            ControlChange.Sensitivity(ConversationSensitivity.HIGH) to listOf(0xfc, 0x0c, 1, 3),
            ControlChange.Timeout(ConversationTimeout.STANDARD) to listOf(0xfc, 0x0c, 1, 1),
            ControlChange.Power(PowerMode.OFF) to listOf(0x28, 5, 0x11, 0x10),
            ControlChange.Cycle(ButtonCycle.NC_OFF) to listOf(0x68, 0x30, 3)
        )
        for ((change, expected) in cases) {
            assertEquals(null, session.setControl(change))
            assertEquals(expected, headset.controlWrites.last())
            assertTrue(change.matches(session.statusUpdates.value.controls))
        }
        // NC/AMB assignment and live ambient mode share opcode 0x69, but not inquiry.
        headset.notifyStatus(byteArrayOf(0x69, 0x30, 4))
        runCurrent()
        assertTrue(modes.isEmpty())
        assertEquals(ButtonCycle.AMBIENT_OFF, session.statusUpdates.value.controls.buttonCycle)
        assertEquals(AmbientMode.NOISE_CANCELLING, session.readMode())
    }

    @Test
    fun `control ignores unrecognized slots and a transport ACK is not confirmation`() = runTest {
        val headset = ScriptedHeadset(supportsControls = true).apply { applyControls = false }
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        assertEquals(
            SettingsIssue.UNAVAILABLE,
            session.setControl(ControlChange.Toggle(HeadphoneToggle.TOUCH, false))
        )
        session.readStatus(StatusQuery.GENERAL_2_PROFILE)
        session.readStatus(StatusQuery.GENERAL_2_STATE)
        assertEquals(
            SettingsIssue.UNAVAILABLE,
            session.setControl(ControlChange.Toggle(HeadphoneToggle.TOUCH, false))
        )
        assertTrue(headset.controlWrites.isEmpty())
        val change = ControlChange.Toggle(HeadphoneToggle.AUTO_PAUSE, false)
        assertEquals(SettingsIssue.REJECTED, session.setControl(change))
        assertEquals(listOf(listOf(0xf8, 1, 1)), headset.controlWrites)
        assertEquals(true, session.statusUpdates.value.controls.toggles[HeadphoneToggle.AUTO_PAUSE])
    }

    @Test
    fun `voice guidance uses table two and volume does not play a sample prompt`() = runTest {
        val headset = ScriptedHeadset(supportsTable2 = true, supportsVoice = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        session.readStatus(StatusQuery.VOICE_PROFILE)
        session.readStatus(StatusQuery.VOICE_ENABLED)
        session.readStatus(StatusQuery.VOICE_VOLUME)
        assertEquals("ru", session.statusUpdates.value.controls.voiceLanguageTag)
        val toggle = ControlChange.Toggle(HeadphoneToggle.VOICE_GUIDANCE, false)
        val volume = ControlChange.VoiceVolume(-2)
        assertEquals(null, session.setControl(toggle))
        assertEquals(null, session.setControl(volume))
        assertTrue(toggle.matches(session.statusUpdates.value.controls))
        assertTrue(volume.matches(session.statusUpdates.value.controls))
        assertTrue(listOf(0x48, 1, 1) in headset.table2Requests)
        assertTrue(listOf(0x48, 0x20, 0xfe, 1) in headset.table2Requests)
        headset.notifyStatus(byteArrayOf(0x49, 1, 0), table = 0x0e)
        runCurrent()
        assertEquals("ru", session.statusUpdates.value.controls.voiceLanguageTag)
    }

    @Test
    fun `media keys honor call context and confirm playback and volume`() = runTest {
        val headset = ScriptedHeadset(supportsMedia = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        session.readStatus(StatusQuery.MEDIA_STATE)
        session.readStatus(StatusQuery.MUSIC_VOLUME)
        assertEquals(true, session.statusUpdates.value.media.playing)
        assertEquals(35, session.statusUpdates.value.media.musicVolume)
        assertEquals(null, session.controlMedia(MediaAction.PAUSE))
        assertEquals(false, session.statusUpdates.value.media.playing)
        assertEquals(null, session.controlMedia(MediaAction.PREVIOUS))
        assertEquals(null, session.controlMedia(MediaAction.NEXT))
        assertEquals(null, session.setVolume(VolumeChannel.MUSIC, 46))
        assertEquals(46, session.statusUpdates.value.media.musicVolume)
        assertEquals(SettingsIssue.UNAVAILABLE, session.setVolume(VolumeChannel.CALL, 20))

        headset.inCall = true
        session.readStatus(StatusQuery.MEDIA_STATE)
        assertEquals(SettingsIssue.UNAVAILABLE, session.controlMedia(MediaAction.NEXT))
        assertEquals(SettingsIssue.UNAVAILABLE, session.setVolume(VolumeChannel.MUSIC, 25))
        assertEquals(null, session.setVolume(VolumeChannel.CALL, 14))
        assertEquals(14, session.statusUpdates.value.media.callVolume)
        assertEquals(listOf(1, 3, 2), headset.mediaActions)
        assertEquals(listOf(listOf(0x20, 46), listOf(0x21, 14)), headset.volumeWrites)
    }

    @Test
    fun `paired devices are read in table two and malformed updates are ignored`() = runTest {
        val headset = ScriptedHeadset(supportsTable2 = true, supportsPeers = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        session.readStatus(StatusQuery.PEERS)
        assertEquals(null, session.statusUpdates.value.peers)
        session.readStatus(StatusQuery.VOICE_PROFILE)
        session.readStatus(StatusQuery.PEERS)
        val list = listOf(
            HeadphonePeer("Phone", connected = true, audioSource = true),
            HeadphonePeer("PC", connected = false, audioSource = false)
        )
        assertEquals(list, session.statusUpdates.value.peers?.map { it.copy(connectionKey = null) })
        assertTrue(listOf(0x36, 2) in headset.table2Requests)
        headset.notifyStatus(byteArrayOf(0x39, 2, 1, 2), table = 0x0e)
        runCurrent()
        assertEquals(list, session.statusUpdates.value.peers?.map { it.copy(connectionKey = null) })
        headset.notifyStatus(byteArrayOf(0x39, 2, 0, 0), table = 0x0e)
        runCurrent()
        assertEquals(emptyList<HeadphonePeer>(), session.statusUpdates.value.peers)
    }

    @Test
    fun `connection priority selects advertised modern inquiry and is read only`() = runTest {
        val headset = ScriptedHeadset(supportsPriority = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        session.readStatus(StatusQuery.CONNECTION_PRIORITY)
        assertEquals(
            ConnectionPriority.SOUND_QUALITY,
            session.statusUpdates.value.connectionPriority
        )
        headset.notifyStatus(byteArrayOf(0xe9.toByte(), 2, 1))
        runCurrent()
        assertEquals(
            ConnectionPriority.SOUND_QUALITY,
            session.statusUpdates.value.connectionPriority
        )
        headset.notifyStatus(byteArrayOf(0xe9.toByte(), 5, 2, 1))
        runCurrent()
        assertEquals(ConnectionPriority.LOW_LATENCY, session.statusUpdates.value.connectionPriority)
        assertTrue(headset.controlWrites.isEmpty())
    }

    @Test
    fun `link writes only classic priority and verifies with no additional writes`() = runTest {
        val headset = ScriptedHeadset(supportsPriority = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        val stable = LinkChange.Priority(ConnectionPriority.STABILITY)
        var started = 0
        assertEquals(
            null,
            session.writeLinkSetting(stable) {
                started++
                true
            }
        )
        assertEquals(1, started)
        assertEquals(listOf(listOf(0xe8, 5, 1, 0)), headset.controlWrites)
        assertEquals(null, session.verifyLinkSetting(stable))
        assertEquals(
            SettingsIssue.UNAVAILABLE,
            session.writeLinkSetting(LinkChange.Priority(ConnectionPriority.LOW_LATENCY)) {
                error("Must not enable LE Audio")
            }
        )
        headset.priority = 2
        assertEquals(SettingsIssue.UNAVAILABLE, session.writeLinkSetting(stable) { true })
        assertEquals(1, headset.controlWrites.size)
    }

    @Test
    fun `multipoint write resolves capability name and honours cancelled write`() = runTest {
        val headset = ScriptedHeadset(supportsControls = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        val change = LinkChange.Multipoint(false)
        assertEquals(SettingsIssue.UNAVAILABLE, session.writeLinkSetting(change) { false })
        assertTrue(headset.controlWrites.isEmpty())
        assertEquals(null, session.writeLinkSetting(change) { true })
        assertEquals(listOf(listOf(0xd8, 0xd2, 0, 1)), headset.controlWrites)
        assertEquals(null, session.verifyLinkSetting(change))
        assertEquals(1, headset.controlWrites.size)
    }

    @Test
    fun `listening modes confirm effects and preserve remembered BGM room`() = runTest {
        val headset = ScriptedHeadset(supportsListening = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        session.readStatus(StatusQuery.BGM_MODE)
        session.readStatus(StatusQuery.CINEMA_MODE)
        assertEquals(ListeningMode.STANDARD, session.statusUpdates.value.listening.mode)

        val cinema = ListeningChange.Mode(ListeningMode.CINEMA)
        val bgm = ListeningChange.Mode(ListeningMode.BGM)
        val standard = ListeningChange.Mode(ListeningMode.STANDARD)
        assertEquals(null, session.setListening(cinema))
        assertEquals(null, session.setListening(bgm))
        assertEquals(null, session.setListening(ListeningChange.Room(BgmRoom.CAFE)))
        assertEquals(null, session.setListening(standard))
        assertEquals(
            listOf(
                listOf(0xe8, 4, 0),
                listOf(0xe8, 9, 0, 1),
                listOf(0xe8, 9, 0, 2),
                listOf(0xe8, 9, 1, 2),
                listOf(0xe8, 4, 1)
            ),
            headset.controlWrites
        )
        assertEquals(ListeningMode.STANDARD, session.statusUpdates.value.listening.mode)
        assertEquals(BgmRoom.CAFE, session.statusUpdates.value.listening.room)
    }

    @Test
    fun `listening refuses unadvertised controls, calls, and ACK-only changes`() = runTest {
        val bare = ScriptedHeadset()
        val unsupported = Xm6Session(bare)
        backgroundScope.launch { unsupported.monitor {} }
        unsupported.synchronize()
        val bgm = ListeningChange.Mode(ListeningMode.BGM)
        assertEquals(SettingsIssue.UNAVAILABLE, unsupported.setListening(bgm))
        assertTrue(bare.controlWrites.isEmpty())

        val headset = ScriptedHeadset(supportsMedia = true, supportsListening = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        headset.inCall = true
        session.readStatus(StatusQuery.MEDIA_STATE)
        assertEquals(SettingsIssue.UNAVAILABLE, session.setListening(bgm))
        assertTrue(headset.controlWrites.isEmpty())
        headset.inCall = false
        session.readStatus(StatusQuery.MEDIA_STATE)
        headset.applyControls = false
        assertEquals(SettingsIssue.REJECTED, session.setListening(bgm))
        assertEquals(ListeningMode.STANDARD, session.statusUpdates.value.listening.mode)
        assertEquals(1, headset.controlWrites.size)
    }

    @Test
    fun `explicit power off is gated and never emits a factory command`() = runTest {
        val headset = ScriptedHeadset(supportsPowerOff = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        assertTrue(session.statusUpdates.value.canPowerOff)
        assertEquals(false, session.powerOff { false })
        assertTrue(headset.controlWrites.isEmpty())
        assertEquals(true, session.powerOff { true })
        assertEquals(listOf(listOf(0x24, 3, 1)), headset.controlWrites)

        val unsupported = Xm6Session(ScriptedHeadset())
        backgroundScope.launch { unsupported.monitor {} }
        unsupported.synchronize()
        assertEquals(false, unsupported.powerOff { error("Power off is not supported") })
    }

    @Test
    fun `source switch only addresses the current peer and waits for device list readback`() =
        runTest {
            val headset = ScriptedHeadset(
                supportsTable2 = true,
                supportsPeers = true,
                supportsSourceSwitch = true
            )
            val session = Xm6Session(headset)
            backgroundScope.launch { session.monitor {} }
            session.synchronize()
            session.readStatus(StatusQuery.VOICE_PROFILE)
            session.readStatus(StatusQuery.PEERS)
            val key = requireNotNull(session.statusUpdates.value.peers?.last()?.sourceKey)
            assertTrue(key != "00:00:00:00:00:02")
            headset.applyControls = false
            assertEquals(SettingsIssue.REJECTED, session.switchSource(key))
            assertEquals(true, session.statusUpdates.value.peers?.first()?.audioSource)
            headset.applyControls = true
            assertEquals(null, session.switchSource(key))
            assertEquals(true, session.statusUpdates.value.peers?.last()?.audioSource)
            assertEquals(
                listOf(0x3c, 1) + "00:00:00:00:00:02".encodeToByteArray().map(Byte::unsigned),
                headset.table2Requests.last { it.first() == 0x3c }
            )

            headset.secondSourcePresent = false
            assertEquals(SettingsIssue.UNAVAILABLE, session.switchSource(key))
            assertEquals(2, headset.table2Requests.count { it.first() == 0x3c })
        }

    @Test
    fun `safe listening availability never counts as confirmed recording state`() = runTest {
        val headset = ScriptedHeadset(supportsTable2 = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        session.readStatus(StatusQuery.SAFE_LISTENING)
        assertTrue(headset.table2Requests.isEmpty())
        session.readStatus(StatusQuery.VOICE_PROFILE)
        session.readStatus(StatusQuery.SAFE_LISTENING)
        assertEquals(true, session.statusUpdates.value.safeListening.available)
        assertEquals(null, session.statusUpdates.value.safeListening.mode)

        headset.notifyStatus(byteArrayOf(0x59, 0, 0, 1), table = 0x0e)
        runCurrent()
        assertEquals(null, session.statusUpdates.value.safeListening.mode)
        headset.notifyStatus(byteArrayOf(0x59, 2, 0, 0x7f), table = 0x0e)
        runCurrent()
        assertEquals(null, session.statusUpdates.value.safeListening.mode)
        headset.notifyStatus(byteArrayOf(0x59, 2, 0, 1))
        runCurrent()
        assertEquals(null, session.statusUpdates.value.safeListening.mode)
        headset.notifyStatus(byteArrayOf(0x59, 2, 0, 1), table = 0x0e)
        runCurrent()
        val actual = requireNotNull(session.statusUpdates.value.safeListening.mode)
        assertEquals(true, actual.recordingEnabled)
        assertEquals(false, actual.previewEnabled)

        session.readStatus(StatusQuery.SAFE_LISTENING)
        assertEquals(actual, session.statusUpdates.value.safeListening.mode)
        headset.safeListeningAvailability = 1
        session.readStatus(StatusQuery.SAFE_LISTENING)
        assertEquals(false, session.statusUpdates.value.safeListening.available)
        assertEquals(null, session.statusUpdates.value.safeListening.mode)
        assertEquals(listOf(0x06, 0x56, 0x56, 0x56), headset.table2Requests.map { it.first() })
    }

    @Test
    fun `safe listening changes only from matching known state and waits for reported flags`() =
        runTest {
            val headset = ScriptedHeadset(supportsTable2 = true)
            val session = Xm6Session(headset)
            backgroundScope.launch { session.monitor {} }
            session.synchronize()
            session.readStatus(StatusQuery.VOICE_PROFILE)
            session.readStatus(StatusQuery.SAFE_LISTENING)

            val off = SafeListeningMode(false, false)
            val preview = SafeListeningChange(off, SafeListeningPreset.PREVIEW)
            assertEquals(SettingsIssue.UNAVAILABLE, session.setSafeListening(preview) { true })
            headset.notifyStatus(byteArrayOf(0x59, 2, 1, 1), table = 0x0e)
            runCurrent()
            assertEquals(SettingsIssue.UNAVAILABLE, session.setSafeListening(preview) { false })
            assertTrue(headset.table2Requests.none { it.first() == 0x58 })

            assertEquals(null, session.setSafeListening(preview) { true })
            val actual = SafeListeningPreset.PREVIEW.mode
            assertEquals(actual, session.statusUpdates.value.safeListening.mode)
            assertEquals(listOf(0x58, 2, 1, 0), headset.table2Requests.last())
            assertEquals(SettingsIssue.UNAVAILABLE, session.setSafeListening(preview) { true })

            headset.ignoreSafeListeningEvent = true
            val recording = SafeListeningChange(actual, SafeListeningPreset.RECORDING)
            assertEquals(SettingsIssue.UNAVAILABLE, session.setSafeListening(recording) { true })
            assertEquals(null, session.statusUpdates.value.safeListening.mode)
            assertEquals(listOf(0x58, 2, 0, 1), headset.table2Requests.last())
            assertEquals(2, headset.table2Requests.count { it.first() == 0x58 })
        }

    @Test
    fun `connecting a saved peer is one Classic request with device readback`() = runTest {
        val headset = ScriptedHeadset(
            supportsTable2 = true,
            supportsControls = true,
            supportsStatus = true,
            supportsPriority = true,
            supportsMedia = true,
            supportsPeers = true
        )
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        for (query in listOf(
            StatusQuery.CODEC,
            StatusQuery.VOICE_PROFILE,
            StatusQuery.GENERAL_2_PROFILE,
            StatusQuery.GENERAL_2_STATE,
            StatusQuery.MEDIA_STATE,
            StatusQuery.PEERS
        )) {
            session.readStatus(query)
        }
        val key = requireNotNull(session.statusUpdates.value.peers?.last()?.connectionKey)
        assertTrue(key != "00:00:00:00:00:02")
        val expected = listOf(0x3c, 2, 1) +
            "00:00:00:00:00:02".encodeToByteArray().map(Byte::unsigned)

        headset.inCall = true
        assertEquals(SettingsIssue.UNAVAILABLE, session.connectPeer(key) { true })
        assertTrue(headset.table2Requests.none { it.first() == 0x3c })
        headset.inCall = false
        session.readStatus(StatusQuery.MEDIA_STATE)
        assertEquals(SettingsIssue.UNAVAILABLE, session.connectPeer(key) { false })
        assertTrue(headset.table2Requests.none { it.first() == 0x3c })
        headset.applyControls = false
        assertEquals(SettingsIssue.PEER_UNVERIFIED, session.connectPeer(key) { true })
        assertEquals(listOf(expected), headset.table2Requests.filter { it.first() == 0x3c })
        assertEquals(false, session.statusUpdates.value.peers?.last()?.connected)

        headset.applyControls = true
        assertEquals(null, session.connectPeer(key) { true })
        val connected = requireNotNull(session.statusUpdates.value.peers?.last())
        assertEquals(key, connected.connectionKey)
        assertEquals(true, connected.connected)
        assertEquals(false, connected.audioSource)
        assertEquals(SettingsIssue.UNAVAILABLE, session.connectPeer(key) { true })
        assertEquals(
            listOf(expected, expected),
            headset.table2Requests.filter {
                it.first() == 0x3c
            }
        )
    }

    @Test
    fun `Classic pairing is user initiated and confirmation uses state not ACK`() = runTest {
        val headset = ScriptedHeadset(
            supportsTable2 = true,
            supportsStatus = true,
            supportsPeers = true
        )
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        session.readStatus(StatusQuery.VOICE_PROFILE)
        session.readStatus(StatusQuery.PAIRING_MODE)
        assertEquals(false, session.statusUpdates.value.pairingMode)
        assertEquals(SettingsIssue.UNAVAILABLE, session.startClassicPairing())
        assertTrue(headset.table2Requests.none { it.first() == 0x34 })

        session.readStatus(StatusQuery.CODEC)
        headset.applyControls = false
        assertEquals(SettingsIssue.REJECTED, session.startClassicPairing())
        assertEquals(false, session.statusUpdates.value.pairingMode)
        headset.applyControls = true
        assertEquals(null, session.startClassicPairing())
        assertEquals(true, session.statusUpdates.value.pairingMode)
        assertEquals(null, session.startClassicPairing())
        assertEquals(
            List(2) { listOf(0x34, 2, 1, 0) },
            headset.table2Requests.filter { it.first() == 0x34 }
        )
        headset.notifyStatus(byteArrayOf(0x35, 2, 0, 0), table = 0x0e)
        runCurrent()
        assertEquals(false, session.statusUpdates.value.pairingMode)
    }

    @Test
    fun `pairing does not write when headset is using LE Audio`() = runTest {
        val headset = ScriptedHeadset(
            supportsTable2 = true,
            supportsStatus = true,
            supportsPeers = true
        ).apply { activeCodec = 0x30 }
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        session.readStatus(StatusQuery.VOICE_PROFILE)
        session.readStatus(StatusQuery.CODEC)
        assertEquals(SettingsIssue.UNAVAILABLE, session.startClassicPairing())
        assertTrue(headset.table2Requests.none { it.first() == 0x34 })
    }

    @Test
    fun `self voice toggle preserves both dedicated call volume bytes`() = runTest {
        val headset = ScriptedHeadset(supportsControls = true, supportsCallMonitor = true)
        val session = Xm6Session(headset)
        backgroundScope.launch { session.monitor {} }
        session.synchronize()
        session.readStatus(StatusQuery.CALL_MONITOR)
        val change = ControlChange.Toggle(HeadphoneToggle.SIDETONE, false)
        assertEquals(null, session.setControl(change))
        assertEquals(listOf(listOf(0xf8, 8, 1, 3, 5)), headset.controlWrites)
        assertTrue(change.matches(session.statusUpdates.value.controls))
    }

    private class ScriptedHeadset(
        private val supportsTable2: Boolean = false,
        private val supportsStatus: Boolean = false,
        private val supportsControls: Boolean = false,
        private val supportsVoice: Boolean = false,
        private val supportsMedia: Boolean = false,
        private val supportsPeers: Boolean = false,
        private val supportsPriority: Boolean = false,
        private val supportsListening: Boolean = false,
        private val supportsPowerOff: Boolean = false,
        private val supportsSourceSwitch: Boolean = false,
        private val supportsCallMonitor: Boolean = false
    ) : ByteTransport {
        private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
        private var replySequence = 0
        var sentSet: ByteArray? = null
        var modeReads = 0
        var applyAmbientPreset = false
        val ambientWrites = mutableListOf<ByteArray>()
        private var ambient = byteArrayOf(NC_ASM_RET.toByte(), 0x19, 1, 1, 0, 1, 12, 1, 2)
        var acknowledgedReplies = 0
        var ignoreModeRead = false
        var ignoreEqualizerCapability = false
        var applyEqualizer = false
        var equalizerReads = 0
        var activeCodec: Byte = 0x10
        private var pairingMode: Byte = 0
        var secondSourcePresent = true
        private var sourceSlot: Byte = 1
        private var extraPeerConnected = false
        var applyControls = true
        val controlWrites = mutableListOf<List<Int>>()
        private val namedSettings = mutableMapOf(0xd1 to 0, 0xd2 to 0, 0xd4 to 1)
        private val systemSettings = mutableMapOf(
            1 to byteArrayOf(0),
            0x08 to byteArrayOf(0, 3, 5),
            0x0f to byteArrayOf(1),
            0x0c to byteArrayOf(1, 1)
        )
        var inCall = false
        private var playback: Byte = 1
        private val volumes = mutableMapOf(0x20 to 35, 0x21 to 12)
        val mediaActions = mutableListOf<Int>()
        val volumeWrites = mutableListOf<List<Int>>()
        private var conversation = byteArrayOf(0, 3)
        private var voiceEnabled: Byte = 0
        private var voiceVolume: Byte = 0
        private var buttonCycle: Byte = 1
        private var autoPower = byteArrayOf(0x10, 0x10)
        var applyDsee = false
        var dseeWrites = 0
        private var dsee: Byte = 0
        var priority: Byte = 0
        private var bgm: Byte = 1
        private var room: Byte = 1
        private var cinema: Byte = 1
        var pressureLevel = 73
        var safeListeningAvailability: Byte = 0
        var ignoreSafeListeningEvent = false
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
                    0x06 -> {
                        val features = buildList {
                            add(0x52)
                            if (supportsVoice) add(0x42)
                            if (supportsPeers) add(0x33)
                            if (supportsSourceSwitch) add(0x31)
                        }
                        reply(
                            byteArrayOf(0x07, 0, features.size.toByte()) +
                                features.flatMap { listOf(it.toByte(), 0.toByte()) }.toByteArray(),
                            table = 0x0e
                        )
                    }

                    0x32 -> reply(byteArrayOf(0x33, 2, pairingMode, 0), table = 0x0e)

                    0x34 -> if (applyControls) pairingMode = frame.payload[2]

                    0x36 -> {
                        val second = if (extraPeerConnected ||
                            (supportsSourceSwitch && secondSourcePresent)
                        ) {
                            2
                        } else {
                            0
                        }
                        val source = if (secondSourcePresent) sourceSlot else 1
                        reply(
                            byteArrayOf(0x37, 2, 2) + peer("Phone", 1, 1) +
                                peer("PC", second, 2) + byteArrayOf(source),
                            table = 0x0e
                        )
                    }

                    0x3c -> {
                        if (frame.payload[1].unsigned() == 1) {
                            assertEquals("00:00:00:00:00:02", frame.payload.decodeToString(2))
                            if (applyControls) sourceSlot = 2
                        } else {
                            assertEquals(2, frame.payload[1].unsigned())
                            assertEquals(1, frame.payload[2].unsigned())
                            assertEquals("00:00:00:00:00:02", frame.payload.decodeToString(3))
                            if (applyControls) extraPeerConnected = true
                        }
                    }

                    0x46 -> when (frame.payload[1].unsigned()) {
                        1 -> reply(byteArrayOf(0x47, 1, voiceEnabled, 0x0a), table = 0x0e)
                        0x20 -> reply(byteArrayOf(0x47, 0x20, voiceVolume), table = 0x0e)
                        else -> error("Unexpected voice query")
                    }

                    0x48 -> when (frame.payload[1].unsigned()) {
                        1 -> voiceEnabled = frame.payload[2]
                        0x20 -> voiceVolume = frame.payload[2]
                        else -> error("Unexpected voice write")
                    }

                    0x50 -> reply(byteArrayOf(0x51, 2, 1, 0, 0, 0, 1, 5, 1), table = 0x0e)

                    0x56 -> reply(
                        byteArrayOf(0x57, 2, safeListeningAvailability),
                        table = 0x0e
                    )

                    0x58 -> if (!ignoreSafeListeningEvent) {
                        val event = frame.payload.copyOf().apply { this[0] = 0x59 }
                        reply(event, table = 0x0e)
                    }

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

                0x06 -> {
                    val features = buildList {
                        add(0x6d)
                        if (supportsControls) {
                            addAll(listOf(0x69, 0x25, 0xfc, 0xf1, 0xff, 0xd1, 0xd2, 0xd4))
                        }
                        if (supportsStatus) addAll(listOf(0x28, 0x12, 0xe2))
                        if (supportsMedia) add(0xa1)
                        if (supportsPriority) addAll(listOf(0xe3, 0xe7))
                        if (supportsListening) addAll(listOf(0xeb, 0xe5))
                        if (supportsPowerOff) add(0x23)
                        if (supportsCallMonitor) add(0xf8)
                    }
                    reply(
                        byteArrayOf(0x07, 0, features.size.toByte()) +
                            features.flatMap { listOf(it.toByte(), 0.toByte()) }.toByteArray()
                    )
                }

                0xa2 -> reply(
                    byteArrayOf(0xa3.toByte(), 1, 0, playback, if (inCall) 1 else 0)
                )

                0xa4 -> {
                    val action = frame.payload[3].unsigned()
                    mediaActions += action
                    if (action == 1) playback = 2
                    if (action == 7) playback = 1
                }

                0xa6 -> reply(
                    byteArrayOf(
                        0xa7.toByte(),
                        frame.payload[1],
                        volumes.getValue(frame.payload[1].unsigned()).toByte()
                    )
                )

                0xa8 -> {
                    val fields = frame.payload.drop(1).map(Byte::unsigned)
                    volumeWrites += fields
                    volumes[fields[0]] = fields[1]
                }

                0x22 -> {
                    assertArrayEquals(byteArrayOf(0x22, 8), frame.payload)
                    reply(byteArrayOf(0x23, 8, 64, 1, 10))
                }

                0x12 -> reply(byteArrayOf(0x13, 2, activeCodec))

                0xe2 -> reply(byteArrayOf(0xe3.toByte(), 1, 0))

                0xe6 -> {
                    val inquiry = frame.payload[1]
                    val value = when (inquiry.unsigned()) {
                        1 -> byteArrayOf(dsee)
                        4 -> byteArrayOf(cinema)
                        5 -> byteArrayOf(priority)
                        9 -> byteArrayOf(bgm, room)
                        else -> error("Unexpected audio inquiry")
                    }
                    reply(byteArrayOf(0xe7.toByte(), inquiry) + value)
                }

                0xe8 -> when (frame.payload[1].unsigned()) {
                    4 -> recordControl(frame.payload) { cinema = frame.payload[2] }

                    5 -> recordControl(frame.payload) { priority = frame.payload[2] }

                    9 -> recordControl(frame.payload) {
                        bgm = frame.payload[2]
                        room = frame.payload[3]
                    }

                    else -> {
                        dseeWrites++
                        if (applyDsee) dsee = frame.payload[2]
                    }
                }

                NC_ASM_GET -> {
                    if (frame.payload[1].unsigned() == 0x30) {
                        reply(byteArrayOf(NC_ASM_RET.toByte(), 0x30, buttonCycle))
                        return
                    }
                    modeReads++
                    if (!ignoreModeRead) {
                        reply(ambient)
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

                NC_ASM_SET -> {
                    if (frame.payload[1].unsigned() == 0x30) {
                        recordControl(frame.payload) { buttonCycle = frame.payload[2] }
                    } else {
                        sentSet = frame.payload
                        ambientWrites += frame.payload
                        if (applyAmbientPreset) {
                            ambient = frame.payload.copyOf().apply { this[0] = NC_ASM_RET.toByte() }
                        }
                    }
                }

                0xd0 -> {
                    val subject = when (frame.payload[1].unsigned()) {
                        0xd1 -> "TOUCH_PANEL_SETTING"
                        0xd4 -> "SIDETONE_SETTING"
                        else -> "MULTIPOINT_SETTING"
                    }.encodeToByteArray()
                    reply(
                        byteArrayOf(0xd1.toByte(), frame.payload[1], 0, 1, subject.size.toByte()) +
                            subject + byteArrayOf(0)
                    )
                }

                0xd6 -> {
                    val value = namedSettings.getValue(frame.payload[1].unsigned()).toByte()
                    reply(byteArrayOf(0xd7.toByte(), frame.payload[1], 0, value))
                }

                0xd8 -> recordControl(frame.payload) {
                    namedSettings[frame.payload[1].unsigned()] = frame.payload[3].unsigned()
                }

                0xf6 -> reply(
                    byteArrayOf(0xf7.toByte(), frame.payload[1]) +
                        systemSettings.getValue(frame.payload[1].unsigned())
                )

                0xf8 -> recordControl(frame.payload) {
                    val inquiry = frame.payload[1].unsigned()
                    systemSettings[inquiry] = frame.payload.copyOfRange(2, frame.payload.size)
                }

                0xfa -> reply(byteArrayOf(0xfb.toByte(), 0x0c) + conversation)

                0xfc -> recordControl(frame.payload) {
                    conversation = frame.payload.drop(2).toByteArray()
                }

                0x24 -> recordControl(frame.payload) { }

                0x26 -> reply(byteArrayOf(0x27, 5) + autoPower)

                0x28 -> recordControl(frame.payload) {
                    autoPower = frame.payload.drop(2).toByteArray()
                }

                else -> error("Unexpected command")
            }
        }

        suspend fun notify(settled: Boolean, enabled: Byte) {
            val status: Byte = if (settled) 1 else 0
            reply(byteArrayOf(NC_ASM_NOTIFY.toByte(), 0x19, status, enabled, 0, 1, 12, 1, 2))
        }

        private inline fun recordControl(payload: ByteArray, apply: () -> Unit) {
            controlWrites += payload.map(Byte::unsigned)
            if (applyControls) apply()
        }

        suspend fun notifyStatus(payload: ByteArray, table: Int = 0x0c) = reply(payload, table)

        private fun peer(name: String, slot: Int, addressSuffix: Int): ByteArray =
            "00:00:00:00:00:0$addressSuffix".encodeToByteArray() +
                byteArrayOf(slot.toByte(), 0, 0, 0, name.length.toByte()) + name.encodeToByteArray()

        private suspend fun reply(payload: ByteArray, table: Int = 0x0c) {
            incoming.send(MdrFrame(table, replySequence, payload).encode())
            replySequence = replySequence xor 1
        }

        override fun close() {
            incoming.close()
        }
    }
}
