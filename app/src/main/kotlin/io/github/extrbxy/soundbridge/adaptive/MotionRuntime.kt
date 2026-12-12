package io.github.extrbxy.soundbridge.adaptive

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.DeviceTarget
import io.github.extrbxy.soundbridge.device.ProbeController
import java.io.Closeable

internal class MotionRuntime(
    private val context: Context,
    private val controller: ProbeController,
    private val placeAllowsMotion: () -> Boolean
) {
    private val prefs = context.getSharedPreferences("motion_rules", Context.MODE_PRIVATE)
    private val audio = context.getSystemService(AudioManager::class.java)
    var enabled by mutableStateOf(prefs.getBoolean("enabled", false))
        private set
    var modes by mutableStateOf(
        MotionScene.entries.associateWith { scene ->
            AmbientMode.entries.find { it.name == prefs.getString(scene.name, null) }
        }
    )
        private set
    var available by mutableStateOf(false)
        private set
    var permitted by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var current by mutableStateOf<MotionScene?>(null)
        private set

    private var foreground = false
    private var policy: MotionPolicy? = null
    private var subscription: Closeable? = null
    private var targetAtEvent: DeviceTarget? = null
    private var lastPlaceAllowsMotion = false

    fun resume() {
        foreground = true
        available = GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        permitted = hasPermission(context)
        failed = false
        reconcile()
    }

    fun pause() {
        foreground = false
        stop()
    }

    fun configureEnabled(value: Boolean) {
        permitted = hasPermission(context)
        if (value && (!available || !permitted)) return
        prefs.edit().putBoolean("enabled", value).apply()
        enabled = value
        failed = false
        reconcile()
    }

    fun setMode(scene: MotionScene, mode: AmbientMode?) {
        prefs.edit().putString(scene.name, mode?.name).apply()
        modes = modes + (scene to mode)
        // Editing a preset changes the next transition, not the sound in the current scene.
    }

    fun placeChanged() {
        val allowed = placeAllowsMotion()
        if (allowed && !lastPlaceAllowsMotion) maybeApply()
        lastPlaceAllowsMotion = allowed
    }

    private fun reconcile() {
        if (!foreground || !available || !enabled || !hasPermission(context)) {
            stop()
            return
        }
        if (subscription != null) return
        val fresh = MotionPolicy(SystemClock.elapsedRealtimeNanos())
        policy = fresh
        lastPlaceAllowsMotion = placeAllowsMotion()
        try {
            subscription = MotionRecognitionReceiver.subscribe(
                context,
                onEvents = { events -> observe(fresh, events) },
                onFailure = {
                    if (policy === fresh) {
                        failed = true
                        stop()
                    }
                }
            )
        } catch (_: SecurityException) {
            stop()
            failed = true
        }
    }

    private fun stop() {
        val previous = subscription
        subscription = null
        policy = null
        targetAtEvent = null
        current = null
        previous?.close()
    }

    private fun observe(source: MotionPolicy, events: List<MotionTransition>) {
        if (!foreground || policy !== source || !hasPermission(context)) return
        if (!source.observe(events, SystemClock.elapsedRealtimeNanos())) return
        current = source.current
        targetAtEvent = controller.state.value.selection.target
        maybeApply()
    }

    private fun maybeApply() {
        val source = policy ?: return
        val scene = current ?: return
        val mode = modes[scene] ?: return
        val target = targetAtEvent ?: return
        controller.requestAdaptiveMode(mode) {
            foreground && enabled && policy === source &&
                current == scene && modes[scene] == mode &&
                targetAtEvent == target && controller.state.value.selection.target == target &&
                hasPermission(context) && placeAllowsMotion() &&
                audio?.mode == AudioManager.MODE_NORMAL
        }
    }

    companion object {
        fun hasPermission(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) ==
                PackageManager.PERMISSION_GRANTED
    }
}
