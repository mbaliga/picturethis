package com.asoc.picturethis.testdata

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A drawn scene used by tests and store pictures: a boardwalk at dusk, a cat, a post, and lamps across the water.
 * Everything is computed, nothing is photographed.
 */
object SyntheticPhoto {
    const val HORIZON = 0.46f
    const val FOOT = 0.80f

    /** Portrait picture, 0xAARRGGBB. */
    fun draw(width: Int, height: Int): IntArray {
        val out = IntArray(width * height)
        for (y in 0 until height) for (x in 0 until width) out[y * width + x] = pixel((x + 0.5f) / width, (y + 0.5f) / height, 1f / height)
        return out
    }

    /** Coverage of the cat, 0..1. Units: x and y both in picture heights from the middle of the bottom of the cat. */
    fun cat(u: Float, v: Float, soft: Float = 0.002f): Float {
        val x = (u - 0.60f) * 0.75f
        val y = v - FOOT
        var d = ellipse(x, y + 0.065f, 0.058f, 0.072f)                    // body
        d = min(d, ellipse(x + 0.004f, y + 0.012f, 0.070f, 0.018f))        // haunches
        d = min(d, ellipse(x + 0.012f, y + 0.115f, 0.034f, 0.060f))        // chest
        d = min(d, ellipse(x + 0.018f, y + 0.182f, 0.036f, 0.031f))        // head
        d = min(d, tri(x, y, -0.053f, -0.195f, -0.050f, -0.240f, -0.022f, -0.208f))
        d = min(d, tri(x, y, -0.014f, -0.208f, 0.016f, -0.240f, 0.018f, -0.192f))
        val t = ((x - 0.05f) / 0.085f).coerceIn(0f, 1f)
        val ty = -0.008f - 0.055f * t * t
        d = min(d, sqrt((x - 0.05f - 0.085f * t).pow(2) + (y - ty).pow(2)) - 0.0085f)
        return ((soft - d) / (2 * soft)).coerceIn(0f, 1f)
    }

    private fun ellipse(x: Float, y: Float, a: Float, b: Float): Float {
        val k = sqrt((x / a) * (x / a) + (y / b) * (y / b))
        return (k - 1f) * min(a, b)
    }

    private fun tri(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float): Float {
        fun edge(x0: Float, y0: Float, x1: Float, y1: Float): Float {
            val l = sqrt((x1 - x0).pow(2) + (y1 - y0).pow(2))
            return ((px - x0) * (y1 - y0) - (py - y0) * (x1 - x0)) / l
        }
        val a = edge(ax, ay, bx, by); val b = edge(bx, by, cx, cy); val c = edge(cx, cy, ax, ay)
        // Points are given clockwise on screen, so all three are negative inside.
        return max(a, max(b, c))
    }

    private fun hash(x: Int, y: Int): Float {
        var n = x * 374761393 + y * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        return ((n xor (n ushr 16)) ushr 8) / 16777216f
    }

    private fun noise(x: Float, y: Float): Float {
        val xi = floor(x).toInt(); val yi = floor(y).toInt(); val fx = x - xi; val fy = y - yi
        val sx = fx * fx * (3 - 2 * fx); val sy = fy * fy * (3 - 2 * fy)
        fun l(a: Float, b: Float, t: Float) = a + (b - a) * t
        return l(l(hash(xi, yi), hash(xi + 1, yi), sx), l(hash(xi, yi + 1), hash(xi + 1, yi + 1), sx), sy)
    }

