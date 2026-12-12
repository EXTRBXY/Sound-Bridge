package io.github.extrbxy.soundbridge.adaptive

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.AmbientSettings
import io.github.extrbxy.soundbridge.device.DeviceTarget
import io.github.extrbxy.soundbridge.device.ProbeController
import io.github.extrbxy.soundbridge.device.validAsPreset
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class PlaceRuntime(
    private val context: Context,
    private val scope: CoroutineScope,
    private val controller: ProbeController,
    private val onPlaceChanged: () -> Unit,
    private val onLocationFailure: () -> Unit
) {
    private val store = PlaceStore(context)
    private val audio = context.getSystemService(AudioManager::class.java)
    var config by mutableStateOf(store.read())
        private set
    var capturing by mutableStateOf(false)
        private set
    private var foreground = false
    private var source: PlaceLocations? = null
    private var rules: PlacePolicy? = null
    private var expiry: Job? = null
    private var capture: Capture? = null
    private var selected: DeviceTarget? = null

    fun resume() {
        foreground = true
        reconcile()
    }

    fun pause() {
        foreground = false
        cancelCapture()
        stopSource()
    }

    fun cancelScreenCapture() {
        if (!capturing) return
        cancelCapture()
        reconcile()
    }

    fun setEnabled(enabled: Boolean) {
        if (enabled && config.places.isEmpty()) return
        if (enabled && !PlaceLocations.hasPrecisePermission(context)) {
            onLocationFailure()
            return
        }
        save(config.copy(enabled = enabled))
    }

    fun allowsMotion(): Boolean =
        !config.enabled || rules?.allowsMotion(SystemClock.elapsedRealtime()) == true

    fun setOutsideMode(mode: AmbientMode?) = save(config.copy(outsideMode = mode))

    fun remove(id: String) {
        val places = config.places.filterNot { it.rule.id == id }
        save(config.copy(places = places, enabled = config.enabled && places.isNotEmpty()))
    }

    fun editRule(
        id: String,
        label: String,
        radiusMeters: Int,
        mode: AmbientMode,
        transparency: AmbientSettings?
    ) {
        if (capturing) return
        val updated = config.editRule(id, label, radiusMeters, mode, transparency)
        if (updated != config) save(updated)
    }

    fun addHere(
        label: String,
        radiusMeters: Int,
        mode: AmbientMode,
        transparency: AmbientSettings? = null
    ) {
        val name = label.trim()
        if (!foreground || capturing || config.places.size >= PlaceStore.MAX_PLACES ||
            name.isBlank() || name.length > 60 || name.any(Char::isISOControl) ||
            radiusMeters !in 100..1_000 ||
            (
                transparency != null &&
                    (mode != AmbientMode.AMBIENT_SOUND || !transparency.validAsPreset())
                )
        ) {
            return
        }
        if (!PlaceLocations.hasPrecisePermission(context)) {
            onLocationFailure()
            return
        }
        capture = Capture(name, radiusMeters, mode, transparency)
        capturing = true
        if (!reconcile()) {
            cancelCapture()
            return
        }
        expiry = scope.launch {
            delay(20_000)
            expiry = null
            cancelCapture()
            reconcile()
            onLocationFailure()
        }
    }

    private fun save(value: PlacePreferences) {
        store.write(value)
        config = value
        stopSource()
        reconcile()
        onPlaceChanged()
    }

    private fun cancelCapture() {
        expiry?.cancel()
        expiry = null
        capture = null
        capturing = false
    }

    private fun stopSource() {
        source?.close()
        source = null
        rules = null
        selected = null
    }

    private fun reconcile(): Boolean {
        if (!foreground || (!config.enabled && !capturing)) {
            stopSource()
            return true
        }
        if (source != null) return true
        if (config.enabled) {
            rules = PlacePolicy(config.places.map(SavedPlace::rule), config.outsideMode)
            selected = controller.state.value.selection.target
        }
        val sensor = PlaceLocations(context, ::onFix)
        if (!sensor.start()) {
            stopSource()
            onLocationFailure()
            return false
        }
        source = sensor
        return true
    }

    private fun onFix(fix: PlaceFix) {
        if (!foreground || source == null) return
        val now = SystemClock.elapsedRealtime()
        val requested = capture
        if (requested != null && now - fix.monotonicMillis in 0..15_000 &&
            fix.accuracyMeters in 0f..50f
        ) {
            cancelCapture()
            val anchor = PlaceRule(
                UUID.randomUUID().toString(),
                fix.point,
                requested.radiusMeters,
                requested.mode,
                requested.transparency
            )
            save(config.copy(places = config.places + SavedPlace(requested.label, anchor)))
            return
        }
        if (!config.enabled) return
        val target = controller.state.value.selection.target
        if (target != selected) {
            selected = target
            rules = PlacePolicy(config.places.map(SavedPlace::rule), config.outsideMode)
        }
        val policy = rules ?: return
        val decision = policy.observe(fix, now)
        onPlaceChanged()
        val desired = decision?.mode ?: return
        val sourceAtDetection = source
        if (target != null) {
            controller.requestAdaptiveMode(desired, decision.transparency) {
                val freshDecision = policy.stillSupports(decision, SystemClock.elapsedRealtime())
                foreground && source === sourceAtDetection && rules === policy &&
                    config.enabled && freshDecision &&
                    PlaceLocations.hasPrecisePermission(context) &&
                    audio?.mode == AudioManager.MODE_NORMAL &&
                    controller.state.value.selection.target == target
            }
        }
    }

    private data class Capture(
        val label: String,
        val radiusMeters: Int,
        val mode: AmbientMode,
        val transparency: AmbientSettings?
    )
}
