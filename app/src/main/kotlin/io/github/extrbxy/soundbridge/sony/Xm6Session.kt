package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.AmbientSettings
import io.github.extrbxy.soundbridge.device.AudioCodec
import io.github.extrbxy.soundbridge.device.ConnectionPriority
import io.github.extrbxy.soundbridge.device.ControlChange
import io.github.extrbxy.soundbridge.device.DeviceSession
import io.github.extrbxy.soundbridge.device.EqualizerState
import io.github.extrbxy.soundbridge.device.HeadphoneControls
import io.github.extrbxy.soundbridge.device.HeadphoneMedia
import io.github.extrbxy.soundbridge.device.HeadphonePeer
import io.github.extrbxy.soundbridge.device.HeadphoneStatus
import io.github.extrbxy.soundbridge.device.HeadphoneToggle
import io.github.extrbxy.soundbridge.device.LinkChange
import io.github.extrbxy.soundbridge.device.ListeningChange
import io.github.extrbxy.soundbridge.device.ListeningMode
import io.github.extrbxy.soundbridge.device.ListeningSettings
import io.github.extrbxy.soundbridge.device.MediaAction
import io.github.extrbxy.soundbridge.device.SafeListeningChange
import io.github.extrbxy.soundbridge.device.SafeListeningStatus
import io.github.extrbxy.soundbridge.device.SettingsIssue
import io.github.extrbxy.soundbridge.device.SoundPressure
import io.github.extrbxy.soundbridge.device.StatusQuery
import io.github.extrbxy.soundbridge.device.UnsupportedDeviceException
import io.github.extrbxy.soundbridge.device.VolumeChannel
import io.github.extrbxy.soundbridge.device.canConnectPeer
import io.github.extrbxy.soundbridge.device.canStartClassicPairing
import io.github.extrbxy.soundbridge.device.clear
import io.github.extrbxy.soundbridge.device.isAvailable
import io.github.extrbxy.soundbridge.device.matches
import io.github.extrbxy.soundbridge.device.matchesPreset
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
    private var controls = Xm6Controls(features, false)
    private var media = Xm6Media(features)
    private var listening = Xm6Listening(features)
    private val peers = Xm6Peers()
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
        controls = Xm6Controls(features, supportsTable2)
        media = Xm6Media(features)
        listening = Xm6Listening(features)
        if (0x6d !in features) {
            throw UnsupportedDeviceException()
        }

        val ambient = readSettledMode()
        status.value = status.value.copy(canPowerOff = POWER_OFF_FEATURE in features)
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

    override suspend fun applyTransparencyPreset(
        preset: AmbientSettings,
        onWriteAllowed: () -> Boolean
    ): AmbientMode? {
        check(initialized)
        val before = readSettledMode()
        val payload = before.writeTransparencyPreset(preset) ?: return before.mode
        if (!onWriteAllowed()) return null
        if (before.mode != AmbientMode.AMBIENT_SOUND ||
            before.settings?.matchesPreset(preset) != true
        ) {
            exchange(payload, responseCommand = null)
            return readSettledMode().mode
        }
        return before.mode
    }

    override suspend fun readSoundPressure(): SoundPressure {
        check(initialized)
        if (!supportsTable2) return SoundPressure.Unavailable.UNSUPPORTED
        if (!pressureProfileChecked) {
            exchange(
                byteArrayOf(Xm6SoundPressure.GET_SUPPORT.toByte(), 0),
                Xm6SoundPressure.RET_SUPPORT,
                optionalReply = true,
                table = TABLE_2
            )
            if (!pressureProfileChecked) return SoundPressure.Unavailable.NO_READING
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

            StatusQuery.CONNECTION_PRIORITY -> {
                val inquiry = Xm6Status.priorityInquiry(features) ?: return
                readStatusParam(Xm6Status.GET_AUDIO, inquiry, Xm6Status.RET_AUDIO)
            }

            StatusQuery.MEDIA_STATE -> {
                val player = media.player ?: return
                readStatusParam(Xm6Media.GET_STATE, player, Xm6Media.RET_STATE)
            }

            StatusQuery.MUSIC_VOLUME, StatusQuery.CALL_VOLUME -> {
                val channel = if (query == StatusQuery.CALL_VOLUME) {
                    VolumeChannel.CALL
                } else {
                    VolumeChannel.MUSIC
                }
                val inquiry = media.volumeInquiry(channel) ?: return
                readStatusParam(Xm6Media.GET_VOLUME, inquiry, Xm6Media.RET_VOLUME)
            }

            StatusQuery.PEERS -> readPeers()

            StatusQuery.PAIRING_MODE -> readPairingMode()

            StatusQuery.SAFE_LISTENING -> {
                val inquiry = pressureInquiry ?: return
                exchange(
                    byteArrayOf(Xm6SafeListening.GET_AVAILABILITY.toByte(), inquiry.toByte()),
                    Xm6SafeListening.RET_AVAILABILITY,
                    optionalReply = true,
                    table = TABLE_2
                )
            }

            StatusQuery.BGM_MODE, StatusQuery.CINEMA_MODE -> {
                val inquiry = if (query == StatusQuery.BGM_MODE) {
                    listening.bgmInquiry
                } else {
                    listening.cinemaInquiry
                } ?: return
                readStatusParam(Xm6Status.GET_AUDIO, inquiry, Xm6Status.RET_AUDIO)
            }

            StatusQuery.DSEE_ACTIVE -> {
                if (Xm6Status.DSEE_FEATURE !in features) return
                readStatusParam(
                    Xm6Status.GET_AUDIO_STATUS,
                    Xm6Status.UPSCALING,
                    Xm6Status.RET_AUDIO_STATUS
                )
            }

            else -> {
                val route = controls.query(query) ?: return
                readControl(route)
            }
        }
    }

    override suspend fun writeLinkSetting(
        change: LinkChange,
        onWriteStarted: () -> Boolean
    ): SettingsIssue? {
        check(initialized)
        val current = status.value
        if (current.codec == AudioCodec.LC3 ||
            current.connectionPriority == ConnectionPriority.LOW_LATENCY ||
            (change is LinkChange.Priority && change.mode == ConnectionPriority.LOW_LATENCY)
        ) {
            return SettingsIssue.UNAVAILABLE
        }
        val payload = readLink(change) ?: return SettingsIssue.UNAVAILABLE
        if (payload.matches) return null
        val write = when (change) {
            is LinkChange.Multipoint -> byteArrayOf(
                0xd8.toByte(),
                payload.inquiry.toByte(),
                0,
                if (change.enabled) 0 else 1
            )

            is LinkChange.Priority -> {
                if (payload.lowLatency) return SettingsIssue.UNAVAILABLE
                val mode: Byte = if (change.mode == ConnectionPriority.SOUND_QUALITY) 0 else 1
                val set = byteArrayOf(Xm6Status.SET_AUDIO.toByte(), payload.inquiry.toByte(), mode)
                // Classic/LE variant carries an extra confirmation flag, after our own dialog.
                if (payload.inquiry == 5) set + 0.toByte() else set
            }
        }
        if (status.value.codec == AudioCodec.LC3 ||
            status.value.connectionPriority == ConnectionPriority.LOW_LATENCY
        ) {
            return SettingsIssue.UNAVAILABLE
        }
        if (!onWriteStarted()) return SettingsIssue.UNAVAILABLE
        exchange(write, responseCommand = null)
        return null
    }

    override suspend fun verifyLinkSetting(change: LinkChange): SettingsIssue? {
        check(initialized)
        var present = false
        repeat(3) { attempt ->
            if (attempt != 0) delay(350)
            val actual = readLink(change) ?: return@repeat
            if (actual.matches) return null
            present = true
        }
        return if (present) SettingsIssue.REJECTED else SettingsIssue.LINK_UNVERIFIED
    }

    private suspend fun readLink(change: LinkChange): LinkReading? = when (change) {
        is LinkChange.Multipoint -> readMultipoint(change.enabled)
        is LinkChange.Priority -> readPriority(change.mode)
    }

    private suspend fun readPriority(expected: ConnectionPriority): LinkReading? {
        val inquiry = Xm6Status.priorityInquiry(features) ?: return null
        val response = readStatusParam(Xm6Status.GET_AUDIO, inquiry, Xm6Status.RET_AUDIO)
            ?: return null
        val actual = Xm6Status.update(HeadphoneStatus(), response, features).connectionPriority
            ?: return null
        return LinkReading(inquiry, actual == expected, actual == ConnectionPriority.LOW_LATENCY)
    }

    private suspend fun readMultipoint(expected: Boolean): LinkReading? {
        for (profile in generalProfiles) {
            if (controls.multipointQuery() != null) break
            val route = controls.query(profile) ?: continue
            readControl(route)
        }
        val route = controls.multipointQuery() ?: return null
        val response = readControl(route) ?: return null
        val values = controls.update(HeadphoneControls(), response)
        val actual = values.toggles[HeadphoneToggle.MULTIPOINT] ?: return null
        return LinkReading(route.inquiry, actual == expected)
    }

    private data class LinkReading(
        val inquiry: Int,
        val matches: Boolean,
        val lowLatency: Boolean = false
    )

    override suspend fun controlMedia(action: MediaAction): SettingsIssue? {
        check(initialized)
        val player = media.player ?: return SettingsIssue.UNAVAILABLE
        val before = readPlayer(player) ?: return SettingsIssue.UNAVAILABLE
        if (!before.controlAvailable || !status.value.media.controlAvailable) {
            return SettingsIssue.UNAVAILABLE
        }
        val expected = when (action) {
            MediaAction.PLAY -> true
            MediaAction.PAUSE -> false
            else -> null
        }
        if (expected != null && before.playing == expected) return null
        exchange(media.action(player, action), responseCommand = null)
        // Track keys are momentary. Never mark a track as changed or resend it on timeout.
        if (expected == null) return null
        return confirmMedia({ readPlayer(player)?.playing }) { it == expected }
    }

    override suspend fun setVolume(channel: VolumeChannel, value: Int): SettingsIssue? {
        check(initialized)
        if (value !in 0..100) return SettingsIssue.UNAVAILABLE
        val player = media.player ?: return SettingsIssue.UNAVAILABLE
        val inquiry = media.volumeInquiry(channel) ?: return SettingsIssue.UNAVAILABLE
        val context = readPlayer(player) ?: return SettingsIssue.UNAVAILABLE
        val inCall = channel == VolumeChannel.CALL
        if (context.inCall != inCall) return SettingsIssue.UNAVAILABLE
        val before = readVolume(channel, inquiry) ?: return SettingsIssue.UNAVAILABLE
        // A notification may switch between music and a call during the volume query.
        if (status.value.media.inCall != inCall) return SettingsIssue.UNAVAILABLE
        if (before == value) return null
        exchange(
            byteArrayOf(Xm6Media.SET_VOLUME.toByte(), inquiry.toByte(), value.toByte()),
            responseCommand = null
        )
        return confirmMedia({ readVolume(channel, inquiry) }) { it == value }
    }

    private suspend fun readPlayer(player: Int): HeadphoneMedia? =
        readStatusParam(Xm6Media.GET_STATE, player, Xm6Media.RET_STATE)?.let {
            media.update(HeadphoneMedia(), it)
        }

    private suspend fun readVolume(channel: VolumeChannel, inquiry: Int): Int? =
        readStatusParam(Xm6Media.GET_VOLUME, inquiry, Xm6Media.RET_VOLUME)?.let {
            media.update(HeadphoneMedia(), it).volume(channel)
        }

    private suspend fun <T> confirmMedia(
        read: suspend () -> T?,
        confirmed: (T) -> Boolean
    ): SettingsIssue? {
        var valid = false
        repeat(3) { attempt ->
            if (attempt != 0) delay(150)
            val actual = read() ?: return@repeat
            if (confirmed(actual)) return null
            valid = true
        }
        return if (valid) SettingsIssue.REJECTED else SettingsIssue.UNAVAILABLE
    }

    override suspend fun startClassicPairing(): SettingsIssue? {
        check(initialized)
        val before = readPairingMode() ?: return SettingsIssue.UNAVAILABLE
        if (before) return null
        if (!status.value.canStartClassicPairing()) return SettingsIssue.UNAVAILABLE
        val packet = peers.pairingPacket() ?: return SettingsIssue.UNAVAILABLE
        exchange(packet, responseCommand = null, table = TABLE_2)
        return confirmMedia(::readPairingMode) { it }
    }

    private suspend fun readPairingMode(): Boolean? {
        val inquiry = peers.pairingInquiry ?: return null
        val response = exchange(
            byteArrayOf(Xm6Peers.GET_PAIRING.toByte(), inquiry.toByte()),
            Xm6Peers.RET_PAIRING,
            optionalReply = true,
            table = TABLE_2
        ) ?: return null
        return peers.pairingStatus(response)
    }

    override suspend fun switchSource(key: String): SettingsIssue? {
        check(initialized)
        val devices = readPeers() ?: return SettingsIssue.UNAVAILABLE
        val target = devices.firstOrNull { it.connected && it.sourceKey == key }
            ?: return SettingsIssue.UNAVAILABLE
        if (target.audioSource) return null
        val latest = status.value.peers ?: return SettingsIssue.UNAVAILABLE
        if (latest.any { it.sourceKey == key && it.audioSource }) return null
        if (latest.none { it.connected && it.sourceKey == key } ||
            latest.count { it.connected } < 2 || status.value.codec == AudioCodec.LC3 ||
            status.value.media.inCall == true
        ) {
            return SettingsIssue.UNAVAILABLE
        }
        val payload = peers.sourcePacket(key) ?: return SettingsIssue.UNAVAILABLE
        exchange(payload, responseCommand = null, table = TABLE_2)
        return confirmMedia({ readPeers()?.firstOrNull { it.sourceKey == key } }) {
            it.audioSource
        }
    }

    override suspend fun connectPeer(key: String, onWriteStarted: () -> Boolean): SettingsIssue? {
        check(initialized)
        val player = media.player ?: return SettingsIssue.UNAVAILABLE
        val visible = status.value
        if (!visible.canConnectPeer() || visible.peers?.any {
                !it.connected && it.connectionKey == key
            } != true
        ) {
            return SettingsIssue.UNAVAILABLE
        }
        if (readMultipoint(true)?.matches != true || readPlayer(player)?.inCall != false) {
            return SettingsIssue.UNAVAILABLE
        }
        val fresh = readPeers() ?: return SettingsIssue.UNAVAILABLE
        if (fresh.any { it.connectionKey == key && it.connected }) return null
        val latest = status.value
        if (!latest.canConnectPeer() || fresh.count { it.connected } != 1 ||
            fresh.none { it.connectionKey == key && !it.connected } ||
            latest.peers?.any { it.connectionKey == key && !it.connected } != true
        ) {
            return SettingsIssue.UNAVAILABLE
        }
        val payload = peers.connectPacket(key) ?: return SettingsIssue.UNAVAILABLE
        if (!onWriteStarted()) return SettingsIssue.UNAVAILABLE
        exchange(payload, responseCommand = null, table = TABLE_2)
        // Connection may take a few seconds. Only query; never retry the write.
        repeat(5) { attempt ->
            if (attempt != 0) delay(500)
            val actual = readPeers()?.firstOrNull { it.connectionKey == key }
            if (actual?.connected == true) return null
        }
        // A powered-off peer can remain paired without accepting the connection.
        return SettingsIssue.PEER_UNVERIFIED
    }

    private suspend fun readPeers(): List<HeadphonePeer>? {
        val inquiry = peers.inquiry ?: return null
        val reply = exchange(
            byteArrayOf(Xm6Peers.GET.toByte(), inquiry.toByte()),
            Xm6Peers.RET,
            optionalReply = true,
            table = TABLE_2
        ) ?: return null
        return peers.parse(reply, commit = false)
    }

    override suspend fun powerOff(onWriteStarted: () -> Boolean): Boolean {
        check(initialized)
        if (POWER_OFF_FEATURE !in features || !onWriteStarted()) return false
        // Explicit user power-off, never the reset/factory value.
        exchange(byteArrayOf(0x24, 0x03, 0x01), responseCommand = null)
        return true
    }

    override suspend fun setSafeListening(
        change: SafeListeningChange,
        onWriteAllowed: () -> Boolean
    ): SettingsIssue? {
        check(initialized)
        val inquiry = pressureInquiry ?: return SettingsIssue.UNAVAILABLE
        val before = status.value.safeListening
        if (before.available != true || before.mode != change.expected || !onWriteAllowed()) {
            return SettingsIssue.UNAVAILABLE
        }
        val desired = change.preset.mode
        if (before.mode == desired) return null
        val response = exchange(
            Xm6SafeListening.setMode(inquiry, desired),
            Xm6SafeListening.EVENT_MODE,
            optionalReply = true,
            table = TABLE_2
        )
        val actual = response?.let { Xm6SafeListening.modeEvent(it, inquiry) }
        val currentStatus = status.value
        if (actual == null) {
            // 0x57 cannot refresh the mode; do not retain the pre-write state as confirmed.
            if (currentStatus.safeListening == before) {
                status.value = currentStatus.copy(safeListening = before.copy(mode = null))
            }
            return SettingsIssue.UNAVAILABLE
        }
        if (currentStatus.safeListening.available != true ||
            currentStatus.safeListening.mode != actual
        ) {
            return SettingsIssue.UNAVAILABLE
        }
        return if (actual == desired) null else SettingsIssue.REJECTED
    }

    override suspend fun setListening(change: ListeningChange): SettingsIssue? {
        check(initialized)
        val before = readListening()
        if (before.mode == null || status.value.media.inCall == true) {
            return SettingsIssue.UNAVAILABLE
        }
        if (change.matches(before)) return null
        val restrictBgm = listening.bgmRestrictedOnLe && status.value.codec == AudioCodec.LC3
        val command = when (change) {
            is ListeningChange.Room -> {
                if (before.mode != ListeningMode.BGM || restrictBgm) {
                    return SettingsIssue.UNAVAILABLE
                }
                listening.bgm(true, change.value)
            }

            is ListeningChange.Mode -> {
                val mode = change.value
                if (mode !in before.available || (mode == ListeningMode.BGM && restrictBgm)) {
                    return SettingsIssue.UNAVAILABLE
                }
                when (mode) {
                    ListeningMode.BGM -> before.room?.let { listening.bgm(true, it) }

                    ListeningMode.CINEMA -> listening.cinema(true)

                    ListeningMode.STANDARD -> if (before.bgmEnabled == true) {
                        before.room?.let { listening.bgm(false, it) }
                    } else {
                        listening.cinema(false)
                    }
                }
            }
        } ?: return SettingsIssue.UNAVAILABLE
        exchange(command, responseCommand = null)
        var secondWrite = false
        var valid = false
        repeat(3) { attempt ->
            if (attempt != 0) delay(150)
            val actual = readListening()
            if (actual.mode == null) return@repeat
            if (change.matches(actual)) return null
            valid = true
            // Some variants retain the Cinema preference underneath an active BGM filter.
            if (!secondWrite && change == ListeningChange.Mode(ListeningMode.STANDARD) &&
                before.bgmEnabled == true && actual.bgmEnabled == false &&
                actual.cinemaEnabled == true && status.value.media.inCall != true
            ) {
                val disableCinema = listening.cinema(false) ?: return SettingsIssue.UNAVAILABLE
                exchange(disableCinema, responseCommand = null)
                secondWrite = true
                valid = false
            }
        }
        if (!valid) status.value = status.value.copy(listening = listening.empty())
        return if (valid) SettingsIssue.REJECTED else SettingsIssue.UNAVAILABLE
    }

    private suspend fun readListening(): ListeningSettings {
        var current = listening.empty()
        for (inquiry in listOfNotNull(listening.bgmInquiry, listening.cinemaInquiry)) {
            val reply = readStatusParam(Xm6Status.GET_AUDIO, inquiry, Xm6Status.RET_AUDIO)
            if (reply != null) current = listening.update(current, reply)
        }
        return current
    }

    override suspend fun setControl(change: ControlChange): SettingsIssue? {
        check(initialized)
        val route = controls.query(change) ?: return SettingsIssue.UNAVAILABLE
        val read = readControl(route)
            ?: return SettingsIssue.UNAVAILABLE
        val before = controls.update(HeadphoneControls(), read, route.table2)
        if (!change.isAvailable(before)) return SettingsIssue.UNAVAILABLE
        if (change.matches(before)) return null
        val write = controls.write(change, read) ?: return SettingsIssue.UNAVAILABLE
        exchange(write, responseCommand = null, table = if (route.table2) TABLE_2 else TABLE_1)
        var valid = false
        repeat(3) { attempt ->
            if (attempt != 0) delay(150)
            val actual = readControl(route)?.let {
                controls.update(HeadphoneControls(), it, route.table2)
            } ?: return@repeat
            if (change.matches(actual)) return null
            valid = valid || change.isAvailable(actual)
        }
        if (!valid) {
            status.value = status.value.copy(controls = change.clear(status.value.controls))
        }
        return if (valid) SettingsIssue.REJECTED else SettingsIssue.UNAVAILABLE
    }

    private suspend fun readControl(route: Xm6Controls.Query): ByteArray? = exchange(
        route.bytes,
        route.reply,
        optionalReply = true,
        table = if (route.table2) TABLE_2 else TABLE_1
    )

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
        val matchedResponse = exchange != null && frame.type == exchange.table &&
            command == exchange.responseCommand &&
            frame.payload.getOrNull(1)?.unsigned() == exchange.inquiry
        if (!repeated && initialized) {
            val currentStatus = status.value
            if (frame.type == TABLE_1 &&
                (matchedResponse || command in tableOneStatusEvents)
            ) {
                val updated = Xm6Status.update(currentStatus, frame.payload, features)
                status.value = updated.copy(
                    controls = controls.update(updated.controls, frame.payload),
                    media = media.update(updated.media, frame.payload),
                    listening = listening.update(updated.listening, frame.payload)
                )
            }
            if (frame.type == TABLE_2 &&
                (matchedResponse || command in tableTwoStatusEvents)
            ) {
                val previousInquiry = pressureInquiry
                bindTableTwoCapabilities(frame.payload)
                val safeListening = if (previousInquiry == pressureInquiry) {
                    currentStatus.safeListening
                } else {
                    SafeListeningStatus()
                }
                val list = peers.parse(frame.payload)
                val refreshed = controls.update(
                    currentStatus.controls,
                    frame.payload,
                    table2 = true
                )
                status.value = currentStatus.copy(
                    controls = refreshed,
                    peers = list ?: currentStatus.peers,
                    pairingMode = peers.pairingStatus(frame.payload) ?: currentStatus.pairingMode,
                    safeListening = pressureInquiry?.let { inquiry ->
                        Xm6SafeListening.update(safeListening, frame.payload, inquiry)
                    } ?: safeListening
                )
            }
        }
        if (frame.type == TABLE_1 && command == NC_ASM_NOTIFY &&
            frame.payload.getOrNull(1)?.unsigned() == XM6_INQUIRY
        ) {
            val reading = NcAsm.parse(frame.payload)
            if (reading?.settled != false) {
                current = reading
                if (initialized) onMode(reading?.mode)
            }
        } else if (!repeated && matchedResponse) {
            exchange.response.complete(frame.payload)
        }
    }

    private fun bindTableTwoCapabilities(payload: ByteArray) {
        if (payload.size >= 3 && payload[0].unsigned() == 0x07 &&
            payload[1].unsigned() == 0 && payload.size == 3 + 2 * payload[2].unsigned()
        ) {
            peers.bind((3 until payload.size step 2).map { payload[it].unsigned() }.toSet())
            val inquiry = Xm6SoundPressure.inquiry(payload)
            if (inquiry != pressureInquiry) pressureInterval = null
            pressureInquiry = inquiry
            pressureProfileChecked = true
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
        private const val POWER_OFF_FEATURE = 0x23
        private const val ACK = 0x01
        private const val TABLE_1 = 0x0c
        private const val TABLE_2 = 0x0e
        private val tableTwoStatusEvents =
            setOf(0x49, Xm6Peers.EVENT, Xm6Peers.EVENT_PAIRING, Xm6SafeListening.EVENT_MODE)
        private val generalProfiles = listOf(
            StatusQuery.GENERAL_1_PROFILE,
            StatusQuery.GENERAL_2_PROFILE,
            StatusQuery.GENERAL_3_PROFILE,
            StatusQuery.GENERAL_4_PROFILE
        )

        private val tableOneStatusEvents = setOf(
            Xm6Status.NOTIFY_POWER,
            Xm6Status.NOTIFY_COMMON,
            Xm6Status.NOTIFY_AUDIO,
            Xm6Status.NOTIFY_AUDIO_STATUS,
            Xm6Media.EVENT_STATE,
            Xm6Media.EVENT_VOLUME
        ) + Xm6Controls.notifications
    }
}
