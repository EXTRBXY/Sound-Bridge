package io.github.extrbxy.soundbridge.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioLayoutTest {
    private val default = StudioLayout.DEFAULT
    private val connection = StudioTile.CONNECTION
    private val ambient = StudioTile.AMBIENT
    private val equalizer = StudioTile.EQUALIZER
    private val pressure = StudioTile.PRESSURE

    @Test
    fun `move changes only adjacent visible cards and respects edges`() {
        val moved = default.move(equalizer, -1)
        assertEquals(listOf(connection, equalizer, ambient, pressure), moved.visible)
        assertEquals(moved, moved.move(connection, -1))
        assertEquals(moved, moved.move(pressure, 1))
        assertEquals(default, moved.move(equalizer, 1))
        assertEquals(moved.hide(equalizer), moved.hide(equalizer).move(equalizer, -1))
    }

    @Test
    fun `hiding moves out of home and restoring puts a card at the end`() {
        val hidden = default.hide(ambient)
        assertEquals(listOf(connection, equalizer, pressure), hidden.visible)
        assertEquals(listOf(ambient) + default.hidden, hidden.hidden)
        assertEquals(listOf(connection, equalizer, pressure, ambient), hidden.show(ambient).visible)
        assertEquals(hidden, hidden.hide(ambient))
        assertEquals(hidden, hidden.show(equalizer))
    }

    @Test
    fun `serializes custom order and the intentionally empty screen`() {
        val custom = default.move(pressure, -1).hide(connection)
        assertEquals(custom, StudioLayout.decode(custom.encode()))
        val empty = StudioTile.entries.fold(default) { layout, tile -> layout.hide(tile) }
        assertTrue(empty.visible.isEmpty())
        assertEquals(empty, StudioLayout.decode(empty.encode()))
    }

    @Test
    fun `every settings section can be moved to home and back with its stable ID`() {
        assertTrue(default.hidden.isNotEmpty())
        assertEquals(StudioTile.entries.size, StudioTile.entries.map { it.stableId }.toSet().size)
        for (section in StudioTile.entries) {
            val hidden = default.hide(section)
            val shown = hidden.show(section)
            assertEquals(section, shown.visible.last())
            assertTrue(section !in shown.hidden)
            assertEquals(shown, StudioLayout.decode(shown.encode()))
            assertEquals(hidden, shown.hide(section))
        }
    }

    @Test
    fun `preserves hidden and reordered sections from the four-card layout`() {
        val existing = StudioLayout.decode("pressure,connection|ambient,equalizer")
        assertEquals(listOf(pressure, connection), existing.visible)
        assertTrue(existing.hidden.containsAll(listOf(ambient, equalizer, StudioTile.UPDATES)))
        val empty = StudioLayout.decode("|connection,ambient,equalizer,pressure")
        assertTrue(empty.visible.isEmpty())
    }

    @Test
    fun `keeps valid IDs and appends cards that were not yet known when saved`() {
        val decoded = StudioLayout.decode("pressure,pressure,other,ambient|connection,other")
        assertEquals(listOf(pressure, ambient, equalizer), decoded.visible)
        assertEquals(listOf(connection) + default.hidden, decoded.hidden)
        assertEquals(default, StudioLayout.decode("garbage"))
        assertEquals(default, StudioLayout.decode(null))
    }
}
