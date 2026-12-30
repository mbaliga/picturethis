package com.asoc.picturethis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GlanceTest {
    @get:Rule val temp = TemporaryFolder()
    private var now = 1000L
    private fun store() = ProjectStore(File(temp.root, "projects")) { now++ }
    private fun ProjectStore.make() = create(ByteArray(900) { 7 }.inputStream(), "image/jpeg") { 40 to 30 }

    @Test fun `no projects says nothing at all`() {
        val g = Glance.of(store().list())
        assertEquals(Glance(0, 0, emptyList()), g)
        assertEquals(g, Glance.read(g.write()))
        assertEquals(Reveal.NOTHING, Reveal.of(g.latest.firstOrNull(), asked = true))
    }

    @Test fun `the newest project comes first with its steps and lenses, and survives the file`() {
        val s = store()
        repeat(8) { s.make() }
        var p = s.make()
        val moon = p.history.scene.copy(light = Light(LightKind.MOON), air = Air(hour = 0.9f))
        p = s.save(p.copy(history = p.history.commit(Edit(0, moon, "source"))))
        s.saveThumb(p.id, byteArrayOf(1))
        val g = Glance.of(s.list())
        assertEquals(9, g.count)
        assertEquals(Glance.KEPT, g.latest.size)
        val i = g.latest.first()
        assertEquals(p.id, i.id)
        assertEquals(1, i.steps)
        assertEquals(listOf(Lens.LIGHT, Lens.AIR), i.used)
        assertEquals(Setting.NIGHT, i.settings[Lens.AIR])
        assertEquals(g, Glance.read(g.write()))
        assertTrue(g.latest[1].used.isEmpty())
    }

    @Test fun `the picture is hidden until asked for, and never offered when there is none`() {
        fun item(picture: Long) = Glance.Item("a", 1, 0, picture, emptyMap())
        assertEquals(Reveal.HIDDEN, Reveal.of(item(5), asked = false))
        assertEquals(Reveal.SHOWN, Reveal.of(item(5), asked = true))
        assertEquals(Reveal.NOTHING, Reveal.of(item(0), asked = true))
    }

    @Test fun `a damaged summary is not guessed at`() {
        for (t in listOf("", "{}", "[]", """{"count":1,"bytes":2,"latest":[{"id":"../x","modified":1,"steps":1,"picture":0,"settings":{}}]}""", """{"count":1,"bytes":2,"latest":[{"id":"a"}]}""")) assertNull(t, Glance.read(t))
    }

    @Test fun `each lens says what the picture shows`() {
        val s = Scene()
        fun of(l: Lens, x: Scene) = Setting.of(l, x)
        assertTrue(Lens.entries.none { of(it, s).changed })
        assertEquals(Setting.SUN, of(Lens.LIGHT, s.copy(light = Light(LightKind.SUN))))
        assertEquals(Setting.BLURRED, of(Lens.FOCUS, s.copy(optics = Optics(opening = 0.4f))))
        assertEquals(Setting.PAINTED, of(Lens.SUBJECT, s.copy(subjectMask = "m")))
        assertEquals(Setting.PAINTED, of(Lens.PROTECT, s.copy(protectMask = "m")))
        assertEquals("no subject yet", Setting.OFF, of(Lens.SHADOW, s.copy(shadow = Shadow(0.7f), light = Light(LightKind.MOON))))
        assertEquals(Setting.ON, of(Lens.SHADOW, s.copy(shadow = Shadow(0.7f), light = Light(LightKind.MOON), subjectMask = "m")))
        for ((h, want) in listOf(0.01f to Setting.GOLDEN, 0.38f to Setting.DUSK, 0.63f to Setting.BLUE, 1f to Setting.NIGHT)) assertEquals(want, of(Lens.AIR, s.copy(air = Air(hour = h))))
        assertEquals(Setting.HAZE, of(Lens.AIR, s.copy(air = Air(haze = 0.2f))))
        assertEquals(Setting.AMBER, of(Lens.GLASS, s.copy(glass = Glass(look = Look.AMBER))))
        assertEquals(Setting.CLEAR, of(Lens.GLASS, s.copy(glass = Glass(look = Look.AMBER, depth = 0f))))
        assertEquals(Setting.ADJUSTED, of(Lens.GLASS, s.copy(glass = Glass(grain = 0.1f))))
        for (l in Look.entries) of(Lens.GLASS, s.copy(glass = Glass(look = l)))
    }

    @Test fun `a widget opens only what is on the list`() {
        assertEquals(Way.Camera, Way.parse("camera"))
        assertEquals(Way.Timer(10), Way.parse("timer:10"))
        assertEquals(Way.Import, Way.parse("import"))
        assertEquals(Way.Projects, Way.parse("projects"))
        assertEquals(Way.Open("ab-1"), Way.parse("project:ab-1"))
        assertEquals(Way.Open("ab-1", Lens.AIR), Way.parse("project:ab-1:AIR"))
        for (t in listOf(null, "", "timer", "timer:5", "timer:10:1", "take", "project", "project:", "project:../a", "project:a:NOPE", "project:a:AIR:x", "camera ")) assertNull(t, Way.parse(t))
    }
}
