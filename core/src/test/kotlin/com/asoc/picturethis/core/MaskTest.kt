package com.asoc.picturethis.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class MaskTest {
    @Test fun `a mask reads back byte for byte`() {
        val m = Mask(300, 200).apply { stroke(10f, 10f, 250f, 180f, 14f, false) }
        val b = Mask.fromBytes(m.toBytes())
        assertEquals(300, b.width); assertArrayEquals(m.data, b.data)
        assertTrue(m.toBytes().size < 12000)
    }

    @Test fun `damaged masks are refused`() {
        val good = Mask(64, 64).apply { dab(30f, 30f, 12f, false) }.toBytes()
        for (bad in listOf(ByteArray(0), ByteArray(40), good.copyOf(good.size - 8), good.copyOf().also { it[5] = 127 }, good.copyOf().also { it[13] = (it[13] + 1).toByte() }))
            assertThrows(IOException::class.java) { Mask.fromBytes(bad) }
    }

    @Test fun `the brush paints solid in the middle and nothing outside`() {
        val m = Mask(100, 100).apply { dab(50f, 50f, 20f, false) }
        assertEquals(255, m.at(50, 50)); assertEquals(255, m.at(62, 50)); assertEquals(0, m.at(72, 50))
    }

    @Test fun `edge hold stops at a change of colour`() {
        val guide = Frame(100, 100, IntArray(10000) { if (it % 100 < 55) Color.argb(40, 40, 50) else Color.argb(220, 200, 160) })
        val held = Mask(100, 100).apply { dab(45f, 50f, 20f, false, guide, 0.8f) }
        val free = Mask(100, 100).apply { dab(45f, 50f, 20f, false, guide, 0f) }
        assertEquals(255, held.at(50, 50)); assertEquals(0, held.at(58, 50)); assertEquals(255, free.at(58, 50))
    }

    @Test fun `the grid never exceeds its limit and keeps the shape`() {
        assertEquals(800 to 600, Mask.gridFor(800, 600))
        val (w, h) = Mask.gridFor(4000, 3000)
        assertEquals(1536, w); assertEquals(1152, h)
    }

    @Test fun `painting past the border is harmless`() {
        Mask(20, 20).apply { dab(-30f, 5f, 8f, false); stroke(-5f, -5f, 40f, 40f, 6f, false); dab(19.9f, 19.9f, 3f, true) }
    }
}
