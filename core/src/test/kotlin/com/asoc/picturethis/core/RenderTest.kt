package com.asoc.picturethis.core

import com.asoc.picturethis.testdata.SyntheticPhoto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RenderTest {
    private val w = 180
    private val h = 240
    private val photo = Frame(w, h, SyntheticPhoto.draw(w, h))
    private val cat = Mask(w, h).also { m ->
        for (y in 0 until h) for (x in 0 until w) m.data[y * w + x] = (SyntheticPhoto.cat((x + 0.5f) / w, (y + 0.5f) / h) * 255).toInt().toByte()
    }
    private val ground = Ground(SyntheticPhoto.HORIZON, SyntheticPhoto.FOOT)
    private val everything = Scene(
        Light(LightKind.MOON, 0.4f, 0.2f, 0.9f, 0.3f, 0.6f, 0.5f), Optics(0.2f, 1f, ApertureShape.STAR, 20f, 1f, 0.5f), ground,
        Shadow(1f, 0.5f), Air(0.6f, 0.6f, 1f), Glass(Look.EMBER, 1f, 0.8f, 0.6f, 0.8f, 0.8f), "s", "p",
    )

    private fun luma(p: Int) = Color.luma(Color.linear(p shr 16), Color.linear(p shr 8), Color.linear(p))

    @Test fun `an untouched scene gives back the same pixels`() {
        assertArrayEquals(photo.argb, Renderer.render(photo, Scene()).argb)
        // Marking a subject and ground lines on their own changes nothing either.
        assertArrayEquals(photo.argb, Renderer.render(photo, Scene(ground = ground, subjectMask = "s", shadow = Shadow(1f)), cat).argb)
    }

    @Test fun `protected pixels equal the original after every edit at once`() {
        val m = Mask(w, h).apply { dab(90f, 60f, 26f, false); stroke(20f, 200f, 150f, 210f, 9f, false) }
        val out = Renderer.render(photo, everything, cat, m)
        var locked = 0; var changed = 0
        for (i in out.argb.indices) {
            if (m.data[i].toInt() and 255 == 255) { locked++; assertEquals(photo.argb[i], out.argb[i]) } else if (photo.argb[i] != out.argb[i]) changed++
        }
        assertTrue(locked > 2500); assertTrue(changed > 30000)
    }

    @Test fun `protection holds on a grid coarser than the photo, and the digest proves it`() {
        val big = Frame(400, 533, SyntheticPhoto.draw(400, 533))
        val m = Mask(150, 200).apply { dab(75f, 90f, 40f, false) }
        val before = ProtectedDigest(m, 400, 533).apply { add(0, 533, big.argb) }
        val out = IntArray(400 * 533)
        Renderer(everything, 400, 533, FrameSource(big).reduced(200), cat, m).render(0, 533, big.argb, out)
        val after = ProtectedDigest(m, 400, 533).apply { add(0, 533, out) }
        assertTrue(before.count > 10000); assertEquals(before.count, after.count)
        val sum = before.finish()
        assertEquals(sum, after.finish())
        // One changed bit inside is enough to break it.
        val i = 240 * 400 + 200
        out[i] = out[i] xor 1
        assertNotEquals(sum, ProtectedDigest(m, 400, 533).apply { add(0, 533, out) }.finish())
    }

    @Test fun `erasing protection gives the pixels back to the edit`() {
        val m = Mask(w, h).apply { dab(90f, 60f, 26f, false); dab(90f, 60f, 60f, true) }
        assertTrue(m.isEmpty)
        assertArrayEquals(Renderer.render(photo, everything, cat).argb, Renderer.render(photo, everything, cat, m).argb)
    }

    @Test fun `a picture rendered a few rows at a time equals one rendered whole`() {
        val m = Mask(w, h).apply { dab(60f, 60f, 20f, false) }
        val whole = Renderer.render(photo, everything, cat, m)
        val r = Renderer(everything, w, h, photo, cat, m)
        val parts = photo.argb.copyOf()
        val rows = IntArray(17 * w)
        var y = 0
        while (y < h) {
            val n = minOf(17, h - y)
            System.arraycopy(parts, y * w, rows, 0, n * w)
            r.render(y, n, rows, rows)
            System.arraycopy(rows, 0, parts, y * w, n * w)
            y += n
        }
        assertArrayEquals(whole.argb, parts)
    }

    @Test fun `cancelling stops the work`() {
        assertThrows(RenderCancelled::class.java) { Renderer.render(photo, everything, cat, cancel = Cancel().apply { stop() }) }
    }

    /** One white point on black, far behind the focus, must take the shape of the opening. */
    private val N = 501

    private fun point(shape: ApertureShape): Frame {
        val f = Frame(N, N, IntArray(N * N) { 255 shl 24 })
        for (y in N / 2 - 1..N / 2 + 1) for (x in N / 2 - 1..N / 2 + 1) f.argb[y * N + x] = -1
        return Renderer.render(f, Scene(optics = Optics(1f, 1f, shape, 0f, 1f), ground = Ground(0.9f, 0.95f, DepthShape.BACKDROP)), reach = 40f)
    }

    private fun Frame.lit(x: Int, y: Int) = luma(argb[y * width + x]) > 0.01f

    @Test fun `out of focus points take the shape of the opening`() {
        val counts = ApertureShape.entries.associateWith { s -> point(s).argb.count { luma(it) > 0.01f } }
        // Equal area, so the amount of blur does not depend on the shape.
        val round = counts.getValue(ApertureShape.ROUND)
        for ((s, n) in counts) assertTrue("$s $n vs $round", n in (round * 0.75).toInt()..(round * 1.45).toInt())
        val heart = point(ApertureShape.HEART)
        // Upright: a notch at the top, a point at the bottom.
        val rows = (0 until N).filter { y -> (0 until N).any { heart.lit(it, y) } }
        fun width(y: Int) = (0 until N).count { heart.lit(it, y) }
        assertTrue(width(rows.last() - 1) < width(rows.first() + 2))
        assertTrue("notch", !heart.lit(N / 2, rows.first()) && !heart.lit(N / 2, rows.first() + 1))
        val star = point(ApertureShape.STAR)
        val starRows = (0 until N).filter { y -> (0 until N).any { star.lit(it, y) } }
        assertTrue("star stands on two feet", (0 until N).count { star.lit(it, starRows.first() + 1) } < (0 until N).count { star.lit(it, starRows.last() - 3) })
    }

    @Test fun `focus treats lamps in the photo and the added moon alike`() {
        fun at(focus: Float) = Renderer.render(photo, Scene(light = Light(LightKind.MOON, 0.5f, 0.2f, 0.8f, 0f, 0.05f), optics = Optics(focus, 0.8f), ground = ground))
        val sharp = at(0f); val soft = at(1f)
        fun peak(f: Frame, y0: Float, y1: Float) = ((y0 * h).toInt() until (y1 * h).toInt()).maxOf { y -> (0 until w).maxOf { x -> luma(f.argb[y * w + x]) } }
        assertTrue(peak(sharp, 0.17f, 0.23f) > peak(soft, 0.17f, 0.23f))
        fun spread(f: Frame) = ((SyntheticPhoto.HORIZON - 0.06f) * h).toInt().let { y -> (y until y + 14).sumOf { r -> (0 until w).count { x -> luma(f.argb[r * w + x]) > 0.12f } } }
        assertTrue(spread(soft) > spread(sharp) * 1.5)
    }

    @Test fun `a focused subject stays sharp and does not smear into the background`() {
        val f = Frame(120, 120, IntArray(120 * 120) { Color.argb(30, 60, 200) })
        val m = Mask(120, 120)
        for (y in 40 until 100) for (x in 40 until 80) { f.argb[y * 120 + x] = Color.argb(230, 40, 30); m.data[y * 120 + x] = -1 }
        val g = Ground(0.3f, 0.8f, DepthShape.BACKDROP)
        val focus = (0.8f - 0.3f) / 0.7f
        val out = Renderer.render(f, Scene(optics = Optics(focus, 1f, sparkle = 0f), ground = g, subjectMask = "s"), m)
        for (y in 42 until 98) for (x in 42 until 78) assertEquals(f.argb[y * 120 + x], out.argb[y * 120 + x])
        // Three pixels outside the subject the background keeps its own colour: no red halo.
        for (y in 45 until 95) assertTrue(abs(((out.argb[y * 120 + 36] shr 16) and 255) - 30) <= 2)
    }

    @Test fun `a blurred subject in front spreads over a sharp background`() {
        val f = Frame(120, 120, IntArray(120 * 120) { Color.argb(30, 60, 200) })
        val m = Mask(120, 120)
        for (y in 40 until 100) for (x in 40 until 80) { f.argb[y * 120 + x] = Color.argb(230, 40, 30); m.data[y * 120 + x] = -1 }
        val out = Renderer.render(f, Scene(optics = Optics(0f, 1f, sparkle = 0f), ground = Ground(0.3f, 0.8f, DepthShape.BACKDROP), subjectMask = "s"), m)
        assertTrue(((out.argb[70 * 120 + 38] shr 16) and 255) > 80)
        assertTrue(((out.argb[70 * 120 + 41] shr 16) and 255) < 225)
        assertEquals(f.argb[70 * 120 + 5], out.argb[70 * 120 + 5])
    }

    private fun shadow(l: Light, strength: Float = 1f): Frame {
        val pole = Mask(200, 200)
        for (y in 80..140) for (x in 98..101) pole.data[y * 200 + x] = -1
        val flat = Frame(200, 200, IntArray(200 * 200) { Color.argb(128, 128, 128) })
        val s = Scene(light = l, ground = Ground(0.5f, 0.7f), shadow = Shadow(strength, 0f), subjectMask = "s")
        val on = Renderer.render(flat, s, pole); val off = Renderer.render(flat, s.copy(shadow = Shadow(0f)), pole)
        return Frame(200, 200, IntArray(200 * 200) { if (luma(on.argb[it]) < luma(off.argb[it]) * 0.8f) -1 else 0 })
    }

    @Test fun `the shadow falls away from the light and grows as the light sinks`() {
        fun cells(f: Frame) = f.argb.indices.filter { f.argb[it] == -1 }.map { it % 200 to it / 200 }
        val left = cells(shadow(Light(LightKind.MOON, 0.2f, 0.1f)))
        val right = cells(shadow(Light(LightKind.MOON, 0.8f, 0.1f)))
        assertTrue(left.isNotEmpty() && left.all { it.first >= 98 && it.second >= 140 })
        assertTrue(right.isNotEmpty() && right.all { it.first <= 101 && it.second >= 140 })
        val high = cells(shadow(Light(LightKind.MOON, 0.3f, -0.4f))).maxOf { it.second }
        val low = cells(shadow(Light(LightKind.MOON, 0.3f, 0.2f))).maxOf { it.second }
        assertTrue("$low > $high", low > high)
    }

    @Test fun `the shadow tip sits where perspective says it should`() {
        // Pole foot (100,140), top (100,80), horizon 100, light (40,-40).
        // Tip = line(light, top) crossed with line(point under the light on the horizon, foot).
        val light = Light(LightKind.SUN, 0.2f, -0.2f)
        val cells = shadow(light).let { f -> f.argb.indices.filter { f.argb[it] == -1 }.map { it % 200 to it / 200 } }
        // light->top: (40,-40)+(60,120)s ; under->foot: (40,100)+(60,40)r ; s = r = 1.75 -> (145, 170)
        val tip = cells.maxByOrNull { it.second }!!
        assertEquals(170.0, tip.second.toDouble(), 2.5)
        assertEquals(145.0, cells.filter { it.second == tip.second }.map { it.first }.average(), 3.0)
    }

    @Test fun `no light, no subject or a light under the horizon casts nothing`() {
        assertTrue(shadow(Light(LightKind.NONE, 0.2f, 0.1f)).argb.none { it == -1 })
        assertTrue(shadow(Light(LightKind.MOON, 0.2f, 0.7f)).argb.none { it == -1 })
    }

    @Test fun `a shadow crossing a protected area is reported and the area wins`() {
        val m = Mask(w, h).apply { dab(130f, 215f, 22f, false) }
        val s = Scene(light = Light(LightKind.MOON, 0.42f, 0.17f), ground = ground, shadow = Shadow(1f, 0f), subjectMask = "s", protectMask = "p")
        assertTrue(Renderer(s, w, h, photo, cat, m).shadowConflict() > 0.05f)
        assertEquals(0f, Renderer(s, w, h, photo, cat, Mask(w, h).apply { dab(20f, 20f, 10f, false) }).shadowConflict())
        val out = Renderer.render(photo, s, cat, m)
        assertEquals(photo.argb[215 * w + 130], out.argb[215 * w + 130])
    }

    @Test fun `the subject stands in front of the moon`() {
        val m = Mask(w, h).apply { for (y in 0 until h) for (x in 85..95) data[y * w + x] = -1 }
        val out = Renderer.render(photo, Scene(light = Light(LightKind.MOON, 0.5f, 0.2f, 1f, 0f, 0.8f), ground = ground, subjectMask = "s"), m)
        assertTrue(luma(out.argb[48 * w + 90]) < luma(out.argb[48 * w + 78]) * 0.6f)
    }

    @Test fun `every look changes the picture and silver has no colour`() {
        val seen = HashSet<Int>()
        for (look in Look.entries) seen += Renderer.render(photo, Scene(glass = Glass(look, 1f))).argb.contentHashCode()
        assertEquals(Look.entries.size, seen.size)
        for (p in Renderer.render(photo, Scene(glass = Glass(Look.SILVER, 1f))).argb) { assertEquals((p shr 16) and 255, (p shr 8) and 255); assertEquals(p and 255, (p shr 8) and 255) }
    }

    @Test fun `reducing keeps size, shape and brightness`() {
        val f = FrameSource(photo).reduced(100)
        assertEquals(75, f.width); assertEquals(100, f.height)
        assertEquals(photo.argb.map { luma(it).toDouble() }.average(), f.argb.map { luma(it).toDouble() }.average(), 0.004)
        assertArrayEquals(photo.argb, FrameSource(photo).reduced(1000).argb)
    }

    @Test fun `odd shapes render`() {
        for ((a, b) in listOf(1 to 1, 1 to 40, 63 to 2, 7 to 5)) {
            val f = Frame(a, b, IntArray(a * b) { Color.argb(it % 255, 90, 200) })
            Renderer.render(f, everything.copy(subjectMask = "s"), Mask(a, b), Mask(a, b))
        }
    }
}
