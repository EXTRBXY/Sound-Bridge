package io.github.extrbxy.soundbridge.ui

import android.media.AudioManager
import android.media.Spatializer
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.extrbxy.soundbridge.R
import java.util.concurrent.Executor

@Composable
internal fun SpatialAudioCard(onSoundSettings: () -> Unit, onBluetoothSettings: () -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        StudioStatusCard(R.string.spatial_audio_title, R.string.studio_android_unsupported)
        return
    }
    val context = LocalContext.current.applicationContext
    val spatializer =
        remember(context) { context.getSystemService(AudioManager::class.java)?.spatializer }
    if (spatializer == null) {
        StudioStatusCard(R.string.spatial_audio_title, R.string.studio_status_no_data)
        return
    }
    var state by remember(spatializer) { mutableStateOf<AndroidSpatialState?>(null) }
    LifecycleResumeEffect(spatializer) {
        val monitor = AndroidSpatialMonitor(spatializer) { state = it }
        monitor.start(context.mainExecutor)
        onPauseOrDispose {
            monitor.stop()
            state = null
        }
    }
    val observed = state
    if (observed == null) {
        StudioStatusCard(R.string.spatial_audio_title, R.string.studio_status_no_data)
        return
    }
    StudioCard {
        StudioHeading(R.string.spatial_audio_title)
        Text(
            stringResource(R.string.spatial_audio_scope),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            stringResource(
                when {
                    !observed.available -> R.string.spatial_audio_route_unavailable
                    observed.enabled -> R.string.spatial_audio_enabled
                    else -> R.string.spatial_audio_disabled
                }
            )
        )
        Text(
            stringResource(
                when (observed.headTrackerAvailable) {
                    true -> R.string.spatial_head_tracker_available
                    false -> R.string.spatial_head_tracker_unavailable
                    null -> R.string.spatial_head_tracker_unknown
                }
            )
        )
        TextButton(onClick = onSoundSettings) {
            Text(stringResource(R.string.spatial_sound_settings))
        }
        TextButton(onClick = onBluetoothSettings) {
            Text(stringResource(R.string.bluetooth_settings))
        }
    }
}

private data class AndroidSpatialState(
    val available: Boolean,
    val enabled: Boolean,
    val headTrackerAvailable: Boolean?
)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AndroidSpatialMonitor(
    private val spatializer: Spatializer,
    private val onState: (AndroidSpatialState?) -> Unit
) : Spatializer.OnSpatializerStateChangedListener,
    Spatializer.OnHeadTrackerAvailableListener {
    private var running = false
    private var stateListener = false
    private var trackerListener = false

    fun start(executor: Executor) {
        if (spatializer.immersiveAudioLevel == Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE) return
        running = true
        stateListener = try {
            spatializer.addOnSpatializerStateChangedListener(executor, this)
            true
        } catch (_: SecurityException) {
            false
        }
        trackerListener = try {
            spatializer.addOnHeadTrackerAvailableListener(executor, this)
            true
        } catch (_: SecurityException) {
            false
        }
        refresh()
    }

    override fun onSpatializerAvailableChanged(spatializer: Spatializer, available: Boolean) =
        refresh()

    override fun onSpatializerEnabledChanged(spatializer: Spatializer, enabled: Boolean) = refresh()

    override fun onHeadTrackerAvailableChanged(spatializer: Spatializer, available: Boolean) =
        refresh()

    private fun refresh() {
        if (!running) return
        val tracker = try {
            spatializer.isHeadTrackerAvailable
        } catch (_: SecurityException) {
            null
        }
        val state = try {
            AndroidSpatialState(spatializer.isAvailable, spatializer.isEnabled, tracker)
        } catch (_: SecurityException) {
            null
        }
        onState(state)
    }

    fun stop() {
        running = false
        // Reads and listeners may be restricted by a vendor even when the API is present.
        if (stateListener) {
            try {
                spatializer.removeOnSpatializerStateChangedListener(this)
            } catch (_: SecurityException) {
                // Android access changed after registration.
            }
        }
        if (trackerListener) {
            try {
                spatializer.removeOnHeadTrackerAvailableListener(this)
            } catch (_: SecurityException) {
                // Android access changed after registration.
            }
        }
    }
}
