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
    val soundPressure: SoundPressure? = null
)

/** Called on the scope's dispatcher by both Android entry points. */
class ProbeController(
    private val scope: CoroutineScope,
    initial: ProbeSelection,
    private val save: (ProbeSelection) -> Unit,
    private val accessIssue: () -> ProbeIssue?,
    private val open: suspend (DeviceTarget) -> DeviceSession
) {
    private val _state = MutableStateFlow(ProbeState(initial))
    val state = _state.asStateFlow()

    private val visibleSurfaces = mutableSetOf<Any>()
    private var active: Connection? = null
    private var pressureSurface: Any? = null
    private var pressureGeneration = 0L
    private val sessionLease = Mutex()

    fun select(target: DeviceTarget) {
        stopSession()
        updateSelection(ProbeSelection(target))
        connect()
    }

    fun setSurfaceVisible(surface: Any, visible: Boolean) {
        val changed = if (visible) {
            visibleSurfaces.add(surface)
        } else {
            visibleSurfaces.remove(surface)
        }
        if (!visible && pressureSurface === surface) setSoundPressureVisible(surface, false)
        if (changed) updateVisibility(visible)
    }

    fun setSoundPressureVisible(surface: Any, visible: Boolean) {
        if (visible && pressureSurface !== surface) {
            pressureSurface = surface
            pressureGeneration++
            _state.value = state.value.copy(soundPressure = null)
        } else if (!visible && pressureSurface === surface) {
            pressureSurface = null
            pressureGeneration++
            _state.value = state.value.copy(soundPressure = null)
        }
    }

    fun requestSoundPressure(surface: Any) {
        val current = state.value
        if (surface === pressureSurface && surface in visibleSurfaces &&
            current.status == ControlStatus.READY && !current.pending &&
            current.soundPressure != SoundPressure.Unavailable.UNSUPPORTED
        ) {
            active?.pressureRequests?.trySend(pressureGeneration)
        }
    }

    fun refreshAccess() {
        val issue = accessIssue()
        if (issue != null) {
            stopSession()
            _state.value = ProbeState(state.value.selection, issue = issue)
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
        refreshAccess()
        val current = state.value
        if (current.selection.pause != Pause.NONE || current.pending) return
        enqueue(Command.Mode(target, TimeSource.Monotonic.markNow()))
    }

    fun loadSettings() = enqueue(Command.LoadSettings)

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
            startSession(command)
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
        if (visibleSurfaces.isNotEmpty()) return
        if (state.value.pending || active == null) return
        stopSession()
        _state.value = state.value.copy(
            status = ControlStatus.IDLE,
            mode = null,
            ambientSettings = null,
            equalizer = null,
            soundPressure = null
        )
    }

    private fun updateSelection(selection: ProbeSelection) {
        save(selection)
        _state.value = ProbeState(selection)
    }

    private fun startSession(firstRequest: Command?) {
        val selection = state.value.selection
        val target = selection.target ?: return
        if (active != null || selection.pause != Pause.NONE) return
        accessIssue()?.let { issue ->
            _state.value = ProbeState(selection, issue = issue)
            return
        }

        val connection = Connection()
        active = connection
        val connecting = ProbeState(selection, status = ControlStatus.CONNECTING)
        _state.value =
            if (firstRequest == null) connecting else pendingState(connecting, firstRequest)
        connection.job = scope.launch(start = CoroutineStart.LAZY) {
            sessionLease.withLock { runSession(connection, target) }
        }
        firstRequest?.let { connection.requests.trySend(it) }
        connection.job.start()
    }

    private suspend fun runSession(connection: Connection, target: DeviceTarget) {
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
                    val mode = session.synchronize()
                    if (active !== connection) return@coroutineScope
                    _state.value = state.value.copy(
                        status = ControlStatus.READY,
                        mode = mode,
                        ambientSettings = session.ambientSettings
                    )
                    while (true) {
                        select<Unit> {
                            // Deliberate commands win over any waiting telemetry sample.
                            connection.requests.onReceive { request ->
                                when (request) {
                                    is Command.Mode -> applyMode(connection, session, request)
                                    else -> applySettings(connection, session, request)
                                }
                            }
                            connection.pressureRequests.onReceive { generation ->
                                readSoundPressure(connection, session, generation)
                            }
                        }
                    }
                }
            }
        } catch (_: TimeoutCancellationException) {
            fail(connection, ProbeIssue.TIMEOUT)
        } catch (_: SecurityException) {
            fail(connection, ProbeIssue.PERMISSION)
        } catch (_: UnsupportedDeviceException) {
            fail(connection, ProbeIssue.UNSUPPORTED)
        } catch (_: IOException) {
            fail(connection, ProbeIssue.DISCONNECTED)
        } finally {
            connection.requests.cancel()
            connection.pressureRequests.cancel()
            if (active === connection) active = null
        }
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
        }
    }

    private suspend fun applyMode(
        connection: Connection,
        session: DeviceSession,
        request: Command.Mode
    ) {
        val target = request.target ?: (state.value.mode ?: session.readMode()).next()
        val actual = session.setMode(target)
        if (active !== connection) return
        _state.value = state.value.copy(
            mode = actual,
            ambientSettings = session.ambientSettings,
            pending = false,
            issue = if (actual == target) null else ProbeIssue.MODE_REJECTED,
            lastSwitchMillis = request.started.elapsedNow().inWholeMilliseconds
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

    private class Connection {
        val requests = Channel<Command>(capacity = 1)
        val pressureRequests = Channel<Long>(Channel.CONFLATED)
        var lastPressureRequest: TimeMark? = null
        lateinit var job: Job
    }

    private sealed interface Command {
        data class Mode(val target: AmbientMode?, val started: TimeMark) : Command

        data object LoadSettings : Command

        data class Ambient(val expected: AmbientSettings, val desired: AmbientSettings) : Command

        data class Equalizer(val preset: Int, val bands: List<Int>?) : Command
    }
}
