package com.asoc.picturethis.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.asoc.picturethis.AppModel
import com.asoc.picturethis.Export
import com.asoc.picturethis.LocalFeel
import com.asoc.picturethis.Paint
import com.asoc.picturethis.SceneModel
import com.asoc.picturethis.core.Lens
import com.asoc.picturethis.core.LightKind
import com.asoc.picturethis.core.Touch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Where a finger is on the picture, for the magnifier in the glass. */
private class Finger(val u: Float, val v: Float)

@Composable
fun SceneScreen(app: AppModel, model: SceneModel) {
    val skin = LocalSkin.current
    val feel = LocalFeel.current
    var compare by remember { mutableStateOf(false) }
    var about by rememberSaveable { mutableStateOf(false) }
    var finger by remember { mutableStateOf<Finger?>(null) }

    val top: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Tap("Back", { app.back() }, Modifier.testTag("back")) { Icon(Glyph.BACK, skin.ink) }
            Row {
                Tap("Undo", { model.undo() }, Modifier.testTag("undo"), enabled = model.canUndo) { Icon(Glyph.UNDO, if (model.canUndo) skin.ink else skin.faint) }
                Tap("Redo", { model.redo() }, Modifier.testTag("redo"), enabled = model.canRedo) { Icon(Glyph.REDO, if (model.canRedo) skin.ink else skin.faint) }
                Compare(compare) { compare = it }
                Tap("Export", { compare = false; model.export = Export.Choosing }, Modifier.testTag("export"), enabled = model.picture != null) { Icon(Glyph.EXPORT, if (model.picture != null) skin.ink else skin.faint) }
            }
        }
    }
    val photo: @Composable (Modifier) -> Unit = { m ->
        Box(m) {
            PhotoCanvas(model, compare, Modifier.fillMaxSize()) { finger = it }
            val note = model.notice ?: hint(model)?.first
            if (note != null && finger == null && !compare) {
                val go = hint(model)?.second
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))).padding(top = 28.dp, bottom = 4.dp), Alignment.Center) {
                    if (model.notice == null && go != null) Do(note, { feel.swap(); model.choose(go) }, size = 13) else Say(note, Modifier.padding(horizontal = 14.dp, vertical = 8.dp).testTag("note"), size = 13, align = TextAlign.Center)
                }
            }
            if (compare) Say("original", Modifier.align(Alignment.TopCenter).padding(top = 8.dp), skin.ink, 13)
        }
    }
    val controls: @Composable (Dp) -> Unit = { d ->
        val lens = model.lens
        val ring = model.ring
        val value = ring.get(model.bench)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Words(lens.rings.map { it.name }, lens.rings.indexOf(ring), { feel.tick(false); model.chooseRing(lens.rings[it].id) }, Modifier.weight(1f), 13, "ring") { "$it ring" }
            }
            Box(Modifier.fillMaxWidth()) {
                Reading(
                    ring.scale.text(value), { step(model, value - 1, feel) }, { step(model, value + 1, feel) }, ring.name, enabled = !model.project.readOnly,
                )
                Tap("About the ${lens.title} lens", { about = true }, Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).testTag("info")) { Icon(Glyph.INFO, skin.soft) }
                val paint = paintOf(lens)
                if (paint != null) Row(Modifier.align(Alignment.CenterStart).padding(start = 4.dp)) {
                    Word(if (model.erasing) "erase" else "paint", true, { model.erasing = !model.erasing; feel.tick(false) }, size = 13, tag = "erase", label = if (model.erasing) "Erasing. Tap to paint" else "Painting. Tap to erase")
                }
            }
            Box(Modifier.fillMaxWidth().height(d * 0.93f), Alignment.TopCenter) {
                val picture = model.picture
                Rack(
                    Lens.entries.size, lens.ordinal, { model.choose(Lens.entries[it]) }, { Lens.entries[it].title }, ring.scale, ring.name, value,
                    { model.turn(it) }, { model.settle() }, glassLabel(model), { tapGlass(model, feel) }, d, Modifier.wrapContentHeight(Alignment.Top, unbounded = true),
                    glassEnabled = !model.project.readOnly,
                ) { i, c, r, a ->
                    val s = model.bench.scene
                    val f = finger
                    val l = Lens.entries[i]
                    if (f != null && picture != null && l == lens) {
                        through(picture, c, r * 0.97f, f.u, f.v, maxOf(picture.width, picture.height) * 0.075f, a, model.overlay)
                        drawCircle(skin.ink.copy(alpha = 0.8f), 2.dp.toPx(), c)
                        if (paintOf(l) != null) drawCircle(skin.ink.copy(alpha = 0.6f), (model.brushRadius / 0.075f * r).coerceAtMost(r * 0.97f), c, style = Stroke(1.dp.toPx()))
                    } else when (l) {
                        Lens.LIGHT -> lightGlass(skin, s, c, r, a)
                        Lens.FOCUS -> opening(skin, s, c, r, a)
                        Lens.SUBJECT -> brushGlass(skin, model.bench.tools.brush, false, picture, c, r, a)
                        Lens.SHADOW -> shadowGlass(skin, s, c, r, a)
                        Lens.AIR -> airGlass(s, c, r, a)
                        Lens.GLASS -> tintGlass(s, model.original, c, r, a)
                        Lens.PROTECT -> brushGlass(skin, model.bench.tools.brush, true, picture, c, r, a)
                    }
                }
            }
            Words(Lens.entries.map { it.title }, lens.ordinal, { if (it != lens.ordinal) { feel.swap(); model.choose(Lens.entries[it]) } }, size = 15, tag = "lens", describe = { "$it lens" })
        }
    }

    Box(Modifier.fillMaxSize().ground(skin)) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (maxWidth <= maxHeight) {
            val d = minOf(maxWidth * 0.58f, maxHeight * 0.265f).coerceIn(140.dp, 290.dp)
            Column(Modifier.fillMaxSize()) { top(); photo(Modifier.fillMaxWidth().weight(1f)); controls(d) }
        } else {
            val side = (maxWidth * 0.42f).coerceIn(260.dp, 460.dp)
            val d = minOf(side * 0.62f, maxHeight * 0.48f).coerceAtLeast(120.dp)
            val a: @Composable () -> Unit = { Column(Modifier.width(side).fillMaxHeight().verticalScroll(rememberScrollState()), Arrangement.Center) { top(); controls(d) } }
            Row(Modifier.fillMaxSize()) {
                if (app.prefs.leftHanded) a()
                photo(Modifier.weight(1f).fillMaxHeight())
                if (!app.prefs.leftHanded) a()
            }
        }
    }
        if (about) Sheet({ about = false }) {
            Say(model.lens.title, size = 24, weight = FontWeight.Medium)
            Say(model.lens.about, Modifier.padding(top = 12.dp), size = 16)
            Do("close", { about = false }, Modifier.padding(top = 14.dp).align(Alignment.End), strong = true, size = 15)
        }
        model.export?.let { ExportSheet(model, it) }
        model.failed?.let {
            Box(Modifier.fillMaxSize().ground(skin), Alignment.Center) {
                Column(Modifier.padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) { Say(it, size = 16, align = TextAlign.Center); Do("back", { app.back() }, strong = true, size = 15) }
            }
        }
    }
}

