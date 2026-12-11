package io.github.extrbxy.soundbridge.sony

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MdrFrameTest {
    @Test
    fun `encodes known NC ASM query`() {
        val expected = byteArrayOf(0x3e, 0x0c, 0, 0, 0, 0, 2, 0x66, 0x19, 0x8d.toByte(), 0x3c)
        assertArrayEquals(expected, MdrFrame(0x0c, 0, byteArrayOf(0x66, 0x19)).encode())
    }

    @Test
    fun `decodes escaped payload split between buffers and a second frame in the same buffer`() {
        val payload = byteArrayOf(0x3c, 0x3d, 0x3e)
        val first = MdrFrame(0x0c, 0, payload).encode()
        val second = MdrFrame(1, 1, byteArrayOf()).encode()
        val decoder = MdrFrameDecoder()
        val split = first.indexOf(0x3d) + 1
        assertTrue(decoder.accept(first, split).isEmpty())
        val tail = first.copyOfRange(split, first.size) + second
        val frames = decoder.accept(tail, tail.size)
        assertEquals(2, frames.size)
        assertArrayEquals(payload, frames[0].payload)
        assertEquals(1, frames[1].sequence)
    }

    @Test
    fun `drops bad checksum and oversized frame and resynchronizes on start byte`() {
        val good = MdrFrame(1, 0, byteArrayOf()).encode()
        val corrupt = good.copyOf().apply { this[lastIndex - 1] = 4 }
        val oversized = byteArrayOf(0x3e) + ByteArray(4100)
        val input = corrupt + oversized + good
        assertEquals(1, MdrFrameDecoder().accept(input, input.size).size)
    }
}
