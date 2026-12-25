package com.asoc.picturethis

import android.content.Context
import android.graphics.ImageDecoder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.asoc.picturethis.core.Bench
import com.asoc.picturethis.core.Cancel
import com.asoc.picturethis.core.Edit
import com.asoc.picturethis.core.Frame
import com.asoc.picturethis.core.FrameSource
import com.asoc.picturethis.core.Lens
import com.asoc.picturethis.core.LightKind
import com.asoc.picturethis.core.Mask
import com.asoc.picturethis.core.Project
import com.asoc.picturethis.core.ProjectStore
import com.asoc.picturethis.core.RenderCancelled
import com.asoc.picturethis.core.Renderer
import com.asoc.picturethis.core.Scene
import com.asoc.picturethis.core.reduced
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class Paint { SUBJECT, PROTECT }

sealed interface Export {
    data object Choosing : Export
    data class Working(val progress: Float) : Export
    data class Done(val result: Pictures.Result) : Export
    data class Failed(val message: String) : Export
}

/** One open project: its picture, its settings, and the work of drawing it. */
class SceneModel(private val context: Context, private val store: ProjectStore, project: Project, private val scope: CoroutineScope, private val saved: () -> Unit) {
    var project by mutableStateOf(project)
        private set
    /** What the controls show right now. During a drag it runs ahead of the saved history. */
    var bench by mutableStateOf(Bench(project.history.scene))
        private set
    var lens by mutableStateOf(Lens.LIGHT)
        private set
    private val rings = HashMap<Lens, String>()
    var ring by mutableStateOf(Lens.LIGHT.rings.first())
        private set
    var erasing by mutableStateOf(false)

    /** The edited picture, the original at the same size, and the painted areas. */
    var picture by mutableStateOf<ImageBitmap?>(null)
        private set
    var original by mutableStateOf<ImageBitmap?>(null)
        private set
    var overlay by mutableStateOf<ImageBitmap?>(null)
        private set
    var failed by mutableStateOf<String?>(null)
        private set
    var hasSubject by mutableStateOf(false)
        private set
    var hasProtect by mutableStateOf(false)
        private set
    /** Share of the protected area the shadow runs into. */
    var conflict by mutableStateOf(0f)
        private set
    var export by mutableStateOf<Export?>(null)

    val canUndo get() = project.history.canUndo && !project.readOnly
    val canRedo get() = project.history.canRedo && !project.readOnly

    private class Sources(val full: Frame, val quick: Frame, val guide: Frame)
    private var sources: Sources? = null
    @Volatile private var subject: Mask? = null
    @Volatile private var protect: Mask? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val strokes = Channel<Stroke>(Channel.UNLIMITED)
    private val saving = Mutex()
    @Volatile private var busy: Cancel? = null
    @Volatile private var touching = false
    @Volatile private var stale = false
    @Volatile private var quickSide = 520
    private var exporting: Cancel? = null
    private var jobs: List<Job> = emptyList()

    init {
        jobs = listOf(
            scope.launch { load() },
            scope.launch(Dispatchers.Default) { for (s in strokes) paint(s) },
        )
    }

    private suspend fun load() = withContext(Dispatchers.Default) {
        try {
            if (!store.originalIntact(project)) { failed = "The original of this project has changed or is missing, so it can't be edited safely."; return@withContext }
            val b = Pictures.decode(ImageDecoder.createSource(store.original(project)), Mask.LONG_SIDE)
            val rows = Pictures.Rows(b)
            val (gw, gh) = Mask.gridFor(project.source.width, project.source.height)
            val fine = rows.reduced(maxOf(gw, gh))
            b.recycle()
            // The guide has to match the mask cell for cell.
            val guide = if (fine.width == gw && fine.height == gh) fine else Pictures.bitmap(fine).let { f ->
                val s = android.graphics.Bitmap.createScaledBitmap(f, gw, gh, true)
                Frame(gw, gh).also { s.getPixels(it.argb, 0, gw, 0, 0, gw, gh) }
            }
            val full = FrameSource(guide).reduced(FULL)
            sources = Sources(full, FrameSource(full).reduced(quickSide), guide)
            original = Pictures.bitmap(full).asImageBitmap()
            readMasks()
            wake.trySend(Unit)
        } catch (e: Exception) {
            failed = "This picture could not be opened: ${e.message ?: "unknown reason"}."
            return@withContext
        } catch (e: OutOfMemoryError) {
            failed = "There is not enough free memory to open this picture."
            return@withContext
        }
        drawLoop()
    }

