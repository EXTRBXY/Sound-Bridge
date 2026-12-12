package io.github.extrbxy.soundbridge.device

import java.io.IOException
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class DeviceTarget(val address: String, val label: String)

enum class Pause { NONE, MANUAL, SONY_HANDOFF }

enum class ControlStatus { IDLE, CONNECTING, READY, FAILED }

enum class ProbeIssue {
    BLUETOOTH_OFF,
    PERMISSION,
    DISCONNECTED,
    TIMEOUT,
    UNSUPPORTED,
    MODE_REJECTED
}

data class ProbeSelection(val target: DeviceTarget? = null, val pause: Pause = Pause.NONE)

data class ProbeState(
    val selection: ProbeSelection,
    val status: ControlStatus = ControlStatus.IDLE,
    val mode: AmbientMode? = null,
    val pending: Boolean = false,
    val issue: ProbeIssue? = null,
    val lastSwitchMillis: Long? = null,
    val ambientSettings: AmbientSettings? = null,
    val equalizer: EqualizerState? = null,
    val settingsPending: Boolean = false,
    val settingsIssue: SettingsIssue? = null,
    val soundPressure: SoundPressure? = null,
    val headphoneStatus: HeadphoneStatus = HeadphoneStatus()
)

/** Called on the scope's dispatcher by both Android entry points. */
class ProbeController(
    private val scope: CoroutineScope,
    initial: ProbeSelection,
    private val save: (ProbeSelection) -> Unit,
    private val accessIssue: () -> ProbeIssue?,
    private val onPressureSample: (SoundPressure.Level) -> Unit = {},
    private val open: suspend (DeviceTarget) -> DeviceSession
) {
    private val _state = MutableStateFlow(ProbeState(initial))
    val state = _state.asStateFlow()

    private val visibleSurfaces = mutableSetOf<Any>()
    private val adaptiveLeases = mutableMapOf<Any, Connection>()
    private val statusSurfaces = mutableSetOf<Any>()
    private val settingsSurfaces = mutableSetOf<Any>()
    private val unavailableStatus = mutableMapOf<String, MutableSet<StatusQuery>>()
    private val unavailablePressure = mutableSetOf<String>()
    private var active: Connection? = null
    private var pressureSurface: Any? = null
    private var pressureGeneration = 0L
    private var recordPressureSamples = false
    private val sessionLease = Mutex()
    private var lastManualMode: TimeMark? = null

    fun select(target: DeviceTarget) {
        stopSession()
        updateSelection(ProbeSelection(target))
        connect()
    }

    fun setSurfaceVisible(surface: Any, visible: Boolean, showHeadphoneStatus: Boolean = false) {
        if (visible && showHeadphoneStatus) statusSurfaces.add(surface)
        if (!visible) {
            statusSurfaces.remove(surface)
            settingsSurfaces.remove(surface)
        }
        val changed = if (visible) {
            visibleSurfaces.add(surface)
        } else {
            visibleSurfaces.remove(surface)
        }
        if (!visible && statusSurfaces.isEmpty() && active?.linkVerification != null) {
            stopSession()
            _state.value = ProbeState(
                state.value.selection,
                settingsIssue = SettingsIssue.LINK_UNVERIFIED
            )
            if (visibleSurfaces.isNotEmpty()) connect()
        }
        if (!visible && pressureSurface === surface) setSoundPressureVisible(surface, false)
        if (changed) updateVisibility(visible)
        if (visible && showHeadphoneStatus) active?.statusRequests?.trySend(Unit)
    }

    /** Retains only this open connection; never requests a reconnect or status polling. */
    internal fun setAdaptiveSessionLease(owner: Any, retain: Boolean): Boolean {
        if (!retain) {
            adaptiveLeases.remove(owner)
            releaseIfIdle()
            return false
        }
        val connection = active ?: return false
        if (state.value.status != ControlStatus.READY ||
            state.value.selection.pause != Pause.NONE
        ) {
            return false
        }
        adaptiveLeases[owner] = connection
        return true
    }

    fun setHeadphoneControlsVisible(surface: Any, visible: Boolean) {
        if (visible) {
            if (settingsSurfaces.add(surface)) {
                active?.refreshControls()
            }
        } else {
            settingsSurfaces.remove(surface)
        }
    }

    fun setSoundPressureVisible(surface: Any, visible: Boolean, recordSamples: Boolean = true) {
        if (visible && (pressureSurface !== surface || recordSamples != recordPressureSamples)) {
            pressureSurface = surface
            recordPressureSamples = recordSamples
            pressureGeneration++
            _state.value = state.value.copy(
                soundPressure = if (state.value.selection.target?.address in unavailablePressure) {
                    SoundPressure.Unavailable.NO_READING
                } else {
                    null
                }
            )
        } else if (!visible && pressureSurface === surface) {
            pressureSurface = null
            recordPressureSamples = false
            pressureGeneration++
            _state.value = state.value.copy(soundPressure = null)
        }
    }

    fun requestSoundPressure(surface: Any) {
        val current = state.value
        if (surface === pressureSurface && surface in visibleSurfaces &&
            current.status == ControlStatus.READY && !current.pending &&
            current.soundPressure != SoundPressure.Unavailable.UNSUPPORTED &&
            current.selection.target?.address !in unavailablePressure
        ) {
            active?.pressureRequests?.trySend(pressureGeneration)
        }
    }

    fun refreshAccess() {
        val issue = accessIssue()
        if (issue != null) {
            val unknown = active?.linkVerification != null ||
                state.value.settingsIssue == SettingsIssue.LINK_UNVERIFIED
            stopSession()
            _state.value = ProbeState(
                state.value.selection,
                issue = issue,
                settingsIssue = if (unknown) SettingsIssue.LINK_UNVERIFIED else null
            )
        } else if (state.value.issue == ProbeIssue.BLUETOOTH_OFF ||
            state.value.issue == ProbeIssue.PERMISSION
        ) {
            _state.value = ProbeState(state.value.selection)
            if (visibleSurfaces.isNotEmpty()) connect()
        }
    }

    fun connect() {
        if (state.value.selection.pause != Pause.NONE) return
        startSession(null)
    }

    fun resume() {
        if (state.value.selection.pause != Pause.NONE) {
            updateSelection(state.value.selection.copy(pause = Pause.NONE))
        }
        connect()
    }

    fun disconnect() {
        stopSession()
        updateSelection(state.value.selection.copy(pause = Pause.MANUAL))
    }

    suspend fun handOff() {
        val previous = stopSession()
        updateSelection(state.value.selection.copy(pause = Pause.SONY_HANDOFF))
        previous?.join()
        sessionLease.withLock { Unit }
    }

    fun changeMode(target: AmbientMode? = null) {
        lastManualMode = TimeSource.Monotonic.markNow()
        refreshAccess()
        val current = state.value
        if (current.selection.pause != Pause.NONE || current.pending) return
        enqueue(Command.Mode(target, TimeSource.Monotonic.markNow()))
    }

    internal fun requestAdaptiveMode(
        mode: AmbientMode,
        transparency: AmbientSettings? = null,
        canStillApply: () -> Boolean
    ) {
        val current = state.value
        if (active == null || current.status != ControlStatus.READY || current.pending ||
            current.mode == null ||
            (
                current.mode == mode &&
                    (
                        transparency == null ||
                            current.ambientSettings?.matchesPreset(transparency) == true
                        )
                ) ||
            (
                transparency != null &&
                    (mode != AmbientMode.AMBIENT_SOUND || !transparency.validAsPreset())
                ) ||
            !adaptiveModeAllowed() ||
            !canStillApply()
        ) {
            return
        }
        enqueue(Command.Mode(mode, TimeSource.Monotonic.markNow(), canStillApply, transparency))
    }

    private fun adaptiveModeAllowed(): Boolean =
        (visibleSurfaces.isNotEmpty() || hasAdaptiveLease()) &&
            state.value.headphoneStatus.media.inCall != true &&
            lastManualMode?.elapsedNow()?.inWholeMilliseconds?.let { it >= 15_000 } != false

    private fun hasAdaptiveLease(): Boolean =
        active?.let { connection -> adaptiveLeases.containsValue(connection) } == true

    fun loadSettings() = enqueue(Command.LoadSettings)

    fun changeLinkSetting(change: LinkChange) {
        val current = state.value
        if (statusSurfaces.isNotEmpty() && current.status == ControlStatus.READY &&
            change.canWrite(current.headphoneStatus) && !change.matches(current.headphoneStatus)
        ) {
            enqueue(Command.Link(change))
        }
    }

    fun startClassicPairing() {
        val current = state.value
        if (statusSurfaces.isNotEmpty() && current.status == ControlStatus.READY &&
            current.headphoneStatus.canStartClassicPairing()
        ) {
            enqueue(Command.Pairing)
        }
    }

    fun switchSource(key: String) {
        val current = state.value.headphoneStatus
        val devices = current.peers ?: return
        if (current.codec != AudioCodec.LC3 && current.media.inCall != true &&
            devices.count { it.connected } >= 2 &&
            devices.any { it.connected && !it.audioSource && it.sourceKey == key }
        ) {
            enqueue(Command.Source(key))
        }
    }

    fun connectPeer(key: String) {
        val current = state.value
        val headphones = current.headphoneStatus
        if (statusSurfaces.isNotEmpty() && current.status == ControlStatus.READY &&
            headphones.canConnectPeer() &&
            headphones.peers?.any { !it.connected && it.connectionKey == key } == true
        ) {
            enqueue(Command.ConnectPeer(key))
        }
    }

    fun powerOffHeadphones() {
        val current = state.value
        if (statusSurfaces.isNotEmpty() && current.status == ControlStatus.READY &&
            current.headphoneStatus.canPowerOff
        ) {
            enqueue(Command.PowerOff)
        }
    }

    fun changeListening(change: ListeningChange) {
        val current = state.value.headphoneStatus
        val settings = current.listening
        val available = when (change) {
            is ListeningChange.Mode -> change.value in settings.available && settings.mode != null
            is ListeningChange.Room -> settings.mode == ListeningMode.BGM && settings.room != null
        }
        if (available && current.media.inCall != true && !change.matches(settings)) {
            enqueue(Command.Listening(change))
        }
    }

    fun changeSafeListening(change: SafeListeningChange) {
        val current = state.value
        val safe = current.headphoneStatus.safeListening
        if (statusSurfaces.isNotEmpty() && current.status == ControlStatus.READY &&
            safe.available == true && safe.mode == change.expected &&
            safe.mode != change.preset.mode
        ) {
            enqueue(Command.SafeListening(change))
        }
    }

    fun controlMedia(action: MediaAction) {
        if (state.value.headphoneStatus.media.controlAvailable) enqueue(Command.Media(action))
    }

    fun setVolume(channel: VolumeChannel, value: Int) {
        val media = state.value.headphoneStatus.media
        if (value in 0..100 && media.canAdjust(channel) && media.volume(channel) != value) {
            enqueue(Command.Volume(channel, value))
        }
    }

    fun setControl(change: ControlChange) {
        val known = state.value.headphoneStatus.controls
        if (change.isAvailable(known) && !change.matches(known)) enqueue(Command.Control(change))
    }

    fun setDsee(auto: Boolean) {
        val known = state.value.headphoneStatus.dseeAuto ?: return
        if (known != auto) enqueue(Command.Dsee(auto))
    }

    fun setAmbientSettings(expected: AmbientSettings, desired: AmbientSettings) {
        val current = state.value
        if (current.mode == AmbientMode.AMBIENT_SOUND && current.ambientSettings != null &&
            desired != expected
        ) {
            // Compare against the displayed settings, not a notification that may have arrived
            // since composition. The session applies only the changed fields to its latest read.
            enqueue(Command.Ambient(expected, desired))
        }
    }

    fun setEqualizerPreset(preset: Int) {
        val current = state.value.equalizer ?: return
        if (preset in current.supportedPresets && preset != current.preset) {
            enqueue(Command.Equalizer(preset, null))
        }
    }

    fun setEqualizerBands(preset: Int, bands: List<Int>) {
        val current = state.value.equalizer ?: return
        if (preset in current.supportedPresets && bands.size == current.frequencies.size &&
            bands.all { it in 0..current.maxLevel }
        ) {
            enqueue(Command.Equalizer(preset, bands.toList()))
        }
    }

    private fun enqueue(command: Command) {
        refreshAccess()
        val current = state.value
        if (current.selection.pause != Pause.NONE || current.pending) return
        val connection = active
        if (connection == null) {
            if (command !is Command.Mode || command.autoGuard == null) startSession(command)
        } else {
            _state.value = pendingState(current, command)
            if (connection.requests.trySend(command).isFailure) _state.value = current
        }
    }

    private fun pendingState(current: ProbeState, command: Command): ProbeState =
        if (command is Command.Mode) {
            current.copy(pending = true, issue = null, lastSwitchMillis = null)
        } else {
            current.copy(pending = true, issue = null, settingsPending = true, settingsIssue = null)
        }

    private fun updateVisibility(visible: Boolean) {
        if (visible) {
            refreshAccess()
            if (state.value.status == ControlStatus.IDLE ||
                state.value.status == ControlStatus.FAILED
            ) {
                connect()
            }
        } else {
            releaseIfIdle()
        }
    }

    private fun releaseIfIdle() {
        if (visibleSurfaces.isNotEmpty() || hasAdaptiveLease()) return
        if (state.value.pending || active == null) return
        stopSession()
        _state.value = state.value.copy(
            status = ControlStatus.IDLE,
            mode = null,
            ambientSettings = null,
            equalizer = null,
            soundPressure = null,
            headphoneStatus = HeadphoneStatus()
        )
    }

    private fun updateSelection(selection: ProbeSelection) {
        save(selection)
        _state.value = ProbeState(selection)
    }

    private fun startSession(firstRequest: Command?, verification: LinkVerification? = null) {
        val selection = state.value.selection
        val target = selection.target ?: return
        if (active != null || selection.pause != Pause.NONE) return
        accessIssue()?.let { issue ->
            _state.value = ProbeState(
                selection,
                issue = issue,
                settingsIssue = verification?.let { SettingsIssue.LINK_UNVERIFIED }
            )
            return
        }

        val connection = Connection().apply { linkVerification = verification }
        if (statusSurfaces.isNotEmpty()) connection.statusRequests.trySend(Unit)
        active = connection
        val connecting = ProbeState(selection, status = ControlStatus.CONNECTING)
        _state.value = when {
            firstRequest != null -> pendingState(connecting, firstRequest)
            verification != null -> pendingState(connecting, Command.Link(verification.change))
            else -> connecting
        }
        connection.job = scope.launch(start = CoroutineStart.LAZY) {
            sessionLease.withLock {
                if (verification != null) delay(900)
                runSession(connection, target)
            }
        }
        firstRequest?.let { connection.requests.trySend(it) }
        connection.job.start()
    }

    private suspend fun runSession(connection: Connection, target: DeviceTarget) {
        var recover = false
        var waiting: Command? = null
        try {
            open(target).use { session ->
                coroutineScope {
                    launch {
                        session.monitor { mode ->
                            val snapshot = state.value
                            if (active === connection && snapshot.status == ControlStatus.READY) {
                                _state.value =
                                    snapshot.copy(
                                        mode = mode,
                                        ambientSettings = session.ambientSettings
                                    )
                            }
                        }
                        throw IOException("Session monitor ended")
                    }
                    launch {
                        session.statusUpdates.collect { status ->
                            if (active === connection) {
                                _state.value = state.value.copy(headphoneStatus = status)
                            }
                        }
                    }
                    val mode = session.synchronize()
                    if (active !== connection) return@coroutineScope
                    val verification = connection.linkVerification
                    val verified = verification?.let { session.verifyLinkSetting(it.change) }
                    if (active !== connection) return@coroutineScope
                    if (verification != null && verified == SettingsIssue.LINK_UNVERIFIED &&
                        verification.remainingAttempts > 0
                    ) {
                        throw LinkRecheck()
                    }
                    val currentMode = if (verification == null) mode else session.readMode()
                    if (active !== connection) return@coroutineScope
                    connection.linkVerification = null
                    val ready = state.value.copy(
                        status = ControlStatus.READY,
                        mode = currentMode,
                        ambientSettings = session.ambientSettings
                    )
                    _state.value = if (verification == null) {
                        ready
                    } else {
                        ready.copy(
                            pending = false,
                            settingsPending = false,
                            settingsIssue = verified
                        )
                    }
                    while (true) {
                        select<Unit> {
                            // Deliberate commands win over any waiting telemetry sample.
                            connection.requests.onReceive { request ->
                                when (request) {
                                    is Command.Mode -> applyMode(connection, session, request)
                                    else -> applySettings(connection, session, request)
                                }
                            }
                            connection.statusRequests.onReceive {
                                readStatus(connection, session, target)
                            }
                            connection.pressureRequests.onReceive { generation ->
                                try {
                                    readSoundPressure(connection, session, generation)
                                } catch (_: TimeoutCancellationException) {
                                    unavailablePressure.add(target.address)
                                    throw TelemetryTimeout()
                                }
                            }
                        }
                    }
                }
            }
        } catch (_: TelemetryTimeout) {
            if (active === connection) {
                // A missing telemetry ACK leaves the sequence uncertain. A waiting command
                // has not reached the wire; retry only that command on a fresh socket.
                waiting = connection.requests.tryReceive().getOrNull()?.takeUnless {
                    it is Command.Mode && it.autoGuard != null
                }
                recover = waiting != null || visibleSurfaces.isNotEmpty()
                _state.value = ProbeState(state.value.selection)
            }
        } catch (_: TimeoutCancellationException) {
            handleCommandFailure(connection, ProbeIssue.TIMEOUT)
        } catch (_: SecurityException) {
            handleCommandFailure(connection, ProbeIssue.PERMISSION, retry = false)
        } catch (_: UnsupportedDeviceException) {
            handleCommandFailure(connection, ProbeIssue.UNSUPPORTED, retry = false)
        } catch (_: IOException) {
            handleCommandFailure(connection, ProbeIssue.DISCONNECTED)
        } finally {
            connection.requests.cancel()
            connection.pressureRequests.cancel()
            connection.statusRequests.cancel()
            if (active === connection) {
                active = null
                val verify = connection.linkVerification
                if (verify != null && verify.remainingAttempts > 0 && statusSurfaces.isNotEmpty()) {
                    val next = verify.copy(remainingAttempts = verify.remainingAttempts - 1)
                    startSession(null, next)
                } else if (recover) {
                    startSession(waiting)
                }
            }
        }
    }

    private fun handleCommandFailure(
        connection: Connection,
        issue: ProbeIssue,
        retry: Boolean = true
    ) {
        if (active !== connection) return
        if (connection.powerOffRequested) {
            finishPowerOff(acknowledged = false)
            return
        }
        val verify = connection.linkVerification
        if (verify == null) {
            fail(connection, issue)
        } else if (!retry || verify.remainingAttempts == 0 || statusSurfaces.isEmpty()) {
            connection.linkVerification = null
            _state.value = ProbeState(
                state.value.selection,
                status = ControlStatus.FAILED,
                issue = issue,
                settingsIssue = SettingsIssue.LINK_UNVERIFIED
            )
        }
    }

    private fun finishPowerOff(acknowledged: Boolean) {
        stopSession()
        updateSelection(state.value.selection.copy(pause = Pause.MANUAL))
        if (!acknowledged) {
            _state.value = state.value.copy(settingsIssue = SettingsIssue.POWER_UNVERIFIED)
        }
    }

    private suspend fun readStatus(
        connection: Connection,
        session: DeviceSession,
        target: DeviceTarget
    ) {
        if (active !== connection || statusSurfaces.isEmpty()) return
        val blocked = unavailableStatus.getOrPut(target.address) { mutableSetOf() }
        val query = connection.remainingStatus.firstOrNull {
            it !in blocked && (!it.settingsOnly || settingsSurfaces.isNotEmpty())
        } ?: return
        connection.remainingStatus.remove(query)
        try {
            session.readStatus(query)
        } catch (_: TimeoutCancellationException) {
            blocked.add(query)
            throw TelemetryTimeout()
        }
        if (connection.remainingStatus.isNotEmpty()) connection.statusRequests.trySend(Unit)
    }

    private suspend fun readSoundPressure(
        connection: Connection,
        session: DeviceSession,
        generation: Long
    ) {
        if (active !== connection || pressureSurface == null || generation != pressureGeneration ||
            state.value.pending
        ) {
            return
        }
        val previous = connection.lastPressureRequest
        val minimum = if (state.value.soundPressure == SoundPressure.Unavailable.NO_READING) {
            8_000L
        } else {
            2_000L
        }
        val interval = session.soundPressureIntervalMillis.coerceAtLeast(minimum)
        if (previous != null && previous.elapsedNow().inWholeMilliseconds < interval) return
        val reading = session.readSoundPressure()
        connection.lastPressureRequest = TimeSource.Monotonic.markNow()
        if (active === connection && generation == pressureGeneration) {
            _state.value = state.value.copy(soundPressure = reading)
            if (recordPressureSamples && reading is SoundPressure.Level) onPressureSample(reading)
        }
    }

    private suspend fun applyMode(
        connection: Connection,
        session: DeviceSession,
        request: Command.Mode
    ) {
        val guard = request.autoGuard
        if (guard != null && (!guard() || !adaptiveModeAllowed() || active !== connection)) {
            if (active === connection) {
                _state.value = state.value.copy(pending = false)
                releaseIfIdle()
            }
            return
        }
        val target = request.target ?: (state.value.mode ?: session.readMode()).next()
        val preset = request.transparency
        val actual = if (preset == null) {
            session.setMode(target)
        } else {
            session.applyTransparencyPreset(preset) {
                active === connection && guard?.invoke() == true && adaptiveModeAllowed()
            }
        }
        if (active !== connection) return
        val confirmed = actual == target &&
            (preset == null || session.ambientSettings?.matchesPreset(preset) == true)
        val previous = state.value
        _state.value = previous.copy(
            mode = actual ?: previous.mode,
            ambientSettings = if (actual ==
                null
            ) {
                previous.ambientSettings
            } else {
                session.ambientSettings
            },
            pending = false,
            issue = if (actual != null && !confirmed) ProbeIssue.MODE_REJECTED else null,
            lastSwitchMillis = actual?.let { request.started.elapsedNow().inWholeMilliseconds }
        )
        releaseIfIdle()
    }

    private suspend fun applySettings(
        connection: Connection,
        session: DeviceSession,
        command: Command
    ) {
        var mode = state.value.mode
        var equalizer = state.value.equalizer
        val result = when (command) {
            Command.LoadSettings -> {
                equalizer = session.readEqualizer()
                if (equalizer == null) SettingsIssue.UNAVAILABLE else null
            }

            is Command.Ambient -> {
                mode = session.setAmbientSettings(command.expected, command.desired)
                if (mode != AmbientMode.AMBIENT_SOUND ||
                    !confirmsAmbient(command, session.ambientSettings)
                ) {
                    SettingsIssue.REJECTED
                } else {
                    null
                }
            }

            is Command.Equalizer -> {
                equalizer = session.setEqualizer(command.preset, command.bands)
                when {
                    equalizer == null -> SettingsIssue.UNAVAILABLE

                    equalizer.preset != command.preset ||
                        (command.bands != null && equalizer.bands != command.bands) ->
                        SettingsIssue.REJECTED

                    else -> null
                }
            }

            is Command.Control -> session.setControl(command.change)

            is Command.Link -> {
                if (statusSurfaces.isEmpty()) {
                    SettingsIssue.UNAVAILABLE
                } else {
                    val issue = session.writeLinkSetting(command.change) {
                        if (active === connection && statusSurfaces.isNotEmpty()) {
                            connection.linkVerification = LinkVerification(command.change, 2)
                            true
                        } else {
                            false
                        }
                    }
                    if (connection.linkVerification != null) throw LinkRecheck()
                    issue
                }
            }

            Command.Pairing -> {
                if (statusSurfaces.isEmpty()) {
                    SettingsIssue.UNAVAILABLE
                } else {
                    session.startClassicPairing()
                }
            }

            is Command.Source -> session.switchSource(command.key)

            is Command.ConnectPeer -> session.connectPeer(command.key) {
                statusSurfaces.isNotEmpty() && active === connection
            }

            Command.PowerOff -> {
                val acknowledged = session.powerOff {
                    if (statusSurfaces.isNotEmpty() && active === connection) {
                        connection.powerOffRequested = true
                        true
                    } else {
                        false
                    }
                }
                if (active === connection && acknowledged) {
                    finishPowerOff(acknowledged = true)
                    return
                }
                SettingsIssue.UNAVAILABLE
            }

            is Command.Listening -> session.setListening(command.change)

            is Command.SafeListening -> session.setSafeListening(command.change) {
                statusSurfaces.isNotEmpty() && active === connection
            }

            is Command.Media -> session.controlMedia(command.action)

            is Command.Volume -> session.setVolume(command.channel, command.value)

            is Command.Dsee -> {
                val actual = session.setDsee(command.auto)
                when (actual) {
                    null -> SettingsIssue.UNAVAILABLE
                    command.auto -> null
                    else -> SettingsIssue.REJECTED
                }
            }

            is Command.Mode -> error("Mode handled separately")
        }
        if (active !== connection) return
        _state.value = state.value.copy(
            mode = mode,
            ambientSettings = session.ambientSettings,
            equalizer = equalizer,
            pending = false,
            settingsPending = false,
            settingsIssue = result
        )
        releaseIfIdle()
    }

    private fun confirmsAmbient(command: Command.Ambient, actual: AmbientSettings?): Boolean {
        if (actual == null) return false
        val (expected, desired) = command
        val levelMatches = expected.level == desired.level || desired.level == actual.level
        val focusMatches = expected.voiceFocus == desired.voiceFocus ||
            desired.voiceFocus == actual.voiceFocus
        val autoMatches = expected.automatic == desired.automatic ||
            desired.automatic == actual.automatic
        val sensitivityMatches = expected.sensitivity == desired.sensitivity ||
            desired.sensitivity == actual.sensitivity
        return levelMatches && focusMatches && autoMatches && sensitivityMatches
    }

    private fun fail(connection: Connection, issue: ProbeIssue) {
        if (active === connection) {
            _state.value = ProbeState(
                state.value.selection,
                status = ControlStatus.FAILED,
                issue = issue,
                settingsIssue = if (state.value.settingsPending) SettingsIssue.FAILED else null
            )
        }
    }

    private fun stopSession(): Job? {
        val previous = active ?: return null
        active = null
        previous.job.cancel()
        return previous.job
    }

    private class TelemetryTimeout : IOException()

    private class LinkRecheck : IOException()

    private data class LinkVerification(val change: LinkChange, val remainingAttempts: Int)

    private class Connection {
        var powerOffRequested = false
        var linkVerification: LinkVerification? = null
        val statusRequests = Channel<Unit>(Channel.CONFLATED)
        val remainingStatus = StatusQuery.entries.toMutableSet()

        fun refreshControls() {
            remainingStatus.addAll(StatusQuery.entries.filter(StatusQuery::settingsOnly))
            statusRequests.trySend(Unit)
        }
        val requests = Channel<Command>(capacity = 1)
        val pressureRequests = Channel<Long>(Channel.CONFLATED)
        var lastPressureRequest: TimeMark? = null
        lateinit var job: Job
    }

    private sealed interface Command {
        data class Mode(
            val target: AmbientMode?,
            val started: TimeMark,
            val autoGuard: (() -> Boolean)? = null,
            val transparency: AmbientSettings? = null
        ) : Command

        data object LoadSettings : Command

        data object PowerOff : Command

        data object Pairing : Command

        data class Dsee(val auto: Boolean) : Command

        data class Control(val change: ControlChange) : Command

        data class Link(val change: LinkChange) : Command

        data class Source(val key: String) : Command

        data class ConnectPeer(val key: String) : Command

        data class Listening(val change: ListeningChange) : Command

        data class SafeListening(val change: SafeListeningChange) : Command

        data class Media(val action: MediaAction) : Command

        data class Volume(val channel: VolumeChannel, val value: Int) : Command

        data class Ambient(val expected: AmbientSettings, val desired: AmbientSettings) : Command

        data class Equalizer(val preset: Int, val bands: List<Int>?) : Command
    }
}