private fun step(model: SceneModel, to: Int, feel: com.asoc.picturethis.Feel) {
    if (to !in 0 until model.ring.scale.steps) { feel.stop(); return }
    feel.tick(true); model.turn(to); model.settle()
}

private fun paintOf(l: Lens) = when (l.touch) { Touch.PAINT_SUBJECT -> Paint.SUBJECT; Touch.PAINT_PROTECT -> Paint.PROTECT; else -> null }

private fun glassLabel(m: SceneModel) = when (m.lens) {
    Lens.LIGHT -> when (m.bench.scene.light.kind) { LightKind.NONE -> "Put a moon in the sky"; LightKind.MOON -> "Change the moon to a sun"; LightKind.SUN -> "Take the light away" }
    Lens.FOCUS -> "Next shape of the opening"
    Lens.SUBJECT, Lens.PROTECT -> if (m.erasing) "Switch to painting" else "Switch to erasing"
    Lens.SHADOW -> if (m.bench.scene.shadow.strength > 0f) "Shadow off" else "Shadow on"
    Lens.AIR -> "Next hour"
    Lens.GLASS -> "Next look"
}

/** A tap on the glass goes to the lens's next state, the way a filter flips into place. */
private fun tapGlass(m: SceneModel, feel: com.asoc.picturethis.Feel) {
    feel.swap()
    val b = m.bench; val s = b.scene
    fun next(id: String) { val r = m.lens.rings.first { it.id == id }; m.chooseRing(id); m.change(r.set(b, (r.get(b) + 1) % r.scale.steps)); m.settle(id) }
    when (m.lens) {
        Lens.LIGHT -> next("source")
        Lens.FOCUS -> next("shape")
        Lens.SUBJECT, Lens.PROTECT -> m.erasing = !m.erasing
        Lens.SHADOW -> { m.change(b.copy(scene = s.copy(shadow = s.shadow.copy(strength = if (s.shadow.strength > 0f) 0f else 0.7f)))); m.settle("shadow") }
        Lens.AIR -> { val t = listOf(0f, 0.28f, 0.52f, 0.75f, 1f); m.change(b.copy(scene = s.copy(air = s.air.copy(hour = t.firstOrNull { it > s.air.hour + 0.01f } ?: 0f)))); m.settle("hour") }
        Lens.GLASS -> next("look")
    }
}