    private suspend fun drawLoop() {
        for (x in wake) {
            stale = false
            val s = sources ?: continue
            // A quick version at once, then the fine one when the finger is up and nothing newer is waiting.
            run {
                val t = System.nanoTime()
                if (s.quick.maxSide != quickSide) sources = Sources(s.full, FrameSource(s.full).reduced(quickSide), s.guide)
                val small = maxOf(s.quick.maxSide, 1) < s.full.maxSide
                if (small || touching) draw(sources!!.quick, 6f, null)
                // Keep up with the finger: give up detail before giving up speed.
                val ms = (System.nanoTime() - t) / 1_000_000
                if (BuildConfig.DEBUG) android.util.Log.i("PT", "quick $ms ms at ${sources!!.quick.maxSide} px")
                if (small) quickSide = when { ms > 75 -> maxOf(260, quickSide - 60); ms < 28 -> minOf(640, quickSide + 40); else -> quickSide }
            }
            if (!touching) {
                delay(60)
                if (stale) continue
                val t = System.nanoTime()
                val c = Cancel(); busy = c
                draw(s.full, 12f, c)
                busy = null
                if (BuildConfig.DEBUG) android.util.Log.i("PT", "fine ${(System.nanoTime() - t) / 1_000_000} ms, quick at $quickSide px")
                if (!c.stopped) { refreshOverlay(); scope.launch(Dispatchers.IO) { saving.withLock { try { saveThumb(); saved() } catch (_: Exception) { } } } }
            }
        }
    }

    private val Frame.maxSide get() = maxOf(width, height)

    private fun draw(frame: Frame, reach: Float, cancel: Cancel?) {
        val scene = bench.scene
        val out = Frame(frame.width, frame.height)
        try {
            val r = Renderer(scene.copy(subjectMask = if (subject == null) null else "s"), frame.width, frame.height, frame, subject, protect, reach, cancel)
            r.render(0, frame.height, frame.argb, out.argb)
            if (cancel != null) conflict = r.shadowConflict()
            picture = Pictures.bitmap(out).asImageBitmap()
        } catch (_: RenderCancelled) {
        }
    }

    private fun redraw() { stale = true; busy?.stop(); wake.trySend(Unit) }

    // Rings

    fun choose(next: Lens) {
        rings[lens] = ring.id
        lens = next
        ring = next.rings.firstOrNull { it.id == rings[next] } ?: next.rings.first()
        scope.launch(Dispatchers.Default) { refreshOverlay() }
    }

    fun chooseRing(id: String) { ring = lens.rings.first { it.id == id } }

    fun turn(click: Int) {
        if (project.readOnly) return
        touching = true
        change(ring.set(bench, click))
    }

    fun change(next: Bench) {
        if (project.readOnly) return
        bench = next.copy(scene = next.scene.sane())
        redraw()
    }

    fun settle(label: String = ring.id) {
        touching = false
        val h = project.history
        val next = h.commit(Edit(h.revision, bench.scene, label))
        if (next !== h) keep(project.copy(history = next))
        redraw()
    }

    // Touching the picture

    fun moveLight(u: Float, v: Float) {
        touching = true
        val l = bench.scene.light
        change(bench.copy(scene = bench.scene.copy(light = l.copy(kind = if (l.kind == LightKind.NONE) LightKind.MOON else l.kind, x = u, y = v))))
    }

