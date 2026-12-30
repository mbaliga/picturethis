package com.asoc.picturethis.widgets

import android.content.Context
import android.text.format.Formatter
import com.asoc.picturethis.R
import com.asoc.picturethis.core.Glance
import com.asoc.picturethis.core.Lens
import com.asoc.picturethis.core.Reveal
import com.asoc.picturethis.core.Setting
import com.asystemofcells.widgetkit.Art
import com.asystemofcells.widgetkit.Face
import com.asystemofcells.widgetkit.KitWidget
import com.asystemofcells.widgetkit.WidgetSwitch

/** Opens the camera. No widget ever takes the photo. */
class CameraWidget : KitWidget() {
    override fun face(c: Context, id: Int) = say(c, Home.timer(c))
    override fun sample(c: Context) = say(c, 0)
    override fun trouble(c: Context) = say(c, 0)

    private fun say(c: Context, timer: Int): Face = Face().title(c.getString(R.string.pw_camera))
        .label(if (timer > 0) c.getString(R.string.pw_timer, timer) else c.getString(R.string.pw_timer_off))
        .glyph(R.drawable.pw_camera).tap(Home.open(c, "camera"))
        .pad(Face.Pad(R.drawable.pw_camera, c.getString(R.string.pw_open_camera), true, Home.open(c, "camera")))
        .pad(Face.Pad(R.drawable.pw_timer3, c.getString(R.string.pw_camera_timer, 3), Home.open(c, "timer:3")))
        .pad(Face.Pad(R.drawable.pw_timer10, c.getString(R.string.pw_camera_timer, 10), Home.open(c, "timer:10")))
        .pad(Face.Pad(R.drawable.pw_import, c.getString(R.string.pw_import), Home.open(c, "import")))
}

/**
 * The three widgets that speak of projects. The title is what the widget is and stands alone at the smallest size;
 * the quiet line above it is the fact.
 */
abstract class ProjectFace : KitWidget() {
    protected abstract fun say(c: Context, id: Int, g: Glance): Face

    override fun face(c: Context, id: Int): Face {
        val g = Home.glance(c)
        if (g.latest.isNotEmpty()) return say(c, id, g)
        return Face().label(c.getString(R.string.pw_projects)).title(c.getString(R.string.pw_none)).body(c.getString(R.string.pw_none_body)).glyph(R.drawable.pw_import)
            .tap(Home.open(c, "import"))
            .pad(Face.Pad(R.drawable.pw_import, c.getString(R.string.pw_import), true, Home.open(c, "import")))
            .pad(Face.Pad(R.drawable.pw_camera, c.getString(R.string.pw_camera), Home.open(c, "camera")))
    }

    override fun trouble(c: Context): Face = Face().label(c.getString(R.string.pw_projects)).title(c.getString(R.string.pw_trouble)).body(c.getString(R.string.pw_trouble_body))
        .glyph(R.drawable.pw_projects).tap(Home.open(c, "projects"))

    /** Made up, for the launcher's widget list only. */
    override fun sample(c: Context): Face {
        val now = System.currentTimeMillis(); val day = 86_400_000L
        fun item(ago: Long, steps: Int, vararg set: Pair<Lens, Setting>) =
            Glance.Item("sample", now - ago, steps, 1, Lens.entries.associateWith { l -> set.firstOrNull { it.first == l }?.second ?: Setting.of(l, com.asoc.picturethis.core.Scene()) })
        return say(c, 0, Glance(4, 21_000_000, listOf(
            item(day / 9, 14, Lens.LIGHT to Setting.MOON, Lens.AIR to Setting.NIGHT, Lens.GLASS to Setting.COBALT, Lens.SUBJECT to Setting.PAINTED),
            item(day * 2, 5, Lens.GLASS to Setting.AMBER, Lens.FOCUS to Setting.BLURRED),
            item(day * 5, 9, Lens.LIGHT to Setting.SUN, Lens.AIR to Setting.GOLDEN),
            item(day * 9, 0),
        )))
    }
}

