package io.github.extrbxy.soundbridge.adaptive

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.extrbxy.soundbridge.device.ProbeController
import kotlinx.coroutines.CoroutineScope

/** One pair of rule engines, shared by the visible screen and an explicitly started service. */
internal class AdaptiveRuntime(
    context: Context,
    scope: CoroutineScope,
    controller: ProbeController,
    onLocationFailure: () -> Unit
) {
    val places: PlaceRuntime by lazy {
        PlaceRuntime(context, scope, controller, { motion.placeChanged() }, onLocationFailure)
    }
    val motion: MotionRuntime by lazy {
        MotionRuntime(context, controller) { places.allowsMotion() }
    }
    var runningInBackground by mutableStateOf(false)
        private set
    private var screenVisible = false
    private var serviceHasLocation = false
    private var placesRunning = false
    private var motionRunning = false

    fun setScreenVisible(visible: Boolean) {
        screenVisible = visible
        if (!visible) places.cancelScreenCapture()
        update()
    }

    fun setBackground(running: Boolean, withLocation: Boolean = false) {
        runningInBackground = running
        serviceHasLocation = running && withLocation
        update()
    }

    private fun update() {
        val nextPlaces = screenVisible || serviceHasLocation
        val nextMotion = screenVisible || runningInBackground
        if (!nextMotion && motionRunning) motion.pause()
        if (nextPlaces != placesRunning) {
            if (nextPlaces) places.resume() else places.pause()
        }
        if (nextMotion && (!motionRunning || screenVisible)) motion.resume()
        placesRunning = nextPlaces
        motionRunning = nextMotion
    }
}
