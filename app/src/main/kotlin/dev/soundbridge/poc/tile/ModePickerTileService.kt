package dev.soundbridge.poc.tile

import android.app.AlertDialog
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import dev.soundbridge.poc.R
import dev.soundbridge.poc.device.AmbientMode
import dev.soundbridge.poc.device.ControlStatus
import dev.soundbridge.poc.ui.label
import dev.soundbridge.poc.ui.statusLabel
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class ModePickerTileService : SoundBridgeTileService() {
    override val tileLabel = R.string.mode_picker_tile_label
    private var dialog: AlertDialog? = null
    private var observing: Job? = null

    override fun onDeviceClick() {
        if (dialog != null) return
        val status = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val choices = RadioGroup(this)
        val buttons = AmbientMode.entries.associateWith { mode ->
            RadioButton(this).apply {
                id = View.generateViewId()
                setText(mode.label())
                minHeight = (48 * resources.displayMetrics.density).roundToInt()
                isEnabled = false
                choices.addView(this)
            }
        }
        buttons.forEach { (mode, button) ->
            button.setOnClickListener {
                val confirmed = controller.state.value.mode
                choices.check(buttons[confirmed]?.id ?: View.NO_ID)
                if (mode != confirmed) controller.changeMode(mode)
            }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (24 * resources.displayMetrics.density).roundToInt()
            setPadding(padding, 0, padding, 0)
            addView(status)
            addView(choices)
        }
        val picker = AlertDialog.Builder(this)
            .setTitle(R.string.mode_picker_title)
            .setView(content)
            .setNegativeButton(R.string.mode_picker_close, null)
            .create()
        picker.setOnDismissListener { releasePicker(picker) }
        showDialog(picker)
        dialog = picker
        controller.setQuickSettingsVisible(picker, true)
        observing = scope.launch {
            controller.state.collect { state ->
                val ready = state.status == ControlStatus.READY
                choices.check(buttons[state.mode]?.id ?: View.NO_ID)
                status.visibility = if (ready && !state.pending && state.issue == null) {
                    View.GONE
                } else {
                    View.VISIBLE
                }
                status.setText(state.statusLabel())
                buttons.values.forEach { it.isEnabled = ready && !state.pending }
            }
        }
    }

    override fun onDestroy() {
        dialog?.let { picker ->
            picker.dismiss()
            releasePicker(picker)
        }
        super.onDestroy()
    }

    private fun releasePicker(picker: AlertDialog) {
        if (dialog !== picker) return
        observing?.cancel()
        observing = null
        dialog = null
        controller.setQuickSettingsVisible(picker, false)
    }
}