/** The project worked on last. A photo can hold anyone, so its picture waits for a press on this very widget. */
class LastProjectWidget : ProjectFace() {
    override fun say(c: Context, id: Int, g: Glance): Face {
        val i = g.latest.first()
        val wanted = Reveal.of(i, WidgetSwitch.on(c, id, SHOW))
        val picture: Art? = if (wanted == Reveal.SHOWN) PictureArt.read(Home.store(c).thumb(i.id)) else null
        val state = if (wanted == Reveal.SHOWN && picture == null) Reveal.NOTHING else wanted
        val fresh = i.steps == 0 && i.used.isEmpty()
        val name = c.getString(if (fresh) R.string.pw_imported else R.string.pw_last_edit)
        val done = if (fresh) c.getString(R.string.pw_no_changes) else c.resources.getQuantityString(R.plurals.pw_steps, i.steps, i.steps)
        val f = Face().label(Home.day(c, i.modified)).asOf(Home.time(c, i.modified)).glyph(R.drawable.pw_projects).tap(Home.open(c, "project:${i.id}"))
        // Beside its picture the words step back, so the picture has the room even in a square.
        if (state == Reveal.SHOWN) f.body(name) else f.title(name).body(done)
        when (state) {
            Reveal.SHOWN -> f.art(picture).pad(Face.Pad(R.drawable.pw_hide, c.getString(R.string.pw_hide), WidgetSwitch.press(c, id, SHOW)))
            Reveal.HIDDEN -> f.art(ShutArt).pad(Face.Pad(R.drawable.pw_show, c.getString(R.string.pw_show), WidgetSwitch.press(c, id, SHOW)))
            Reveal.NOTHING -> Unit
        }
        val eye = when (state) { Reveal.SHOWN -> ". " + c.getString(R.string.pw_shown); Reveal.HIDDEN -> ". " + c.getString(R.string.pw_hidden); Reveal.NOTHING -> "" }
        return f.says("$name, ${Home.stamp(c, i.modified)}. $done$eye")
    }

    private companion object { const val SHOW = "picture" }
}

/** Each lens and what it is set to. A press opens the last project with that lens in hand. */
class LensesWidget : ProjectFace() {
    override fun say(c: Context, id: Int, g: Glance): Face {
        val i = g.latest.first()
        val f = Face().label(Home.day(c, i.modified)).asOf(Home.time(c, i.modified)).title(c.getString(R.string.pw_lenses)).glyph(R.drawable.pw_focus)
            .tap(Home.open(c, "project:${i.id}")).says("${c.getString(R.string.pw_lenses)}. ${c.getString(R.string.pw_last)}, ${Home.stamp(c, i.modified)}. ${Home.used(c, i)}")
        for (l in ORDER) f.row(Face.Row(Home.name(c, l), i.settings[l]?.let { Home.word(c, it) } ?: "", "", Home.mark(l), Home.open(c, "project:${i.id}:${l.name}")))
        return f
    }

    /** The ones that work on any photo at once come first; Shadow and Protect need something painted. */
    private companion object { val ORDER = listOf(Lens.LIGHT, Lens.FOCUS, Lens.AIR, Lens.GLASS, Lens.SUBJECT, Lens.SHADOW, Lens.PROTECT) }
}

/** The latest projects. They have no names in the app, so each is its date and the lenses it used. */
class ProjectsWidget : ProjectFace() {
    override fun say(c: Context, id: Int, g: Glance): Face {
        val size = Formatter.formatShortFileSize(c, g.bytes)
        val f = Face().label(c.getString(R.string.pw_in_all, g.count)).asOf(size).title(c.getString(R.string.pw_projects)).glyph(R.drawable.pw_projects)
            .tap(Home.open(c, "projects")).says("${c.getString(R.string.pw_projects)}. ${c.getString(R.string.pw_in_all, g.count)}. $size")
        for (i in g.latest) f.row(Face.Row(Home.day(c, i.modified), Home.used(c, i), "", 0, Home.open(c, "project:${i.id}")))
        return f.more(g.count, c.getString(R.string.pw_more))
    }
}
