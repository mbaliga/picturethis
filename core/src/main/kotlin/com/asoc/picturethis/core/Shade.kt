package com.asoc.picturethis.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Everything that happens in the scene before the virtual lens: time of day, haze, light, shadow, stars and the
 * moon or sun itself. Works on one row at a time in linear light, at any output size, from normalised positions.
 */
internal class Shade(private val scene: Scene, width: Int, height: Int, private val subject: Mask?, air: FloatArray? = null) {
    private val long = maxOf(width, height).toFloat()
    private val w = width
    private val h = height
    private val light = scene.light
    private val lit = light.kind != LightKind.NONE
    private val lx = light.x * width / long
    private val ly = light.y * height / long
    private val tint = lightTint(light)
    private val discR = mix(0.012f, 0.11f, light.size)
    private val hour = hourTint(scene.air.hour)
    private val grey = scene.air.hour.let { smooth(0.55f, 1f, it) * 0.55f }
    private val haze = scene.air.haze
    private val hazeColor = FloatArray(3) { (0.12f + (air?.get(it) ?: 0.5f) * 1.05f) * mix(1f, hour[it], 0.85f) }
    private val stars = scene.air.stars
    private val soft: List<Mask> = if (scene.shadowActive && subject != null) subject.softened(::softened) else emptyList()
    private val horizon = scene.ground.horizon
    private val painted = subject?.bounds()

    /** Relative nearness used for haze and blur: 0 at and above the horizon, 1 at the bottom edge. */
    fun near(v: Float): Float =
        if (scene.ground.depth == DepthShape.BACKDROP) 0f
        else ((v - horizon) / (1f - horizon)).coerceIn(0f, 1f)

    val footNear: Float =
        if (scene.ground.depth == DepthShape.BACKDROP) maxOf(0.05f, ((scene.ground.foot - horizon) / (1f - horizon)).coerceIn(0f, 1f))
        else near(scene.ground.foot)

    val idle: Boolean get() = !lit && scene.air == Air()

    /** How much of a cast shadow falls at a position, 0..1, before strength. */
    fun shadowAt(u: Float, v: Float): Float {
        if (soft.isEmpty()) return 0f
        val foot = scene.ground.foot
        if (v <= foot || v <= horizon) return 0f
        // Classic perspective shadow: step from the ground point toward the light until the upright plane of the
        // subject is reached. The light and the point below it on the horizon are both infinitely far away, so one
        // fraction serves both lines.
        val t = (v - foot) / (v - horizon)
        val qx = mix(u, light.x, t)
        val qy = mix(v, light.y, t)
        if (qx < 0f || qx > 1f || qy < 0f || qy > foot) return 0f
        val blur = scene.shadow.softness * (0.25f + 2.75f * t)
        val i = blur.toInt().coerceIn(0, soft.size - 1)
        val j = minOf(i + 1, soft.size - 1)
        val s = mix(soft[i].sample(qx, qy), soft[j].sample(qx, qy), (blur - i).coerceIn(0f, 1f))
        return s * (1f - 0.45f * t)
    }

