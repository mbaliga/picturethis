package com.asoc.picturethis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraScalesTest {
    @Test fun `shutter clicks stay inside what the camera reports and run slow to fast`() {
        val s = CameraScales.speeds(100_000, 500_000_000)
        assertTrue(s.all { it in 100_000..500_000_000 }); assertEquals(s.sortedDescending(), s)
        assertEquals("1/2", s.first().let { if (it == 500_000_000L) "1/2" else "?" })
        assertEquals("1/125", CameraScales.speedText(8_000_000)); assertEquals("0.5 s", CameraScales.speedText(500_000_000))
        assertEquals("2 s", CameraScales.speedText(2_000_000_000)); assertEquals("1/60", CameraScales.speedText(16_666_666))
    }

    @Test fun `neighbouring shutter clicks are never more than half a stop apart`() {
        val s = CameraScales.speeds(1, Long.MAX_VALUE)
        s.zipWithNext { a, b -> assertTrue("$a $b", CameraScales.stopsBetween(a, 100, b, 100) in 0.15..0.5) }
    }

    @Test fun `iso clicks stay inside the range`() = assertEquals(listOf(50, 64, 80, 100), CameraScales.isos(50, 110))

    @Test fun `focus distances read like a lens`() {
        val f = CameraScales.focus(10f)
        assertEquals("∞", CameraScales.distanceText(f.first())); assertEquals("10 cm", CameraScales.distanceText(f.last()))
        assertEquals("2 m", CameraScales.distanceText(0.5f)); assertEquals("20 m", CameraScales.distanceText(0.05f))
    }

    @Test fun `lens stops come only from lenses inside the zoom range`() {
        val s = CameraScales.stops(24f, listOf(13f, 24f, 72f, 240f), 0.54f, 8f)
        assertEquals(listOf("13", "24", "72"), s.map { it.label }); assertEquals(1f, s[1].zoom); assertEquals(3f, s[2].zoom)
        assertEquals(listOf("26"), CameraScales.stops(26f, emptyList(), 1f, 10f).map { it.label })
        // Two sensors behind the same lens are one stop.
        assertEquals(1, CameraScales.stops(24f, listOf(24.4f, 23f), 1f, 10f).size)
    }

    @Test fun `equivalent focal length matches a known sensor`() = assertEquals(24.0, CameraScales.equivalent(6.4f, 9.2f, 6.9f).toDouble(), 0.7)
}
