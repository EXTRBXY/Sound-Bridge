package io.github.extrbxy.soundbridge.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.ProbeState

internal class ModePickerView(context: Context, onModeSelected: (AmbientMode) -> Unit) :
    LinearLayout(context) {
    private val status = TextView(context).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(context.getColor(R.color.soundbridge_on_surface_variant))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = View.INVISIBLE
    }

    private val buttons = AmbientMode.entries.associateWith { mode ->
        ImageButton(context).apply {
            setImageResource(mode.icon())
            contentDescription = context.getText(mode.label())
            scaleType = ImageView.ScaleType.FIT_CENTER
            imageTintList = selectedColors(
                context.getColor(R.color.soundbridge_on_primary),
                context.getColor(R.color.soundbridge_primary)
            )
            background = modeButtonBackground()
            val padding = resources.getDimensionPixelSize(R.dimen.mode_picker_icon_padding)
            setPadding(padding, padding, padding, padding)
            isEnabled = false
            setOnClickListener {
                if (!isSelected) onModeSelected(mode)
            }
        }
    }

    init {
        orientation = VERTICAL
        accessibilityPaneTitle = context.getText(R.string.mode_picker_title)
        val padding = resources.getDimensionPixelSize(R.dimen.mode_picker_padding)
        setPadding(padding, padding, padding, padding / 2)
        background = GradientDrawable().apply {
            cornerRadius = resources.getDimension(R.dimen.mode_picker_corner_radius)
            setColor(context.getColor(R.color.soundbridge_surface))
        }
        val buttonSize = resources.getDimensionPixelSize(R.dimen.mode_picker_button_size)
        val row = LinearLayout(context)
        buttons.values.forEach { button ->
            val slot = FrameLayout(context)
            slot.addView(button, FrameLayout.LayoutParams(buttonSize, buttonSize, Gravity.CENTER))
            row.addView(slot, LayoutParams(0, buttonSize, 1f))
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, buttonSize))
        val statusLayout = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        statusLayout.topMargin = padding / 2
        addView(status, statusLayout)
    }

    fun render(state: ProbeState) {
        val ready = state.status == ControlStatus.READY
        buttons.forEach { (mode, button) ->
            button.isSelected = ready && state.mode == mode
            button.isEnabled = ready && !state.pending
            button.alpha = if (button.isEnabled || button.isSelected) 1f else 0.55f
        }
        status.setText(state.statusLabel())
        status.visibility = if (ready && !state.pending && state.issue == null) {
            View.INVISIBLE
        } else {
            View.VISIBLE
        }
    }

    private fun modeButtonBackground(): RippleDrawable {
        val selected = context.getColor(R.color.soundbridge_primary)
        val available = context.getColor(R.color.soundbridge_surface_container)
        val background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), circle(selected))
            addState(intArrayOf(), circle(available))
        }
        val ripple = selectedColors(
            (context.getColor(R.color.soundbridge_on_primary) and 0x00ffffff) or 0x33000000,
            (selected and 0x00ffffff) or 0x33000000
        )
        return RippleDrawable(ripple, background, circle(Color.WHITE))
    }

    private fun circle(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun selectedColors(selected: Int, unselected: Int) = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()),
        intArrayOf(selected, unselected)
    )
}
