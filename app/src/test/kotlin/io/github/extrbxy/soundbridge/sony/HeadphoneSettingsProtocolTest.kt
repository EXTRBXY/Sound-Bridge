package io.github.extrbxy.soundbridge.sony

import io.github.extrbxy.soundbridge.device.AmbientSensitivity
import io.github.extrbxy.soundbridge.device.AmbientSettings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HeadphoneSettingsProtocolTest {
    @Test
    fun `ambient edit changes only selected fields from the latest hardware payload`() {
        val expected = AmbientSettings(13, false, false, AmbientSensitivity.STANDARD)
        val current = NcAsm.parse(byteArrayOf(0x67, 0x19, 1, 1, 1, 0, 0, 0, 2))!!
        assertEquals(0, current.settings!!.level)
        assertArrayEquals(
            byteArrayOf(0x68, 0x19, 1, 1, 1, 1, 0, 0, 2),
            current.writeSettings(expected, expected.copy(voiceFocus = true))
        )
        assertArrayEquals(
            byteArrayOf(0x68, 0x19, 1, 1, 1, 0, 0, 1, 1),
            current.writeSettings(
                expected,
                expected.copy(automatic = true, sensitivity = AmbientSensitivity.HIGH)
            )
        )
        assertNull(current.writeSettings(expected, expected.copy(level = 0)))
        val anc = NcAsm.parse(byteArrayOf(0x67, 0x19, 1, 1, 0, 0, 12, 0, 2))!!
        assertNull(anc.writeSettings(expected, expected.copy(level = 8)))
    }

    @Test
    fun `manual level cannot be set while auto is active`() {
        val automatic = AmbientSettings(7, false, true, AmbientSensitivity.HIGH)
        val packet = NcAsm.parse(byteArrayOf(0x67, 0x19, 1, 1, 1, 0, 7, 1, 1))!!
        assertNull(packet.writeSettings(automatic, automatic.copy(level = 15)))
        assertNotNull(
            packet.writeSettings(automatic, automatic.copy(level = 15, automatic = false))
        )
    }

    @Test
    fun `XM6 EQ accepts only supported ten band profiles and applies custom payloads`() {
        val capability = Xm6Equalizer.capability(
            byteArrayOf(0x51, 4, 10, 13, 3, 0, 0, 0xa0.toByte(), 0, 0xa2.toByte(), 0)
        )!!
        val bands = listOf(12, 11, 9, 8, 6, 6, 4, 3, 1, 0)
        val read = byteArrayOf(0x57, 4, 0xa0.toByte(), 10) + bands.map(Int::toByte).toByteArray()
        val state = Xm6Equalizer.reading(read, capability)!!
        assertEquals(listOf(0, 0xa0, 0xa2), state.supportedPresets)
        assertEquals(bands, state.bands)
        assertEquals(12, state.maxLevel)
        assertEquals(16000, state.frequencies.last())
        assertArrayEquals(
            byteArrayOf(0x58, 4, 0xa2.toByte(), 10) + bands.map(Int::toByte).toByteArray(),
            Xm6Equalizer.write(state, 0xa2, bands)
        )
        assertArrayEquals(byteArrayOf(0x58, 4, 0, 0), Xm6Equalizer.write(state, 0, null))
        assertNull(Xm6Equalizer.write(state, 0xa1, null))
        assertNull(Xm6Equalizer.write(state, 0, bands))
        assertNull(Xm6Equalizer.reading(read.copyOf(read.size - 1), capability))
        assertNull(Xm6Equalizer.reading(read.copyOf().apply { this[4] = 13 }, capability))
        assertNull(Xm6Equalizer.capability(byteArrayOf(0x51, 0, 6, 21, 1, 0, 0)))
    }
}
