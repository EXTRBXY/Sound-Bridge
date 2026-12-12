package io.github.extrbxy.soundbridge.ui

internal enum class StudioTile(val stableId: String) {
    CONNECTION("connection"),
    AMBIENT("ambient"),
    EQUALIZER("equalizer"),
    PRESSURE("pressure")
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
        val DEFAULT = StudioLayout(StudioTile.entries.toList())

        fun decode(encoded: String?): StudioLayout {
            val parts = encoded?.split('|') ?: return DEFAULT
            if (parts.size != 2) return DEFAULT
            val lookup = StudioTile.entries.associateBy(StudioTile::stableId)
            val shown = parts[0].split(',').mapNotNull(lookup::get).distinct()
            val hidden = parts[1].split(',').mapNotNull(lookup::get).toSet()
            // Added tiles get their default placement; old or unknown IDs don't break a layout.
            val newlyAdded = StudioTile.entries.filterNot { it in shown || it in hidden }
            return StudioLayout(shown + newlyAdded)
        }
    }
}