    /**
     * Shades row [y] of [r], [g], [b] in place and writes relative nearness into [near] when given.
     * [sub] receives the subject coverage for the row.
     */
    fun row(y: Int, r: FloatArray, g: FloatArray, b: FloatArray, near: FloatArray?, sub: FloatArray) {
        val v = (y + 0.5f) / h
        val base = near(v)
        sub.fill(0f)
        if (subject != null && painted != null && painted.row(v)) for (x in painted.from(w) until painted.to(w)) sub[x] = subject.sample((x + 0.5f) / w, v)
        if (near != null) for (x in 0 until w) near[x] = mix(base, footNear, sub[x])
        if (idle) return

        val sy = (y + 0.5f) / long
        val px = 1f / long
        val hazeOn = haze > 0f
        val shadowOn = soft.isNotEmpty() && v > horizon
        val skyRow = v < horizon || scene.ground.depth == DepthShape.BACKDROP
        val starRow = stars > 0f && v < horizon + 0.02f
        val skyFade = if (scene.ground.depth == DepthShape.BACKDROP) 1f else 1f - smooth(horizon - 0.02f, horizon, v)
        val starFade = 1f - 0.92f * smooth(horizon - 0.2f, horizon - 0.06f, v)
        val lift = if (v < horizon) mix(0.35f, 1f, smooth(-0.1f, 1f, v / horizon)) else 1f
        val hourOn = scene.air.hour > 0f
        for (x in 0 until w) {
            var cr = r[x]; var cg = g[x]; var cb = b[x]
            val s = sub[x]
            if (hourOn) {
                val l = Color.luma(cr, cg, cb)
                cr = mix(cr, l, grey) * hour[0]; cg = mix(cg, l, grey) * hour[1]; cb = mix(cb, l, grey) * hour[2]
            }
            if (hazeOn) {
                val far = 1f - mix(base, footNear, s)
                val f = haze * 0.92f * far * far * far * lift
                cr = mix(cr, hazeColor[0], f); cg = mix(cg, hazeColor[1], f); cb = mix(cb, hazeColor[2], f)
            }
            if (lit) {
                val dx = (x + 0.5f) / long - lx; val dy = sy - ly
                val d2 = dx * dx + dy * dy
                // Broad fall-off across the frame. A subject facing us is lit from behind, so it gains less.
                val fall = exp(-d2 / 0.42f)
                val k = light.strength
                val gain = 1f + k * (1.15f * fall - 0.28f) * (1f - 0.6f * s)
                cr *= mix(gain, gain * tint[0], 0.55f * k); cg *= mix(gain, gain * tint[1], 0.55f * k); cb *= mix(gain, gain * tint[2], 0.55f * k)
                if (shadowOn) {
                    val a = shadowAt((x + 0.5f) / w, v) * scene.shadow.strength * (1f - s)
                    if (a > 0f) { cr *= 1f - 0.9f * a; cg *= 1f - 0.87f * a; cb *= 1f - 0.82f * a }
                }
                val d = sqrt(d2)
                val q = d / (discR * 1.6f)
                val halo = k * k * (if (light.kind == LightKind.SUN) 1.5f else 0.16f) / (1f + q * q * 1.4f) * (1f - 0.75f * s) *
                    smooth(1.1f, 0.2f, d)
                cr += halo * tint[0]; cg += halo * tint[1]; cb += halo * tint[2]
            }
            if (starRow && s < 0.99f) {
                val a = star(x + 0.5f, y + 0.5f, px)
                if (a > 0f) {
                    val l = Color.luma(cr, cg, cb)
                    val f = a * (1f - s) * skyFade * starFade * (1f - smooth(0.04f, 0.32f, l))
                    cr += f; cg += f; cb += f * 1.08f
                }
            }
            if (lit) {
                val dx = (x + 0.5f) / long - lx; val dy = sy - ly
                if (dx * dx + dy * dy < (discR + px * 2) * (discR + px * 2)) {
                    val ground = if (skyRow) skyFade else 0f
                    val c = (1f - s) * ground
                    if (c > 0f) {
                        disc(dx / discR, dy / discR, px / discR, out)
                        val a = out[3] * c
                        cr = cr * (1f - a * 0.8f) + out[0] * a; cg = cg * (1f - a * 0.8f) + out[1] * a; cb = cb * (1f - a * 0.8f) + out[2] * a
                        // `out` is per thread, see below.
                    }
                }
            }
            r[x] = cr; g[x] = cg; b[x] = cb
        }
    }

    private val outs = ThreadLocal.withInitial { FloatArray(4) }
    private val out: FloatArray get() = outs.get()!!