    fun focusAt(u: Float, v: Float) {
        touching = true
        val g = bench.scene.ground
        val onSubject = (subject?.sample(u.coerceIn(0f, 1f), v.coerceIn(0f, 1f)) ?: 0f) > 0.5f
        val flat = g.depth == com.asoc.picturethis.core.DepthShape.BACKDROP
        val y = if (onSubject) g.foot else v
        val near = if (flat && !onSubject) 0f else ((y - g.horizon) / (1f - g.horizon)).coerceIn(if (flat) 0.05f else 0f, 1f)
        change(bench.copy(scene = bench.scene.copy(optics = bench.scene.optics.copy(focus = near))))
    }

    fun moveLine(horizon: Boolean, v: Float) {
        touching = true
        val g = bench.scene.ground
        change(bench.copy(scene = bench.scene.copy(ground = if (horizon) g.copy(horizon = v) else g.copy(foot = v))))
    }

    // Painting

    private sealed interface Stroke {
        class Dab(val kind: Paint, val from: Offset, val to: Offset, val radius: Float, val hold: Float, val erase: Boolean) : Stroke
        class Lift(val kind: Paint) : Stroke
        class Clear(val kind: Paint) : Stroke
    }

    /** Brush radius as a share of the picture's long side. */
    val brushRadius get() = 0.004f + 0.11f * bench.tools.brush * bench.tools.brush + 0.02f * bench.tools.brush

    fun dab(kind: Paint, from: Offset, to: Offset, zoom: Float) {
        if (project.readOnly) return
        touching = true
        if (kind == Paint.SUBJECT) hasSubject = true else hasProtect = true
        // Painting shows at once: do not wait for a fine drawing that is out of date anyway.
        stale = true; busy?.stop()
        // Zooming in makes the brush finer on the picture, the same size under the finger.
        waitingStrokes.incrementAndGet()
        strokes.trySend(Stroke.Dab(kind, from, to, brushRadius / zoom, if (kind == Paint.SUBJECT) bench.tools.hold else 0f, erasing))
    }

    fun lift(kind: Paint) { strokes.trySend(Stroke.Lift(kind)) }

    fun clear(kind: Paint) { if (!project.readOnly) strokes.trySend(Stroke.Clear(kind)) }

    private var fresh: Mask? = null
    private val waitingStrokes = java.util.concurrent.atomic.AtomicInteger()

    private suspend fun paint(s: Stroke) {
        val guide = sources?.guide ?: return
        when (s) {
            is Stroke.Dab -> {
                val m = fresh ?: ((if (s.kind == Paint.SUBJECT) subject else protect)?.copy() ?: Mask(guide.width, guide.height)).also {
                    fresh = it
                    if (s.kind == Paint.SUBJECT) subject = it else protect = it
                }
                val w = m.width; val h = m.height
                m.stroke(s.from.x * w, s.from.y * h, s.to.x * w, s.to.y * h, s.radius * maxOf(w, h), s.erase, guide, s.hold)
                if (waitingStrokes.decrementAndGet() <= 0) { refreshOverlay(); wake.trySend(Unit) }
            }
            is Stroke.Lift -> {
                val m = fresh
                fresh = null
                touching = false
                if (m == null) { redraw(); return }
                storeMask(s.kind, if (m.isEmpty) null else m)
            }
            is Stroke.Clear -> { fresh = null; touching = false; storeMask(s.kind, null) }
        }
    }

    private suspend fun storeMask(kind: Paint, m: Mask?) {
        if (kind == Paint.SUBJECT) subject = m else protect = m
        try {
            val id = m?.let { withContext(Dispatchers.IO) { store.saveMask(project.id, it) } }
            withContext(Dispatchers.Main) {
                val scene = bench.scene.let { if (kind == Paint.SUBJECT) it.copy(subjectMask = id) else it.copy(protectMask = id) }
                bench = bench.copy(scene = scene)
                hasSubject = subject != null; hasProtect = protect != null
                settle("paint")
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) { notice = "Could not save the painted area: ${e.message}" }
        }
        refreshOverlay()
    }

    /** A line for the person that is not tied to a control. */
    var notice by mutableStateOf<String?>(null)

