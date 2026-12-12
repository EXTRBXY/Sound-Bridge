package io.github.extrbxy.soundbridge.ui

import androidx.annotation.StringRes
import io.github.extrbxy.soundbridge.R

internal enum class StudioTile(
    val stableId: String,
    @StringRes val title: Int,
    val onHomeByDefault: Boolean = false
) {
    CONNECTION("connection", R.string.studio_layout_connection, true),
    AMBIENT("ambient", R.string.studio_layout_ambient, true),
    EQUALIZER("equalizer", R.string.studio_layout_equalizer, true),
    PRESSURE("pressure", R.string.pressure_title, true),
    DETAILS("details", R.string.headphone_details),
    DSEE("dsee", R.string.headphone_dsee),
    LISTENING("listening", R.string.listening_title),
    SPATIAL("spatial", R.string.spatial_audio_title),
    SAFE_LISTENING("safe-listening", R.string.safe_listening_title),
    PRESSURE_HISTORY("pressure-history", R.string.pressure_history_title),
    TOUCH("touch", R.string.touch_panel),
    AUTO_PAUSE("auto-pause", R.string.auto_pause),
    HEAD_GESTURES("head-gestures", R.string.head_gestures),
    SIDETONE("sidetone", R.string.sidetone),
    VOICE("voice", R.string.voice_guidance),
    BUTTON_CYCLE("button-cycle", R.string.button_cycle),
    AUTO_POWER("auto-power", R.string.auto_power),
    SPEAK_TO_CHAT("speak-to-chat", R.string.speak_to_chat),
    MEDIA("media", R.string.media_controls),
    VOLUME("volume", R.string.studio_layout_volume),
    MULTIPOINT("multipoint", R.string.studio_layout_multipoint),
    BLUETOOTH_PRIORITY("bluetooth-priority", R.string.studio_layout_priority),
    BLUETOOTH("bluetooth", R.string.bluetooth_connections),
    LE_AUDIO("le-audio", R.string.le_audio_phone_title),
    PAIRING("pairing", R.string.pairing_title),
    POWER_OFF("power-off", R.string.power_off_headphones),
    PLACES("places", R.string.adaptive_places),
    MOTION("motion", R.string.adaptive_motion),
    BACKGROUND("background", R.string.adaptive_background_title),
    QUICK_CYCLE("quick-cycle", R.string.cycle_tile_title),
    QUICK_PICKER("quick-picker", R.string.mode_picker_tile_label),
    MAINTENANCE("maintenance", R.string.maintenance_title),
    UPDATES("updates", R.string.studio_layout_updates)
}

/** UI preferences only: positions don't control Bluetooth or change headphone state. */
@ConsistentCopyVisibility
internal data class StudioLayout private constructor(val visible: List<StudioTile>) {
    val hidden: List<StudioTile> get() = StudioTile.entries.filterNot(visible::contains)

    fun move(tile: StudioTile, offset: Int): StudioLayout {
        if (offset != -1 && offset != 1) return this
        val from = visible.indexOf(tile)
        val to = from + offset
        if (from < 0 || to !in visible.indices) return this
        val reordered = visible.toMutableList()
        reordered.add(to, reordered.removeAt(from))
        return StudioLayout(reordered)
    }

    fun hide(tile: StudioTile): StudioLayout =
        if (tile in visible) StudioLayout(visible - tile) else this

    fun show(tile: StudioTile): StudioLayout =
        if (tile in hidden) StudioLayout(visible + tile) else this

    fun encode(): String =
        visible.joinToString(",") { it.stableId } + "|" + hidden.joinToString(",") { it.stableId }

    companion object {
        val DEFAULT = StudioLayout(StudioTile.entries.filter(StudioTile::onHomeByDefault))

        fun decode(encoded: String?): StudioLayout {
            val parts = encoded?.split('|') ?: return DEFAULT
            if (parts.size != 2) return DEFAULT
            val lookup = StudioTile.entries.associateBy(StudioTile::stableId)
            val shown = parts[0].split(',').mapNotNull(lookup::get).distinct()
            val hidden = parts[1].split(',').mapNotNull(lookup::get).toSet()
            // Added tiles get their default placement; old or unknown IDs don't break a layout.
            val newlyAdded = DEFAULT.visible.filterNot { it in shown || it in hidden }
            return StudioLayout(shown + newlyAdded)
        }
    }
}

internal val StudioTile.needsExtendedStatus: Boolean get() = when (this) {
    StudioTile.DSEE, StudioTile.LISTENING, StudioTile.SAFE_LISTENING, StudioTile.TOUCH,
    StudioTile.AUTO_PAUSE, StudioTile.HEAD_GESTURES, StudioTile.SIDETONE, StudioTile.VOICE,
    StudioTile.BUTTON_CYCLE, StudioTile.AUTO_POWER, StudioTile.SPEAK_TO_CHAT, StudioTile.MEDIA,
    StudioTile.VOLUME, StudioTile.MULTIPOINT, StudioTile.BLUETOOTH_PRIORITY, StudioTile.BLUETOOTH,
    StudioTile.PAIRING, StudioTile.POWER_OFF -> true

    else -> false
}
