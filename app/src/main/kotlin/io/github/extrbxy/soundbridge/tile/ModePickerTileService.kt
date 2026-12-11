package io.github.extrbxy.soundbridge.tile

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Window
import android.view.WindowManager
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.ui.ModePickerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class ModePickerTileService : SoundBridgeTileService() {
    override val tileLabel = R.string.mode_picker_tile_label
    private var dialog: Dialog? = null
    private var observing: Job? = null

    override fun onDeviceClick() {
        if (dialog != null) return
        val content = ModePickerView(this, controller::changeMode)
        content.render(controller.state.value)
        val picker = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(content)
            setCanceledOnTouchOutside(true)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        picker.setOnDismissListener { releasePicker(picker) }
        showDialog(picker)
        dialog = picker
        val horizontalPadding = resources.getDimensionPixelSize(R.dimen.mode_picker_padding)
        val availableWidth = resources.displayMetrics.widthPixels - 2 * horizontalPadding
        val pickerWidth = resources.getDimensionPixelSize(R.dimen.mode_picker_width)
        picker.window?.setLayout(
            minOf(pickerWidth, availableWidth),
            WindowManager.LayoutParams.WRAP_CONTENT
        )
        controller.setSurfaceVisible(picker, true)
        observing = scope.launch {
            controller.state.collect(content::render)
        }
    }

    override fun onDestroy() {
        dialog?.let { picker ->
            picker.dismiss()
            releasePicker(picker)
        }
        super.onDestroy()
    }

    private fun releasePicker(picker: Dialog) {
        if (dialog !== picker) return
        observing?.cancel()
        observing = null
        dialog = null
        controller.setSurfaceVisible(picker, false)
    }
}