    private fun readMasks() {
        val s = project.history.scene
        fun read(id: String?) = id?.let { try { store.loadMask(project.id, it) } catch (_: Exception) { null } }
        subject = read(s.subjectMask); protect = read(s.protectMask)
        hasSubject = subject != null; hasProtect = protect != null
        if (protect == null && s.protectMask != null) notice = "The protected area could not be read. Paint it again before exporting."
    }

    /** Painted areas as a texture, so they do not depend on colour alone. */
    private fun refreshOverlay() {
        val lock = lens == Lens.PROTECT
        val m = when (lens) { Lens.PROTECT -> protect; Lens.SUBJECT, Lens.SHADOW -> subject; else -> null }
        if (m == null || (lens == Lens.SHADOW)) { overlay = null; return }
        val f = if (maxOf(m.width, m.height) > 900) 2 else 1
        val w = maxOf(1, m.width / f); val h = maxOf(1, m.height / f)
        val pitch = maxOf(6, maxOf(w, h) / 75)
        val px = IntArray(w * h)
        val rgb = if (lock) 0x9BE8A4 else 0xFFFFFF
        for (y in 0 until h) for (x in 0 until w) {
            val a = m.at(minOf(x * f, m.width - 1), minOf(y * f, m.height - 1))
            if (a == 0) continue
            val line = (if (lock) x - y + h else x + y) % pitch < maxOf(1, pitch / 4)
            px[y * w + x] = ((if (line) a * 190 else a * 46) / 255 shl 24) or rgb
        }
        overlay = android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    // History

    fun undo() = go(project.history.undo())
    fun redo() = go(project.history.redo())

    private fun go(h: com.asoc.picturethis.core.History) {
        if (h === project.history || project.readOnly) return
        touching = false
        val masks = h.scene.subjectMask != project.history.scene.subjectMask || h.scene.protectMask != project.history.scene.protectMask
        bench = bench.copy(scene = h.scene)
        keep(project.copy(history = h))
        scope.launch(Dispatchers.Default) { if (masks) readMasks(); refreshOverlay(); redraw() }
    }

    private fun keep(p: Project) {
        project = p
        scope.launch(Dispatchers.IO) {
            saving.withLock {
                try {
                    // Only the newest state is worth writing.
                    if (p.history.revision == project.history.revision) store.save(p)
                    saved()
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) { notice = "Not saved: ${e.message ?: "storage problem"}. Free some space and try again." }
                }
            }
        }
    }

    private fun saveThumb() {
        if (project.history.revision == 0 && project.history.past.isEmpty() && thumbed) return
        thumbed = true
        val p = picture ?: return
        val b = Pictures.bitmap(FrameSource(Frame(p.width, p.height).also { f -> p.readPixels(f.argb) }).reduced(480))
        store.saveThumb(project.id, Pictures.jpeg(b, 86))
    }

    private var thumbed = false

    suspend fun flush() = withContext(NonCancellable) { saving.withLock { } }

    // Export

    val size get() = Pictures.workingSize(project.source.width, project.source.height)

    fun startExport(png: Boolean) {
        val c = Cancel(); exporting = c
        export = Export.Working(0f)
        val scene = bench.scene; val s = subject; val p = protect
        scope.launch(Dispatchers.Default) {
            export = try {
                if (scene.protectMask != null && p == null) throw java.io.IOException("the protected area could not be read")
                if (!store.originalIntact(project)) throw java.io.IOException("the original has changed")
                Export.Done(Pictures.export(context, store.original(project), scene.copy(subjectMask = if (s == null) null else "s"), s, p, png, c) { v -> if (export is Export.Working) export = Export.Working(v) })
            } catch (_: RenderCancelled) {
                Export.Choosing
            } catch (_: OutOfMemoryError) {
                Export.Failed("Not enough free memory. Close other apps and try again.")
            } catch (e: Exception) {
                Export.Failed("Not saved: ${e.message ?: "unknown reason"}.")
            }
        }
    }

    fun stopExport() { exporting?.stop() }

    fun close() {
        busy?.stop(); exporting?.stop()
        jobs.forEach { it.cancel() }
        strokes.close(); wake.close()
    }

    private companion object { const val FULL = 1280 }
}
