package com.asoc.picturethis.core

import kotlin.math.pow
import kotlin.math.sqrt

/** The coloured glass in front of the picture: look, exposure, contrast, vignette and grain. */
internal class Grade(private val g: Glass, width: Int, height: Int) {
    private class Recipe(
        val r: Float = 1f, val g: Float = 1f, val b: Float = 1f,
        val colour: Float = 1f, val contrast: Float = 0f,
        val lr: Float = 0f, val lg: Float = 0f, val lb: Float = 0f,
    )

    private val w = width
    private val h = height
    private val long = maxOf(width, height).toFloat()
    private val recipe = RECIPES.getValue(g.look)
    private val k = if (g.look == Look.CLEAR) 0f else g.depth
    private val gain = 2f.pow(g.exposure)
    private val mr = gain * mix(1f, recipe.r, k)
    private val mg = gain * mix(1f, recipe.g, k)
    private val mb = gain * mix(1f, recipe.b, k)
    private val colour = mix(1f, recipe.colour, k)
    private val contrast = g.contrast * 0.7f + recipe.contrast * k
    private val lift = floatArrayOf(recipe.lr * k, recipe.lg * k, recipe.lb * k)
    private val plainTone = contrast == 0f && lift.all { it == 0f }
    private val tone: Array<ByteArray>? = if (plainTone) null else tables(contrast, lift)
    private val grainStep = 1.1f * 1600f / long

    val idle = k == 0f && g.exposure == 0f && g.contrast == 0f && g.vignette == 0f && g.grain == 0f

    fun row(y: Int, r: FloatArray, gr: FloatArray, b: FloatArray, out: IntArray, at: Int) {
        val vy = (y + 0.5f - h / 2f) / (h / 2f)
        val gy = y * grainStep
        for (x in 0 until w) {
            var cr = r[x]; var cg = gr[x]; var cb = b[x]
            if (!idle) {
                cr *= mr; cg *= mg; cb *= mb
                if (colour != 1f) {
                    val l = Color.luma(cr, cg, cb)
                    cr = l + (cr - l) * colour; cg = l + (cg - l) * colour; cb = l + (cb - l) * colour
                }
                if (g.vignette > 0f) {
                    val vx = (x + 0.5f - w / 2f) / (w / 2f)
                    val d = sqrt((vx * vx + vy * vy) * 0.5f)
                    val f = 1f - g.vignette * 0.92f * smooth(0.25f, 1.05f, d)
                    cr *= f; cg *= f; cb *= f
                }
                if (g.grain > 0f) {
                    val n = 1f + g.grain * 0.42f * noise(x * grainStep, gy)
                    cr *= n; cg *= n; cb *= n
                }
            }
            // Very bright light runs to white instead of to a flat colour.
            val top = maxOf(cr, maxOf(cg, cb))
            if (top > 1f) { val e = (top - 1f) * 0.35f; cr += e; cg += e; cb += e }
            val t = tone
            out[at + x] = if (t == null) Color.argb(Color.byte(cr), Color.byte(cg), Color.byte(cb))
            else Color.argb(
                t[0][Color.index(cr)].toInt() and 255, t[1][Color.index(cg)].toInt() and 255, t[2][Color.index(cb)].toInt() and 255,
            )
        }
    }

    private fun noise(x: Float, y: Float): Float {
        val xi = x.toInt(); val yi = y.toInt()
        val fx = x - xi; val fy = y - yi
        val a = GRAIN[(yi and 255) * 256 + (xi and 255)]; val b = GRAIN[(yi and 255) * 256 + ((xi + 1) and 255)]
        val c = GRAIN[((yi + 1) and 255) * 256 + (xi and 255)]; val d = GRAIN[((yi + 1) and 255) * 256 + ((xi + 1) and 255)]
        return mix(mix(a, b, fx), mix(c, d, fx), fy)
    }

    companion object {
        private val RECIPES = mapOf(
            Look.CLEAR to Recipe(),
            Look.SILVER to Recipe(1.05f, 1f, 0.9f, colour = 0f, contrast = 0.28f),
            Look.AMBER to Recipe(1.18f, 0.97f, 0.62f, colour = 0.82f, contrast = 0.06f, lr = 0.012f, lg = 0.004f),
            Look.COBALT to Recipe(0.74f, 0.95f, 1.28f, colour = 0.8f, contrast = 0.1f, lb = 0.02f),
            Look.EMBER to Recipe(1.3f, 0.82f, 0.66f, colour = 1.08f, contrast = 0.3f, lr = 0.008f),
            Look.LINEN to Recipe(1.04f, 1f, 0.9f, colour = 0.62f, contrast = -0.22f, lr = 0.03f, lg = 0.024f, lb = 0.02f),
            Look.MOSS to Recipe(0.9f, 1.08f, 0.82f, colour = 0.74f, contrast = 0.04f, lg = 0.012f, lb = 0.006f),
        )

        private val GRAIN = FloatArray(65536) {
            // Sum of a few even numbers is close to a bell curve.
            var s = 0f
            for (k in 0 until 4) s += Shade.hash(it and 255, it shr 8, 60 + k)
            (s - 2f) * 1.2f
        }

        private var cached: Pair<List<Float>, Array<ByteArray>>? = null

        /** Contrast turns about mid grey on the encoded value; lift raises the blacks. */
        @Synchronized
        private fun tables(contrast: Float, lift: FloatArray): Array<ByteArray> {
            val key = listOf(contrast, lift[0], lift[1], lift[2])
            cached?.let { if (it.first == key) return it.second }
            val p = 2f.pow(contrast * 1.4f)
            val t = Array(3) { c ->
                ByteArray(Color.TABLE_SIZE) { i ->
                    val e = Color.encode(mix(lift[c], 1f, i / (Color.TABLE_SIZE - 1f)))
                    val v = if (e < 0.5f) 0.5f * (2f * e).pow(p) else 1f - 0.5f * (2f * (1f - e)).pow(p)
                    (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
                }
            }
            cached = key to t
            return t
        }
    }
}