    private fun star(x: Float, y: Float, px: Float): Float {
        val cell = long / 46f
        val cx = floor(x / cell).toInt(); val cy = floor(y / cell).toInt()
        val n = hash(cx, cy, 11)
        if (n > 0.2f + 0.6f * stars) return 0f
        val sx = (cx + 0.15f + 0.7f * hash(cx, cy, 3)) * cell; val sy = (cy + 0.15f + 0.7f * hash(cx, cy, 7)) * cell
        val m = hash(cx, cy, 19)
        val real = long * (0.00045f + 0.00085f * m * m * m)
        val r = maxOf(0.6f, real)
        val d2 = (x - sx) * (x - sx) + (y - sy) * (y - sy)
        if (d2 > 9f * r * r) return 0f
        val dim = (real / r) * (real / r)
        return stars * (0.35f + 2.2f * m * m) * exp(-d2 / (r * r)) * mix(dim, 1f, 0.25f)
    }

    /** Colour and coverage of the sun or moon at a point in its own unit circle. */
    private fun disc(x: Float, y: Float, px: Float, out: FloatArray) {
        val d = sqrt(x * x + y * y)
        val cover = smooth(1f + px, 1f - px, d)
        out[3] = cover
        if (light.kind == LightKind.SUN) {
            val v = (1.2f + 7f * light.strength) * (1f - 0.25f * d * d)
            out[0] = v * mix(1f, tint[0], 0.6f); out[1] = v * mix(1f, tint[1], 0.6f); out[2] = v * mix(1f, tint[2], 0.6f)
            return
        }
        val z = sqrt(maxOf(0f, 1f - d * d))
        // A growing moon is lit from the right, as seen from the northern half of the world.
        val a = (0.5f - light.phase) * 2f * PI.toFloat()
        val lit = maxOf(0f, x * sin(a) + z * cos(a))
        val shine = 0.02f + 0.98f * smooth(0f, 0.12f, lit) * lit.pow(0.35f)
        val v = shine * moonFace(x, y) * (0.3f + 0.95f * light.strength)
        out[0] = v * tint[0] * 1.12f; out[1] = v * tint[1] * 1.04f; out[2] = v * tint[2]
        // The unlit part of a moon does not hide the sky.
        out[3] = cover * mix(0.35f, 1f, smooth(0f, 0.2f, lit))
    }

