package dev.soundbridge.poc.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.soundbridge.poc.R
import dev.soundbridge.poc.SoundBridgeApplication
import dev.soundbridge.poc.device.AmbientMode
import dev.soundbridge.poc.device.ControlStatus
import dev.soundbridge.poc.device.Pause
import dev.soundbridge.poc.device.ProbeIssue
import dev.soundbridge.poc.device.ProbeState
import dev.soundbridge.poc.ui.ProbeActivity
import dev.soundbridge.poc.ui.label
import dev.soundbridge.poc.ui.statusLabel
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

abstract class SoundBridgeTileService : TileService() {
    protected val controller get() = (application as SoundBridgeApplication).controller
    protected val scope = MainScope()
    protected abstract val tileLabel: Int
    private var subscription: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        controller.setQuickSettingsVisible(this, true)
        subscription?.cancel()
        subscription = scope.launch { controller.state.collect(::render) }
    }

    override fun onStopListening() {
        stopListening()
        super.onStopListening()
    }

    override fun onDestroy() {
        stopListening()
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun(::handleClick) else handleClick()
    }

    private fun handleClick() {
        controller.refreshAccess()
        val state = controller.state.value
        if (state.selection.pause != Pause.NONE) return
        if (state.issue == ProbeIssue.PERMISSION || state.selection.target == null) {
            openSetup()
        } else {
            onDeviceClick()
        }
    }

    protected abstract fun onDeviceClick()

    protected open fun labelFor(mode: AmbientMode?): Int = tileLabel

    private fun render(state: ProbeState) {
        val tile = qsTile ?: return
        val mode = state.mode
        tile.label = getText(labelFor(mode))
        tile.subtitle = getText(state.statusLabel())
        tile.stateDescription = getText(mode.label())
        tile.icon = Icon.createWithResource(
            this,
            when (mode) {
                AmbientMode.NOISE_CANCELLING -> R.drawable.ic_noise_cancelling
                AmbientMode.AMBIENT_SOUND -> R.drawable.ic_ambient_sound
                AmbientMode.OFF -> R.drawable.ic_mode_off
                null -> R.drawable.ic_soundbridge
            }
        )
        val unavailable =
            state.selection.pause != Pause.NONE || state.issue == ProbeIssue.BLUETOOTH_OFF
        val effectEnabled =
            mode == AmbientMode.NOISE_CANCELLING || mode == AmbientMode.AMBIENT_SOUND
        tile.state = when {
            unavailable -> Tile.STATE_UNAVAILABLE
            state.status == ControlStatus.READY && effectEnabled -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.updateTile()
    }

    private fun stopListening() {
        if (subscription == null) return
        subscription?.cancel()
        subscription = null
        controller.setQuickSettingsVisible(this, false)
    }

    // The Intent overload is confined to API 31–33, before PendingIntent support.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun openSetup() {
        val intent = Intent(this, ProbeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            startActivityAndCollapse(intent)
        }
    }
}