/** Says why a control has nothing to work on yet, and where to go for it. */
private fun hint(m: SceneModel): Pair<String, Lens?>? {
    val s = m.bench.scene
    return when {
        m.project.readOnly -> "Made with a newer version. You can look and export." to null
        m.lens == Lens.SHADOW && !m.hasSubject -> "Paint a subject first" to Lens.SUBJECT
        m.lens == Lens.SHADOW && s.light.kind == LightKind.NONE -> "Place a light first" to Lens.LIGHT
        m.lens == Lens.SHADOW && s.light.y >= s.ground.horizon -> "The light is below the horizon" to Lens.LIGHT
        m.lens == Lens.FOCUS && m.ring.id != "opening" && s.optics.opening == 0f -> "Turn opening to see blur" to null
        (m.lens == Lens.SHADOW || m.lens == Lens.LIGHT || m.lens == Lens.PROTECT) && m.conflict > 0.01f -> "The shadow stops at the protected area" to (if (m.lens == Lens.LIGHT) Lens.PROTECT else Lens.LIGHT)
        m.lens == Lens.SUBJECT && !m.hasSubject -> "Paint over the subject" to null
        m.lens == Lens.PROTECT && !m.hasProtect -> "Paint what must not change" to null
        else -> null
    }
}

/** Hold to see the original, or tap to keep it showing. */
@Composable
private fun Compare(on: Boolean, set: (Boolean) -> Unit) {
    val skin = LocalSkin.current
    val now by rememberUpdatedState(on)
    Box(
        Modifier.width(48.dp).height(48.dp).testTag("compare").semantics {
            contentDescription = "Compare with the original"; stateDescription = if (on) "showing the original" else "showing your edit"; role = Role.Switch
            onClick { set(!now); true }
        }.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown()
                val was = now
                val t = System.nanoTime()
                set(true)
                waitForUpOrCancellation()
                set(if ((System.nanoTime() - t) / 1_000_000 < 260) !was else false)
            }
        },
        contentAlignment = Alignment.Center,
    ) { Icon(Glyph.COMPARE, if (on) skin.accent else skin.ink, filled = on) }
}

