package com.asoc.picturethis.core

import java.security.MessageDigest
import kotlin.math.floor

/**
 * Turns a photo and a [Scene] into a picture. The original is only ever read.
 *
 * Blur is worked out once on [proxy], a reduced copy of the photo, and is laid over full-size rows where the picture
 * is out of focus. Everything else is worked out per full-size pixel, so any size can be rendered a few rows at a time.
 * The protected area is copied from the original last, after every other step.
 *
 * @param width size of the picture the rows come from
 * @param reach the largest blur radius, in blur-grid pixels, before a level is worked out at reduced size
 */
class Renderer(
    private val scene: Scene,
    private val width: Int,
    private val height: Int,
    private val proxy: Frame,
    private val subject: Mask?,
    private val protect: Mask?,
    private val reach: Float = 12f,
    private val cancel: Cancel? = null,
) {
    private val air = airColour()
    private val shade = Shade(scene, width, height, subject, air)
    private val grade = Grade(scene.glass, width, height)
    private val locked = protect?.bounds()
    private val copyOnly = scene.isUntouched
    private var behind: Plane? = null
    private var front: Plane? = null
    private var fill: Plane? = null
    private val radius = MAX_RADIUS * scene.optics.opening * maxOf(proxy.width, proxy.height)

    init { if (!copyOnly && scene.opticsActive) blur() }

    /** The picture's own colour around the horizon, which is what haze takes on. */
    private fun airColour(): FloatArray {
        val c = FloatArray(3)
        val mid = (scene.ground.horizon * proxy.height).toInt()
        val from = maxOf(0, mid - proxy.height / 7); val to = minOf(proxy.height, mid + 1)
        var n = 0
        for (y in from until maxOf(from + 1, to)) for (x in 0 until proxy.width step 5) {
            val p = proxy.argb[y * proxy.width + x]
            c[0] += Color.linear(p shr 16); c[1] += Color.linear(p shr 8); c[2] += Color.linear(p); n++
        }
        for (i in 0..2) c[i] /= n
        return c
    }

    /** Signed blur radius in proxy pixels. Positive is nearer than the focus. */
    private fun circle(near: Float) = radius * (near - scene.optics.focus)

    private fun blur() {
        val w = proxy.width; val h = proxy.height
        val shader = Shade(scene, w, h, subject, air)
        val lit = FloatArray(w * h * 3)
        val coc = FloatArray(w * h)
        val boost = scene.optics.sparkle
        val far = FloatArray(h) { Float.MAX_VALUE }; val close = FloatArray(h) { -Float.MAX_VALUE }
        Parallel.rows(h, cancel) { from, to ->
            val r = FloatArray(w); val g = FloatArray(w); val b = FloatArray(w); val n = FloatArray(w); val s = FloatArray(w); val k = FloatArray(w)
            for (y in from until to) {
                for (x in 0 until w) {
                    val p = proxy.argb[y * w + x]
                    r[x] = Color.linear(p shr 16); g[x] = Color.linear(p shr 8); b[x] = Color.linear(p)
                    // A photo clips bright lamps to white. Give them some of their brightness back so they form discs.
                    val e = smooth(0.4f, 1f, maxOf(r[x], maxOf(g[x], b[x])))
                    k[x] = 1f + boost * 14f * e * e
                }
                shader.row(y, r, g, b, n, s)
                for (x in 0 until w) {
                    val i = y * w + x
                    val c = circle(n[x])
                    coc[i] = c
                    if (c < far[y]) far[y] = c
                    if (c > close[y]) close[y] = c
                    lit[i * 3] = r[x] * k[x]; lit[i * 3 + 1] = g[x] * k[x]; lit[i * 3 + 2] = b[x] * k[x]
                }
            }
        }
        val farMax = -(far.minOrNull() ?: 0f)
        val closeMax = close.maxOrNull() ?: 0f
        val outline = Aperture.outline(scene.optics.shape, scene.optics.turn, scene.optics.stretch)
        if (farMax > SHARP) behind = layers(lit, coc, FloatArray(h) { -close[it] }, FloatArray(h) { -far[it] }, -1f, farMax, outline)
        if (closeMax > SHARP) {
            front = layers(lit, coc, far, close, 1f, closeMax, outline)
            fill = fill(lit, coc, closeMax)
        }
        behind?.let { p ->
            Parallel.rows(p.height, cancel) { from, to ->
                for (i in from * p.width until to * p.width) {
                    val a = p.v[i * 4 + 3]
                    if (a > 1e-3f) { p.v[i * 4] /= a; p.v[i * 4 + 1] /= a; p.v[i * 4 + 2] /= a; p.v[i * 4 + 3] = minOf(1f, a * 8f) }
                    else p.v[i * 4 + 3] = 0f
                }
            }
        }
    }

    /**
     * Splits one side of the focus into bands of similar blur, blurs each with its own opening and adds them up.
     * A pixel is shared between its two nearest bands so that the bands never show. [low] and [high] hold the range of
     * blur on each row, so a band only spends time and memory on the rows it can touch.
     */
    private fun layers(lit: FloatArray, coc: FloatArray, low: FloatArray, high: FloatArray, sign: Float, max: Float, outline: FloatArray): Plane {
        val w = proxy.width; val h = proxy.height
        val radii = (if (reach < 8f) QUICK_BANDS else BANDS).map { it * max }.filter { it >= FIRST }.ifEmpty { listOf(maxOf(FIRST, max)) }
        val sum = Plane(w, h)
        for (k in radii.indices) {
            cancel?.check()
            val rk = radii[k]
            val below = if (k == 0) SHARP else radii[k - 1]
            val above = radii.getOrNull(k + 1)
            fun weight(c: Float): Float = when {
                c <= below -> 0f
                c <= rk -> (c - below) / (rk - below)
                above == null -> 1f
                c >= above -> 0f
                else -> 1f - (c - rk) / (above - rk)
            }
            val f = maxOf(1, kotlin.math.ceil(rk / reach).toInt())
            val used = (0 until h).filter { high[it] > below && (above == null || low[it] < above) }
            if (used.isEmpty()) continue
            val spans = Aperture.spans(outline, rk / f)
            val sw = (w + f - 1) / f; val sh = (h + f - 1) / f
            val top = maxOf(0, used.first() / f - spans.reach); val bottom = minOf(sh, used.last() / f + 1 + spans.reach)
            val band = Plane(sw, bottom - top)
            Parallel.rows(bottom - top, cancel) { from, to ->
                for (row in from until to) for (x in 0 until sw) {
                    val y = row + top
                    var r = 0f; var g = 0f; var b = 0f; var a = 0f; var n = 0
                    for (j in y * f until minOf(h, (y + 1) * f)) for (i in x * f until minOf(w, (x + 1) * f)) {
                        val p = j * w + i
                        n++
                        val q = weight(coc[p] * sign)
                        if (q > 0f) { r += lit[p * 3] * q; g += lit[p * 3 + 1] * q; b += lit[p * 3 + 2] * q; a += q }
                    }
                    if (a > 0f) {
                        val o = (row * sw + x) * 4
                        band.v[o] = r / n; band.v[o + 1] = g / n; band.v[o + 2] = b / n; band.v[o + 3] = a / n
                    }
                }
            }
            add(sum, Blur.apply(band, spans, cancel), f, top)
        }
        return sum
    }

    /** What stands behind a blurred foreground, guessed from around its edge. */
    private fun fill(lit: FloatArray, coc: FloatArray, max: Float): Plane {
        val w = proxy.width; val h = proxy.height
        val f = maxOf(1, kotlin.math.ceil(max / 8f).toInt())
        val sw = (w + f - 1) / f; val sh = (h + f - 1) / f
        val p = Plane(sw, sh)
        Parallel.rows(sh, cancel) { from, to ->
            for (y in from until to) for (x in 0 until sw) {
                val o = (y * sw + x) * 4
                var n = 0
                for (j in y * f until minOf(h, (y + 1) * f)) for (i in x * f until minOf(w, (x + 1) * f)) {
                    n++
                    val s = j * w + i
                    if (coc[s] > SHARP) continue
                    p.v[o] += lit[s * 3]; p.v[o + 1] += lit[s * 3 + 1]; p.v[o + 2] += lit[s * 3 + 2]; p.v[o + 3] += 1f
                }
                for (c in 0..3) p.v[o + c] /= n
            }
        }
        val round = Aperture.outline(ApertureShape.ROUND, 0f, 0f)
        val done = Blur.apply(p, Aperture.spans(round, maxOf(1.5f, max / f)), cancel)
        for (i in 0 until sw * sh) {
            val a = done.v[i * 4 + 3]
            if (a > 1e-3f) { for (c in 0..2) done.v[i * 4 + c] /= a; done.v[i * 4 + 3] = minOf(1f, a * 6f) } else done.v[i * 4 + 3] = 0f
        }
        return done
    }

    /** Adds [band], whose first row is row [top] of the reduced grid, to the full sum. */
    private fun add(sum: Plane, band: Plane, f: Int, top: Int) {
        if (f == 1) {
            Parallel.rows(band.height, cancel) { from, to ->
                val shift = top * sum.width * 4
                for (i in from * sum.width * 4 until to * sum.width * 4) sum.v[i + shift] += band.v[i]
            }
            return
        }
        val first = maxOf(0, (top - 1) * f); val last = minOf(sum.height, (top + band.height + 1) * f)
        Parallel.rows(last - first, cancel) { from, to ->
            val s = FloatArray(4)
            for (y in from + first until to + first) for (x in 0 until sum.width) {
                band.sample((x + 0.5f) / f - 0.5f, (y + 0.5f) / f - 0.5f - top, s)
                val o = (y * sum.width + x) * 4
                for (c in 0..3) sum.v[o + c] += s[c]
            }
        }
    }

    private fun Plane.pick(x: Int, y: Int, out: FloatArray) {
        val i = (y * width + x) * 4
        out[0] = v[i]; out[1] = v[i + 1]; out[2] = v[i + 2]; out[3] = v[i + 3]
    }

    private fun Plane.sample(fx: Float, fy: Float, out: FloatArray) {
        val x0 = floor(fx).toInt(); val y0 = floor(fy).toInt()
        val ax = fx - x0; val ay = fy - y0
        val xa = x0.coerceIn(0, width - 1) * 4; val xb = (x0 + 1).coerceIn(0, width - 1) * 4
        val ya = y0.coerceIn(0, height - 1) * width * 4; val yb = (y0 + 1).coerceIn(0, height - 1) * width * 4
        for (c in 0..3) out[c] = mix(mix(v[ya + xa + c], v[ya + xb + c], ax), mix(v[yb + xa + c], v[yb + xb + c], ax), ay)
    }

    /** Renders rows [y] until [y] + [rows]. [src] holds those rows of the original; [out] may be the same array. */
    fun render(y: Int, rows: Int, src: IntArray, out: IntArray) {
        if (copyOnly) {
            if (src !== out) System.arraycopy(src, 0, out, 0, rows * width)
            return
        }
        val optics = scene.opticsActive && (behind != null || front != null)
        val same = proxy.width == width && proxy.height == height
        val kx = proxy.width / width.toFloat(); val ky = proxy.height / height.toFloat()
        Parallel.rows(rows, cancel, 4) { from, to ->
            val r = FloatArray(width); val g = FloatArray(width); val b = FloatArray(width)
            val near = if (optics) FloatArray(width) else null
            val sub = FloatArray(width)
            val s = FloatArray(4)
            val keep = IntArray(width)
            for (row in from until to) {
                val at = row * width
                val yy = y + row
                System.arraycopy(src, at, keep, 0, width)
                for (x in 0 until width) {
                    val p = keep[x]
                    r[x] = Color.linear(p shr 16); g[x] = Color.linear(p shr 8); b[x] = Color.linear(p)
                }
                shade.row(yy, r, g, b, near, sub)
                if (optics) {
                    val fy = (yy + 0.5f) * ky - 0.5f
                    for (x in 0 until width) {
                        val fx = (x + 0.5f) * kx - 0.5f
                        val c = circle(near!![x])
                        var cr = r[x]; var cg = g[x]; var cb = b[x]
                        if (c < -SHARP) behind?.let {
                            if (same) it.pick(x, yy, s) else it.sample(fx, fy, s)
                            val t = smooth(SHARP, 1.6f, -c) * s[3]
                            cr = mix(cr, s[0], t); cg = mix(cg, s[1], t); cb = mix(cb, s[2], t)
                        }
                        if (c > SHARP) fill?.let {
                            it.sample((x + 0.5f) * it.width / width - 0.5f, (yy + 0.5f) * it.height / height - 0.5f, s)
                            val t = smooth(SHARP, 3f, c) * s[3]
                            cr = mix(cr, s[0], t); cg = mix(cg, s[1], t); cb = mix(cb, s[2], t)
                        }
                        front?.let {
                            if (same) it.pick(x, yy, s) else it.sample(fx, fy, s)
                            if (s[3] > 1e-3f) {
                                val a = minOf(1f, s[3]); val n = a / s[3]
                                cr = cr * (1f - a) + s[0] * n; cg = cg * (1f - a) + s[1] * n; cb = cb * (1f - a) + s[2] * n
                            }
                        }
                        r[x] = cr; g[x] = cg; b[x] = cb
                    }
                }
                grade.row(yy, r, g, b, out, at)
                protect?.let { protectRow(it, yy, keep, out, at) }
            }
        }
    }

    /** Exact inside the painted area; blended only outside it. */
    private fun protectRow(m: Mask, y: Int, original: IntArray, out: IntArray, at: Int) {
        val area = locked ?: return
        val my = (y.toLong() * m.height / height).toInt()
        val v = (y + 0.5f) / height
        if (!area.row(v)) return
        for (x in area.from(width) until area.to(width)) {
            if (m.at((x.toLong() * m.width / width).toInt(), my) == 255) { out[at + x] = original[x] or OPAQUE; continue }
            val a = m.sample((x + 0.5f) / width, v)
            if (a <= 0f) continue
            val p = original[x]; val q = out[at + x]
            out[at + x] = Color.argb(
                blend((p shr 16) and 255, (q shr 16) and 255, a), blend((p shr 8) and 255, (q shr 8) and 255, a), blend(p and 255, q and 255, a),
            )
        }
    }

    private fun blend(a: Int, b: Int, t: Float) = (b + (a - b) * t + 0.5f).toInt()

    /** The share of the protected area that a cast shadow would cross, 0..1. */
    fun shadowConflict(): Float {
        val m = protect ?: return 0f
        if (!scene.shadowActive) return 0f
        var locked = 0; var hit = 0
        val step = maxOf(1, maxOf(m.width, m.height) / 200)
        for (y in 0 until m.height step step) for (x in 0 until m.width step step) {
            if (m.at(x, y) != 255) continue
            locked++
            if (shade.shadowAt((x + 0.5f) / m.width, (y + 0.5f) / m.height) * scene.shadow.strength > 0.12f) hit++
        }
        return if (locked == 0) 0f else hit / locked.toFloat()
    }

    companion object {
        private const val OPAQUE = 255 shl 24
        /** Blur below this many proxy pixels counts as in focus. */
        private const val SHARP = 0.5f
        private const val FIRST = 1.2f
        /** Full opening, on the furthest point from the focus, as a share of the long side. */
        const val MAX_RADIUS = 0.034f
        private val QUICK_BANDS = floatArrayOf(0.12f, 0.36f, 0.66f, 1f)
        private val BANDS = floatArrayOf(0.05f, 0.1f, 0.18f, 0.29f, 0.43f, 0.6f, 0.79f, 1f)

        fun render(source: Frame, scene: Scene, subject: Mask? = null, protect: Mask? = null, reach: Float = 12f, cancel: Cancel? = null): Frame {
            val out = Frame(source.width, source.height)
            Renderer(scene, source.width, source.height, source, subject, protect, reach, cancel).render(0, source.height, source.argb, out.argb)
            return out
        }

    }
}

/** A fingerprint of every protected pixel, in order. Equal fingerprints mean equal pixels. */
class ProtectedDigest(private val mask: Mask, private val width: Int, private val height: Int) {
    private val sha = MessageDigest.getInstance("SHA-256")
    private var buffer = ByteArray(width * 3)
    var count = 0L
        private set

    fun add(y: Int, rows: Int, argb: IntArray) {
        for (row in 0 until rows) {
            val my = ((y + row).toLong() * mask.height / height).toInt()
            var n = 0
            for (x in 0 until width) {
                if (mask.at((x.toLong() * mask.width / width).toInt(), my) != 255) continue
                val p = argb[row * width + x]
                buffer[n++] = (p shr 16).toByte(); buffer[n++] = (p shr 8).toByte(); buffer[n++] = p.toByte()
                count++
            }
            sha.update(buffer, 0, n)
        }
    }

    fun finish(): String = sha.digest().joinToString("") { "%02x".format(it) }
}
