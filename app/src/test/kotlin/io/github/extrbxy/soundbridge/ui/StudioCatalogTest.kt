package io.github.extrbxy.soundbridge.ui

import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.HeadphoneControls
import io.github.extrbxy.soundbridge.device.HeadphoneMedia
import io.github.extrbxy.soundbridge.device.HeadphoneStatus
import io.github.extrbxy.soundbridge.device.HeadphoneToggle
import io.github.extrbxy.soundbridge.device.ProbeSelection
import io.github.extrbxy.soundbridge.device.ProbeState
import io.github.extrbxy.soundbridge.device.SafeListeningStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class StudioCatalogTest {
    private val offline = ProbeState(ProbeSelection())
    private val ready = offline.copy(status = ControlStatus.READY)

    @Test
    fun `search matches all words in any order and preserves layout order`() {
        val sections = listOf(StudioTile.HEAD_GESTURES, StudioTile.SIDETONE, StudioTile.BLUETOOTH)
        val titles = mapOf(
            StudioTile.HEAD_GESTURES to "Жесты для звонков",
            StudioTile.SIDETONE to "Свой голос во время звонка",
            StudioTile.BLUETOOTH to "Bluetooth-подключения"
        )
        assertEquals(
            listOf(StudioTile.HEAD_GESTURES, StudioTile.SIDETONE),
            matchingStudioTiles(sections, StudioCategory.CONTROLS, "  ЗВОНК  ", titles)
        )
        assertEquals(
            listOf(StudioTile.HEAD_GESTURES),
            matchingStudioTiles(sections, null, "звонков   жесты", titles)
        )
        assertEquals(sections, matchingStudioTiles(sections, null, "", titles))
        assertEquals(
            emptyList<StudioTile>(),
            matchingStudioTiles(sections, StudioCategory.DEVICES, "звонк", titles)
        )
    }

    @Test
    fun `search treats ye with or without diaeresis as the same letter`() {
        val tile = StudioTile.HEAD_GESTURES
        assertEquals(
            listOf(tile),
            matchingStudioTiles(listOf(tile), null, "неподтвержден", mapOf(tile to "Неподтверждён"))
        )
    }

    @Test
    fun `missing values do not imply unsupported and off is a valid readback`() {
        val tile = StudioTile.HEAD_GESTURES
        assertEquals(StudioAvailability.CONNECT, tile.availability(offline))
        assertEquals(
            StudioAvailability.READING,
            tile.availability(offline.copy(status = ControlStatus.CONNECTING))
        )
        assertEquals(StudioAvailability.NO_DATA, tile.availability(ready))
        val status = HeadphoneStatus(
            controls = HeadphoneControls(toggles = mapOf(HeadphoneToggle.HEAD_GESTURES to false))
        )
        assertEquals(
            StudioAvailability.CONTROLS,
            tile.availability(ready.copy(headphoneStatus = status))
        )
        assertEquals(StudioAvailability.CONTROLS, StudioTile.EQUALIZER.availability(offline))
    }

    @Test
    fun `only confirmed safe listening availability is reported as unsupported`() {
        val tile = StudioTile.SAFE_LISTENING
        assertEquals(StudioAvailability.NO_DATA, tile.availability(ready))
        val denied = ready.copy(
            headphoneStatus = HeadphoneStatus(
                safeListening = SafeListeningStatus(available = false)
            )
        )
        assertEquals(StudioAvailability.UNSUPPORTED, tile.availability(denied))
    }

    @Test
    fun `volume is offered only for the current channel and confirmed call state`() {
        val tile = StudioTile.VOLUME
        val playback = HeadphoneMedia(musicVolume = 61, inCall = false)
        val status = HeadphoneStatus(media = playback)
        assertEquals(
            StudioAvailability.CONTROLS,
            tile.availability(ready.copy(headphoneStatus = status))
        )
        val inCall = status.copy(media = playback.copy(inCall = true))
        assertEquals(
            StudioAvailability.NO_DATA,
            tile.availability(ready.copy(headphoneStatus = inCall))
        )
    }

    @Test
    fun `quick choices prefer current and recent but never guess unsupported presets`() {
        assertEquals(
            listOf(0, 0xa2, 0x20),
            quickEqualizerPresets(listOf(0, 0x20, 0xa2, 0x33), 0xa2, listOf(0xa4, 0x20, 0xa2))
        )
        assertEquals(listOf(0xa1), quickEqualizerPresets(listOf(0xa1, 0xa1), 0x20, listOf(0)))
        assertEquals(emptyList<Int>(), quickEqualizerPresets(emptyList(), 0, listOf(0xa1)))
    }
}
