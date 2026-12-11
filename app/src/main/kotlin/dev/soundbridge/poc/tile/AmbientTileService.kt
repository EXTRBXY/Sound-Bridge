package dev.soundbridge.poc.tile

import dev.soundbridge.poc.R
import dev.soundbridge.poc.device.AmbientMode
import dev.soundbridge.poc.ui.label

class AmbientTileService : SoundBridgeTileService() {
    override val tileLabel = R.string.tile_label

    override fun labelFor(mode: AmbientMode?): Int = mode?.label() ?: tileLabel

    override fun onDeviceClick() = controller.changeMode()
}