@Composable
private fun PhotoCanvas(model: SceneModel, compare: Boolean, modifier: Modifier, onFinger: (Finger?) -> Unit) {
    val skin = LocalSkin.current
    val feel = LocalFeel.current
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var finger by remember { mutableStateOf<Offset?>(null) }
    var focusMark by remember { mutableStateOf<Offset?>(null) }
    val picture = if (compare) model.original else model.picture ?: model.original
    val aspect = model.original?.let { it.width / it.height.toFloat() } ?: (model.project.source.width / model.project.source.height.toFloat())

    fun fit(size: Size, z: Float, p: Offset): Rect {
        val w = minOf(size.width, size.height * aspect); val h = w / aspect
        val c = Offset(size.width / 2f, size.height / 2f) + p
        return Rect(c.x - w * z / 2f, c.y - h * z / 2f, c.x + w * z / 2f, c.y + h * z / 2f)
    }
    fun hold(size: Size, z: Float, p: Offset): Offset {
        val w = minOf(size.width, size.height * aspect); val h = w / aspect
        val mx = maxOf(0f, (w * z - size.width) / 2f + if (z > 1f) 24f else 0f); val my = maxOf(0f, (h * z - size.height) / 2f + if (z > 1f) 24f else 0f)
        return Offset(p.x.coerceIn(-mx, mx), p.y.coerceIn(-my, my))
    }

    val show by rememberUpdatedState(onFinger)
    Canvas(
        modifier.clipToBounds().testTag("photo").semantics { contentDescription = "Your picture. " + touchHelp(model) }
            .pointerInput(model, aspect) {
                val size = Size(this.size.width.toFloat(), this.size.height.toFloat())
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val lens = model.lens
                    val paint = paintOf(lens)
                    val shown = fit(size, zoom, pan)
                    fun uv(p: Offset) = Offset((p.x - shown.left) / shown.width, (p.y - shown.top) / shown.height)
                    val line = grabbed(model)?.let { both -> val v = uv(down.position).y; val g = model.bench.scene.ground; if (both == 2) abs(v - g.horizon) <= abs(v - g.foot) else both == 0 }
                    var from = uv(down.position)
                    var started = false
                    var fingers = false
                    var travelled = 0f
                    fun act(p: Offset, first: Boolean) {
                        val u = uv(p)
                        finger = p; show(Finger(u.x.coerceIn(0f, 1f), u.y.coerceIn(0f, 1f)))
                        when {
                            paint != null -> { model.dab(paint, if (first) u else from, u, zoom); from = u }
                            line != null -> model.moveLine(line, u.y.coerceIn(0.02f, 1f))
                            lens.touch == Touch.MOVE_LIGHT -> model.moveLight(u.x, u.y)
                            lens.touch == Touch.SET_FOCUS -> { model.focusAt(u.x, u.y); focusMark = u }
                        }
                    }
                    while (true) {
                        val e = awaitPointerEvent()
                        val on = e.changes.filter { it.pressed }
                        if (on.isEmpty()) break
                        if (on.size > 1 && !started) fingers = true
                        if (fingers) {
                            if (on.size > 1) {
                                val z = (zoom * e.calculateZoom()).coerceIn(1f, 8f)
                                val c = e.calculateCentroid(useCurrent = false) - Offset(size.width / 2f, size.height / 2f)
                                val k = z / zoom
                                pan = hold(size, z, (pan - c) * k + c + e.calculatePan())
                                zoom = z
                            }
                            e.changes.forEach { it.consume() }
                            continue
                        }
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        travelled += (c.position - c.previousPosition).getDistance()
                        // Wait a moment before acting, so a second finger can still turn this into a zoom.
                        if (!started && (travelled > viewConfiguration.touchSlop * 0.6f || c.uptimeMillis - down.uptimeMillis > 130) && !model.project.readOnly) { started = true; act(down.position, true) }
                        if (started && c.positionChanged()) act(c.position, false)
                        c.consume()
                    }
                    if (!started && !fingers && !model.project.readOnly) { act(down.position, true); started = true }
                    finger = null; show(null)
                    if (started) { feel.tick(true); if (paint != null) model.lift(paint) else if (line != null || lens.touch == Touch.MOVE_LIGHT || lens.touch == Touch.SET_FOCUS) model.settle("touch") }
                }
            },
    ) {
        val r = fit(size, zoom, pan)
        picture?.let { put(it, r) }
        if (compare) return@Canvas
        val s = model.bench.scene
        fun at(u: Float, v: Float) = Offset(r.left + u * r.width, r.top + v * r.height)
        model.overlay?.let { put(it, r) }
        when (model.lens) {
            Lens.LIGHT -> if (s.light.kind != LightKind.NONE) {
                val p = at(s.light.x, s.light.y); val m = 18.dp.toPx()
                val q = Offset(p.x.coerceIn(m, size.width - m), p.y.coerceIn(m, size.height - m))
                if (finger != null || q != p) brackets(skin, q, 15.dp.toPx(), finger != null)
            }
            Lens.FOCUS -> if (model.ring.id != "horizon") focusMark?.let { brackets(skin, at(it.x, it.y), 24.dp.toPx(), finger != null) }
            else -> Unit
        }
        grabbed(model)?.let { which ->
            if (which != 1) ground(skin, r, at(0f, s.ground.horizon).y, true)
            if (which != 0) ground(skin, r, at(0f, s.ground.foot).y, false)
        }
        if (paintOf(model.lens) != null) finger?.let { drawCircle(skin.ink, model.brushRadius * maxOf(r.width, r.height) / zoom, it, style = Stroke(1.2.dp.toPx())) }
    }
}

