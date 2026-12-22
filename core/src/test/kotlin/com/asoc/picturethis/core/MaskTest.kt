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

    @Test fun `bounds hold every painted cell at any picture size`() {
        val m = Mask(90, 60).apply { data[10 * 90 + 0] = -1; data[59 * 90 + 89] = 1; data[30 * 90 + 40] = -1 }
        val b = m.bounds()!!
        for ((w, h) in listOf(90 to 60, 1000 to 667, 31 to 20)) for (y in 0 until h) for (x in 0 until w)
            if (m.sample((x + 0.5f) / w, (y + 0.5f) / h) > 0f || m.at(x * 90 / w, y * 60 / h) > 0) assertTrue("$x,$y of $w", b.row((y + 0.5f) / h) && x in b.from(w) until b.to(w))
        assertEquals(null, Mask(4, 4).bounds())
    }

    @Test fun `bounds follow the brush`() {
        val m = Mask(100, 100).apply { dab(20f, 20f, 5f, false) }
        val before = m.bounds()!!
        m.dab(80f, 80f, 5f, false)
        assertTrue(m.bounds()!!.right > before.right + 0.5f)
        m.dab(50f, 50f, 90f, true)
        assertEquals(null, m.bounds())
    }

    @Test fun `painting past the border is harmless`() {
        Mask(20, 20).apply { dab(-30f, 5f, 8f, false); stroke(-5f, -5f, 40f, 40f, 6f, false); dab(19.9f, 19.9f, 3f, true) }
    }
}
