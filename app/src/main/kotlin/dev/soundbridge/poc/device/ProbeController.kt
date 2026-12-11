package dev.soundbridge.poc.device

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
    val lastSwitchMillis: Long? = null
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

    private var screenVisible = false
    private val quickSettingsSurfaces = mutableSetOf<Any>()
    private var active: Connection? = null
    private val sessionLease = Mutex()

    fun select(target: DeviceTarget) {
        stopSession()
        updateSelection(ProbeSelection(target))
        connect()
    }

    fun setScreenVisible(visible: Boolean) {
        if (screenVisible == visible) return
        screenVisible = visible
        updateVisibility(visible)
    }

    fun setQuickSettingsVisible(surface: Any, visible: Boolean) {
        val changed = if (visible) {
            quickSettingsSurfaces.add(surface)
        } else {
            quickSettingsSurfaces.remove(surface)
        }
        if (changed) updateVisibility(visible)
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
            if (screenVisible || quickSettingsSurfaces.isNotEmpty()) connect()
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
        val request = ModeRequest(target, TimeSource.Monotonic.markNow())
        val connection = active
        if (connection == null) {
            startSession(request)
        } else {
            _state.value = current.copy(pending = true, issue = null, lastSwitchMillis = null)
            if (connection.requests.trySend(request).isFailure) _state.value = current
        }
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
        if (screenVisible || quickSettingsSurfaces.isNotEmpty()) return
        if (state.value.pending || active == null) return
        stopSession()
        _state.value = state.value.copy(status = ControlStatus.IDLE, mode = null)
    }

    private fun updateSelection(selection: ProbeSelection) {
        save(selection)
        _state.value = ProbeState(selection)
    }

    private fun startSession(firstRequest: ModeRequest?) {
        val selection = state.value.selection
        val target = selection.target ?: return
        if (active != null || selection.pause != Pause.NONE) return
        accessIssue()?.let { issue ->
            _state.value = ProbeState(selection, issue = issue)
            return
        }

        val connection = Connection()
        active = connection
        _state.value =
            ProbeState(selection, status = ControlStatus.CONNECTING, pending = firstRequest != null)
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
                                _state.value = snapshot.copy(mode = mode)
                            }
                        }
                        throw IOException("Session monitor ended")
                    }
                    val mode = session.synchronize()
                    if (active !== connection) return@coroutineScope
                    _state.value = state.value.copy(status = ControlStatus.READY, mode = mode)
                    for (request in connection.requests) {
                        applyMode(connection, session, request)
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
            if (active === connection) active = null
        }
    }

    private suspend fun applyMode(
        connection: Connection,
        session: DeviceSession,
        request: ModeRequest
    ) {
        val target = request.target ?: (state.value.mode ?: session.readMode()).next()
        val actual = session.setMode(target)
        if (active !== connection) return
        _state.value = state.value.copy(
            mode = actual,
            pending = false,
            issue = if (actual == target) null else ProbeIssue.MODE_REJECTED,
            lastSwitchMillis = request.started.elapsedNow().inWholeMilliseconds
        )
        releaseIfIdle()
    }

    private fun fail(connection: Connection, issue: ProbeIssue) {
        if (active === connection) {
            _state.value =
                ProbeState(state.value.selection, status = ControlStatus.FAILED, issue = issue)
        }
    }

    private fun stopSession(): Job? {
        val previous = active ?: return null
        active = null
        previous.job.cancel()
        return previous.job
    }

    private class Connection {
        val requests = Channel<ModeRequest>(capacity = 1)
        lateinit var job: Job
    }

    private data class ModeRequest(val target: AmbientMode?, val started: TimeMark)
}
