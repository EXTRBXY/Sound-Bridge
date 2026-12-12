package io.github.extrbxy.soundbridge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.adaptive.MotionRuntime
import io.github.extrbxy.soundbridge.adaptive.MotionScene
import io.github.extrbxy.soundbridge.device.AmbientMode

@Composable
internal fun AdaptiveMotionCard(runtime: MotionRuntime, onEnabled: (Boolean) -> Unit) {
    StudioCard {
        StudioHeading(R.string.adaptive_motion)
        Text(stringResource(R.string.adaptive_motion_privacy))
        SettingSwitch(
            R.string.adaptive_motion_enabled,
            runtime.enabled,
            runtime.available || runtime.enabled,
            onEnabled
        )
        when {
            !runtime.available -> Text(stringResource(R.string.adaptive_motion_unavailable))

            runtime.enabled && !runtime.permitted -> Text(
                stringResource(R.string.adaptive_motion_permission)
            )

            runtime.failed -> Text(stringResource(R.string.adaptive_motion_failed))

            runtime.enabled -> {
                val current = runtime.current
                Text(
                    if (current == null) {
                        stringResource(R.string.adaptive_motion_waiting)
                    } else {
                        stringResource(
                            R.string.adaptive_motion_current,
                            stringResource(current.label())
                        )
                    }
                )
            }
        }
        if (runtime.available) {
            for (scene in MotionScene.entries.reversed()) {
                Choice(
                    scene.label(),
                    runtime.modes[scene],
                    listOf(null) + AmbientMode.entries,
                    { it?.label() ?: R.string.adaptive_places_keep },
                    true
                ) { mode -> runtime.setMode(scene, mode) }
            }
        }
        Text(
            stringResource(R.string.adaptive_motion_place_priority),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun MotionScene.label(): Int = when (this) {
    MotionScene.STILL -> R.string.adaptive_motion_still
    MotionScene.WALKING -> R.string.adaptive_motion_walking
    MotionScene.RUNNING -> R.string.adaptive_motion_running
    MotionScene.VEHICLE -> R.string.adaptive_motion_vehicle
}