/** Which ground lines the finger moves right now: 0 horizon, 1 foot, 2 whichever is nearer, null neither. */
private fun grabbed(m: SceneModel): Int? = when {
    m.ring.id == "horizon" -> 0
    m.ring.id == "foot" -> 1
    m.lens == Lens.SHADOW -> 2
    else -> null
}

private fun touchHelp(m: SceneModel) = when (m.lens.touch) {
    Touch.MOVE_LIGHT -> "Drag to move the light, or use the across and down rings."
    Touch.SET_FOCUS -> "Tap where it should be sharp, or use the focus ring."
    Touch.PAINT_SUBJECT -> "Paint the subject."
    Touch.PAINT_PROTECT -> "Paint what must not change."
    Touch.MOVE_GROUND -> "Drag the horizon and foot lines, or use their rings."
    Touch.NONE -> ""
}

private fun DrawScope.put(b: ImageBitmap, r: Rect) = drawImage(
    b, IntOffset.Zero, IntSize(b.width, b.height), IntOffset(r.left.roundToInt(), r.top.roundToInt()), IntSize(r.width.roundToInt(), r.height.roundToInt()), filterQuality = FilterQuality.Medium,
)

/** Horizon: a line with a gap at the middle. Foot: a line with an upright tick, like a post on the ground. */
private fun DrawScope.ground(skin: Skin, r: Rect, y: Float, horizon: Boolean) {
    val l = maxOf(r.left, 0f); val e = minOf(r.right, size.width); val mid = (l + e) / 2f; val gap = 26.dp.toPx()
    fun bar(a: Offset, b: Offset) { drawLine(Color.Black.copy(alpha = 0.4f), a, b, 3.dp.toPx(), StrokeCap.Round); drawLine(skin.ink, a, b, 1.3.dp.toPx(), StrokeCap.Round) }
    if (horizon) { bar(Offset(l, y), Offset(mid - gap, y)); bar(Offset(mid + gap, y), Offset(e, y)) } else {
        bar(Offset(l, y), Offset(e, y)); bar(Offset(mid, y), Offset(mid, y - 12.dp.toPx()))
    }
}