    private fun step(a: Float, b: Float, v: Float): Float { val t = ((v - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    private fun pixel(u: Float, v: Float, px: Float): Int {
        val c = FloatArray(3)
        fun set(r: Float, g: Float, b: Float, a: Float = 1f) { c[0] += (r - c[0]) * a; c[1] += (g - c[1]) * a; c[2] += (b - c[2]) * a }
        val x = (u - 0.5f) * 0.75f
        // sky
        val s = (v / HORIZON).coerceIn(0f, 1f)
        set(0.10f + 0.62f * s * s, 0.14f + 0.27f * s * s, 0.30f + 0.10f * s)
        val cloud = noise(u * 5f + 3f, v * 26f) * 0.6f + noise(u * 13f, v * 60f) * 0.4f
        set(0.86f, 0.46f, 0.38f, step(0.52f, 0.8f, cloud) * step(0.12f, 0.4f, v) * 0.45f)
        // far shore
        val ridge = HORIZON - 0.035f - 0.05f * noise(u * 3.4f + 1f, 2f) - 0.014f * noise(u * 14f, 5f)
        set(0.20f, 0.17f, 0.27f, step(ridge - px, ridge + px, v))
        // water
        if (v > HORIZON) {
            val d = v - HORIZON
            val w = 0.5f + 0.5f * sin(140f * d.pow(0.55f) * 6f + 6f * noise(u * 7f, d * 90f))
            set(0.34f, 0.26f, 0.36f); set(0.66f, 0.41f, 0.36f, w * 0.4f * (1f - step(0f, 0.2f, d)))
        }
        // lamps across the water, and their reflections
        for (i in 0 until 15) {
            val lx = -0.38f + 0.0545f * i + 0.012f * (hash(i, 1) - 0.5f)
            val ly = HORIZON - 0.012f - 0.028f * hash(i, 2)
            val r = 0.0026f + 0.0022f * hash(i, 3)
            val d = sqrt((x - lx).pow(2) + (v - ly).pow(2))
            val warm = hash(i, 4)
            set(1f, 0.82f - 0.2f * warm, 0.55f - 0.25f * warm, 0.5f * exp(-(d / (r * 3.2f)).pow(2)))
            set(1f, 0.99f, 0.95f, step(r + px, r - px, d))
            if (v > HORIZON) {
                val k = exp(-((x - lx) / (0.004f + 0.02f * (v - HORIZON))).pow(2)) * exp(-(v - HORIZON) * 13f)
                set(1f, 0.74f, 0.42f, k * (0.35f + 0.4f * noise(u * 60f, v * 300f)))
            }
        }
        // boardwalk
        val deck = 0.60f
        if (v > deck - px) {
            val a = step(deck - px, deck + px, v)
            val z = 1f / (v - HORIZON)
            val board = z * 5.2f
            val n = floor(board); val f = board - n
            val tone = 0.75f + 0.35f * hash(n.toInt(), 9) + 0.14f * (noise(x * z * 34f, n * 7f) - 0.5f)
            val gap = step(0f, 0.05f, f) * step(1f, 0.95f, f)
            val near = step(deck, 1f, v)
            set((0.36f + 0.14f * near) * tone * (0.35f + 0.65f * gap), (0.27f + 0.11f * near) * tone * (0.35f + 0.65f * gap), (0.27f + 0.05f * near) * tone * (0.35f + 0.65f * gap), a)
        }
        // post with a rope ring
        val bx = x + 0.235f
        if (abs(bx) < 0.035f && v < 0.735f && v > 0.30f) {
            val a = step(0.021f + px, 0.021f - px, abs(bx)) * step(0.32f - px, 0.32f + px, v)
            val round = cos(bx / 0.021f * 1.45f).coerceAtLeast(0f)
            val grain = 0.85f + 0.3f * noise(bx * 260f, v * 14f)
            set((0.16f + 0.34f * round) * grain, (0.13f + 0.22f * round) * grain, (0.16f + 0.17f * round) * grain, a)
            val rope = step(0.024f + px, 0.024f - px, abs(bx)) * step(0.012f, 0.011f, abs(v - 0.41f - bx * bx * 6f))
            set(0.72f, 0.60f, 0.48f, rope * (0.7f + 0.3f * sin((v + bx) * 1400f)))
        }
        // cat
        val k = cat(u, v, max(px, 0.0008f))
        if (k > 0f) {
            val yy = v - FOOT; val cx = (u - 0.60f) * 0.75f
            val rim = 1f - cat(u - 0.008f, v + 0.004f, 0.006f)
            val fur = 0.9f + 0.25f * noise(cx * 420f, yy * 160f)
            set(0.17f * fur + 0.5f * rim, 0.15f * fur + 0.33f * rim, 0.19f * fur + 0.27f * rim, k)
            for (e in listOf(-0.032f, -0.004f)) {
                val d = sqrt(((cx - e) / 0.0062f).pow(2) + ((yy + 0.186f) / 0.0052f).pow(2))
                set(0.93f, 0.80f, 0.32f, step(1.15f, 0.85f, d) * k)
                set(0.03f, 0.03f, 0.04f, step(1.1f, 0.7f, sqrt(((cx - e) / 0.0018f).pow(2) + ((yy + 0.186f) / 0.0046f).pow(2))) * k)
            }
        }
        fun q(f: Float) = (f.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (255 shl 24) or (q(c[0]) shl 16) or (q(c[1]) shl 8) or q(c[2])
    }
}
