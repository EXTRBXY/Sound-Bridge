package io.github.extrbxy.soundbridge.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.extrbxy.soundbridge.SoundBridgeApplication
import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.Pause
import io.github.extrbxy.soundbridge.device.ProbeIssue
import io.github.extrbxy.soundbridge.device.ProbeState
import io.github.extrbxy.soundbridge.ui.ProbeActivity
import io.github.extrbxy.soundbridge.ui.icon
import io.github.extrbxy.soundbridge.ui.label
import io.github.extrbxy.soundbridge.ui.statusLabel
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
        controller.setSurfaceVisible(this, true)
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
        tile.icon = Icon.createWithResource(this, mode.icon())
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
        controller.setSurfaceVisible(this, false)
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