    companion object {
        fun lightTint(l: Light): FloatArray {
            val base = if (l.kind == LightKind.SUN) floatArrayOf(1f, 0.84f, 0.6f) else floatArrayOf(0.8f, 0.89f, 1f)
            val k = l.warmth
            return floatArrayOf(
                base[0] * (1f + 0.25f * k), base[1] * (1f - 0.04f * k * k), base[2] * (1f - 0.45f * k),
            ).also { c -> val m = maxOf(c[0], c[1], c[2]); for (i in 0..2) c[i] /= m }
        }

        private val HOURS = floatArrayOf(
            // as shot, golden, dusk, blue hour, night
            0f, 1f, 1f, 1f,
            0.28f, 1.1f, 0.84f, 0.58f,
            0.52f, 0.72f, 0.5f, 0.56f,
            0.75f, 0.24f, 0.31f, 0.56f,
            1f, 0.055f, 0.085f, 0.17f,
        )

        fun hourTint(t: Float): FloatArray {
            var i = 0
            while (i < 3 && t > HOURS[(i + 1) * 4]) i++
            val a = HOURS[i * 4]; val b = HOURS[(i + 1) * 4]
            val k = ((t - a) / (b - a)).coerceIn(0f, 1f)
            return FloatArray(3) { c -> HOURS[i * 4 + 1 + c].pow(1f - k) * HOURS[(i + 1) * 4 + 1 + c].pow(k) }
        }

        internal fun hash(x: Int, y: Int, k: Int): Float {
            var n = x * 374761393 + y * 668265263 + k * 1274126177
            n = (n xor (n ushr 13)) * 1274126177
            n = n xor (n ushr 16)
            return (n ushr 8) / 16777216f
        }

        private fun noise(x: Float, y: Float, k: Int): Float {
            val xi = floor(x).toInt(); val yi = floor(y).toInt()
            val fx = x - xi; val fy = y - yi
            val sx = fx * fx * (3 - 2 * fx); val sy = fy * fy * (3 - 2 * fy)
            return mix(mix(hash(xi, yi, k), hash(xi + 1, yi, k), sx), mix(hash(xi, yi + 1, k), hash(xi + 1, yi + 1, k), sx), sy)
        }

        /** Dark plains in roughly their real places: x, y, radius, depth. */
        private val MARIA = floatArrayOf(
            -0.30f, -0.46f, 0.30f, 0.42f, 0.20f, -0.42f, 0.19f, 0.42f, 0.36f, -0.14f, 0.23f, 0.46f,
            0.70f, -0.28f, 0.11f, 0.42f, 0.60f, 0.10f, 0.16f, 0.32f, 0.46f, 0.24f, 0.10f, 0.28f,
            -0.14f, 0.34f, 0.20f, 0.30f, -0.50f, 0.38f, 0.12f, 0.36f, -0.60f, -0.06f, 0.32f, 0.36f,
            -0.22f, -0.02f, 0.18f, 0.2f,
        )

        fun moonFace(x: Float, y: Float): Float {
            val wx = x + (noise(x * 5f + 9f, y * 5f, 41) - 0.5f) * 0.16f
            val wy = y + (noise(x * 5f, y * 5f + 5f, 43) - 0.5f) * 0.16f
            var v = 1f
            var i = 0
            while (i < MARIA.size) {
                val dx = wx - MARIA[i]; val dy = wy - MARIA[i + 1]
                val d = sqrt(dx * dx + dy * dy) / MARIA[i + 2]
                v *= 1f - MARIA[i + 3] * smooth(1.25f, 0.55f, d)
                i += 4
            }
            val tx = x + 0.1f; val ty = y - 0.68f
            v += 0.16f * smooth(0.2f, 0.02f, sqrt(tx * tx + ty * ty))
            v *= 0.86f + 0.2f * noise(x * 11f, y * 11f, 47) + 0.1f * noise(x * 27f, y * 27f, 53)
            return v
        }

        /** The subject at a quarter of its size, blurred more and more, for soft shadow edges. */
        private fun softened(m: Mask): List<Mask> {
            val f = maxOf(1, maxOf(m.width, m.height) / 384)
            val w = maxOf(1, m.width / f); val h = maxOf(1, m.height / f)
            val small = Mask(w, h)
            for (y in 0 until h) for (x in 0 until w) {
                var n = 0; var c = 0
                for (j in y * f until minOf(m.height, (y + 1) * f)) for (i in x * f until minOf(m.width, (x + 1) * f)) { n += m.at(i, j); c++ }
                small.data[y * w + x] = (n / maxOf(1, c)).toByte()
            }
            return listOf(m, box(small, 2), box(box(small, 6), 4), box(box(small, 14), 9))
        }

        private fun box(m: Mask, r: Int): Mask {
            val t = IntArray(m.width * m.height)
            val out = Mask(m.width, m.height)
            val n = 2 * r + 1
            for (y in 0 until m.height) {
                var s = 0
                for (i in -r..r) if (i in 0 until m.width) s += m.at(i, y)
                for (x in 0 until m.width) {
                    t[y * m.width + x] = s
                    if (x + r + 1 < m.width) s += m.at(x + r + 1, y)
                    if (x - r >= 0) s -= m.at(x - r, y)
                }
            }
            for (x in 0 until m.width) {
                var s = 0
                for (i in -r..r) if (i in 0 until m.height) s += t[i * m.width + x]
                for (y in 0 until m.height) {
                    out.data[y * m.width + x] = (s / (n * n)).coerceIn(0, 255).toByte()
                    if (y + r + 1 < m.height) s += t[(y + r + 1) * m.width + x]
                    if (y - r >= 0) s -= t[(y - r) * m.width + x]
                }
            }
            return out
        }
    }
}
