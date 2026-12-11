package io.github.extrbxy.soundbridge.tile

import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.ui.label

class AmbientTileService : SoundBridgeTileService() {
    override val tileLabel = R.string.tile_label

    override fun labelFor(mode: AmbientMode?): Int = mode?.label() ?: tileLabel

    override fun onDeviceClick() = controller.changeMode()
}
