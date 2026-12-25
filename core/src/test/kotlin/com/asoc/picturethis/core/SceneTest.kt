package com.asoc.picturethis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTest {
    private val busy = Scene(
        Light(LightKind.SUN, -0.2f, 0.31f, 0.8f, -0.4f, 0.12f, 0.25f),
        Optics(0.63f, 0.9f, ApertureShape.HEART, 35f, 0.7f, 0.2f),
        Ground(0.41f, 0.77f, DepthShape.BACKDROP), Shadow(0.6f, 0.1f), Air(0.52f, 0.3f, 0.9f),
        Glass(Look.EMBER, 0.4f, -1.3f, 0.2f, 0.5f, 0.6f), "a-1", "b-2",
    )

    @Test fun `every 8 bit value survives the trip through linear light`() {
        for (v in 0..255) assertEquals(v, Color.byte(Color.linear(v)))
    }

    @Test fun `a scene reads back as it was written`() {
        assertEquals(busy, SceneCodec.fromMap(Json.parse(Json.write(SceneCodec.toMap(busy))) as Map<*, *>))
    }

    @Test fun `missing parts take their defaults and wild values are clamped`() {
        assertEquals(Scene(), SceneCodec.fromMap(Json.parse("{}") as Map<*, *>))
        val s = SceneCodec.fromMap(Json.parse("""{"light":{"x":9,"strength":-3},"optics":{"opening":1e30}}""") as Map<*, *>)
        assertEquals(1.5f, s.light.x); assertEquals(0f, s.light.strength); assertEquals(1f, s.optics.opening)
        assertEquals(Scene().optics.focus, Scene(optics = Optics(focus = Float.NaN)).sane().optics.focus)
    }

    @Test fun `malformed scenes are refused`() {
        for (bad in listOf(
            """{"light":3}""", """{"light":{"kind":"LAMP"}}""", """{"optics":{"focus":"near"}}""", """{"subjectMask":"../../etc"}""", """{"protectMask":4}""",
        )) assertThrows(bad, SceneCodec.SchemaException::class.java) { SceneCodec.fromMap(Json.parse(bad) as Map<*, *>) }
        for (bad in listOf("", "{", "{\"a\":}", "[1,]", "{} x", "\"\\q\"", "tru", "[".repeat(200)))
            assertThrows(bad, Json.ParseException::class.java) { Json.parse(bad) }
    }

    @Test fun `text survives json`() {
        val m = mapOf("a \"b\" \\ \n\u0001 é" to listOf(null, true, 1.5, "x"))
        assertEquals(m, Json.parse(Json.write(m)))
    }

    @Test fun `a whole drag is one undo and redo returns to it`() {
        var h = History()
        h = h.commit(Edit(h.revision, busy, "light"))
        assertEquals(1, h.past.size)
        val u = h.undo()
        assertEquals(Scene(), u.scene); assertTrue(u.canRedo); assertFalse(u.canUndo)
        assertEquals(busy, u.redo().scene)
    }

    @Test fun `a repeated or late change is ignored`() {
        val first = Edit(0, busy, "light")
        val h = History().commit(first)
        assertSame(h, h.commit(first))
        assertSame(h, h.commit(Edit(0, Scene(air = Air(1f)), "late")))
        assertSame(h, h.commit(Edit(1, h.scene, "nothing new")))
    }

    @Test fun `history is bounded and keeps the masks it still needs`() {
        var h = History()
        repeat(100) { h = h.commit(Edit(h.revision, h.scene.copy(subjectMask = "m$it"), "paint")) }
        assertEquals(History.LIMIT, h.past.size)
        assertEquals(History.LIMIT + 1, h.masks().size)
        assertFalse("m1" in h.masks()); assertTrue("m99" in h.masks())
    }

    @Test fun `every click of every ring reads back as the same click`() {
        for (lens in Lens.entries) for (ring in lens.rings) {
            for (i in 0 until ring.scale.steps) {
                val b = ring.set(Bench(Scene()), i)
                if (ring.id == "horizon" && i !in 2..95 || ring.id == "foot" && i < 5) continue
                assertEquals("${lens.title} ${ring.name} $i", i, ring.get(b.copy(scene = b.scene.sane())))
                assertTrue(ring.scale.text(i).isNotBlank())
            }
            assertTrue(ring.get(Bench(Scene())) in 0 until ring.scale.steps)
        }
    }

    @Test fun `ring names are unique within a lens`() {
        for (lens in Lens.entries) assertEquals(lens.rings.size, lens.rings.map { it.id }.toSet().size)
    }
}