/** Something to read or choose, over the lower part of the screen. No frame: it rises out of the ground colour. */
@Composable
fun BoxScope.Sheet(onClose: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val skin = LocalSkin.current
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).pointerInput(Unit) { detectTapGestures { onClose() } })
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, 0.17f to skin.ground.copy(alpha = 0.93f), 0.24f to skin.ground)).pointerInput(Unit) { detectTapGestures { } }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(start = 28.dp, end = 28.dp, top = 84.dp, bottom = 22.dp).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)), content = content)
    }
}

@Composable
private fun BoxScope.ExportSheet(model: SceneModel, state: Export) {
    val skin = LocalSkin.current
    val context = LocalContext.current
    Sheet({ if (state !is Export.Working) model.export = null }) {
        when (state) {
            Export.Choosing -> {
                val (w, h) = model.size
                Say("Export", size = 24, weight = FontWeight.Medium)
                Say("$w × $h", Modifier.padding(top = 4.dp), skin.soft, 16, engraved = true)
                if (w != model.project.source.width) Say("Half the size of your photo, which is over 25 megapixels.", Modifier.padding(top = 6.dp), skin.soft, 14)
                Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(26.dp)) {
                    for ((name, about) in listOf("PNG" to if (model.hasProtect) "protected pixels stay exact" else "every pixel kept", "JPEG" to "smaller file")) {
                        Tap("Save as $name, $about", { model.startExport(name == "PNG") }, Modifier.testTag("save-$name")) {
                            Column(Modifier.width(130.dp).padding(vertical = 8.dp)) { Say(name, color = skin.accent, size = 20, weight = FontWeight.Medium); Say(about, color = skin.soft, size = 13) }
                        }
                    }
                }
            }
            is Export.Working -> {
                Say("Saving", size = 24, weight = FontWeight.Medium)
                Say("${(state.progress * 100).roundToInt()}%", Modifier.padding(top = 4.dp), skin.soft, 16, engraved = true)
                Canvas(Modifier.fillMaxWidth().padding(top = 18.dp).height(2.dp)) {
                    drawLine(skin.faint, Offset(0f, 1f), Offset(size.width, 1f), 2.dp.toPx(), StrokeCap.Round)
                    drawLine(skin.accent, Offset(0f, 1f), Offset(size.width * state.progress, 1f), 2.dp.toPx(), StrokeCap.Round)
                }
                Do("stop", { model.stopExport() }, Modifier.padding(top = 14.dp).align(Alignment.End), size = 15)
            }
            is Export.Done -> {
                Say("Saved", Modifier.testTag("saved").semantics { liveRegion = LiveRegionMode.Polite }, size = 24, weight = FontWeight.Medium)
                Say("Pictures / Picture This", Modifier.padding(top = 4.dp), skin.soft, 15)
                val n = state.result.protectedPixels
                if (n != null) Say(if (state.result.equal == true) "%,d protected pixels checked in the saved file. All equal to your original.".format(n) else "%,d protected pixels. JPEG can shift them slightly.".format(n), Modifier.padding(top = 10.dp).testTag("proof"), size = 15)
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.End) {
                    Do("share", {
                        val i = Intent(Intent.ACTION_SEND).setType(if (state.result.name.endsWith("png")) "image/png" else "image/jpeg").putExtra(Intent.EXTRA_STREAM, state.result.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(Intent.createChooser(i, null))
                    }, size = 15)
                    Do("done", { model.export = null }, strong = true, size = 15)
                }
            }
            is Export.Failed -> {
                Say("Not exported", size = 24, weight = FontWeight.Medium)
                Say(state.message, Modifier.padding(top = 10.dp), size = 15)
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.End) { Do("close", { model.export = null }, size = 15); Do("try again", { model.export = Export.Choosing }, strong = true, size = 15) }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
