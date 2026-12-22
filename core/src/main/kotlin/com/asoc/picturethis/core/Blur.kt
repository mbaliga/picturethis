package com.asoc.picturethis.core

import kotlin.math.floor

/** Four float channels per pixel: red, green, blue already multiplied by weight, then weight. */
internal class Plane(val width: Int, val height: Int) {
    val v = FloatArray(width * height * 4)
}

internal object Blur {
    /** Averages [src] over the opening. Pixels past the border repeat the border. */
    fun apply(src: Plane, spans: Aperture.Spans, cancel: Cancel?): Plane {
        val w = src.width; val h = src.height
        val pad = spans.reach
        val pw = w + 2 * pad + 1
        val prefix = FloatArray(pw * 4 * h)
        Parallel.rows(h, cancel) { from, to ->
            for (y in from until to) {
                var o = y * pw * 4
                var a = 0f; var b = 0f; var c = 0f; var d = 0f
                for (i in 0 until pw) {
                    prefix[o] = a; prefix[o + 1] = b; prefix[o + 2] = c; prefix[o + 3] = d
                    o += 4
                    val x = i - pad
                    val s = (y * w + (if (x < 0) 0 else if (x >= w) w - 1 else x)) * 4
                    a += src.v[s]; b += src.v[s + 1]; c += src.v[s + 2]; d += src.v[s + 3]
                }
            }
        }
        val out = Plane(w, h)
        val norm = 1f / spans.area
        val n = spans.dy.size
        val len = w * 4
        Parallel.rows(h, cancel, 8) { from, to ->
            for (y in from until to) {
                val base = y * len
                for (k in 0 until n) {
                    var sy = y + spans.dy[k]
                    if (sy < 0) sy = 0 else if (sy >= h) sy = h - 1
                    val row = sy * pw * 4
                    // The run covers from x0 to x1 around the pixel centre; both ends fall between two sums.
                    val e = spans.x1[k] + 0.5f + pad; val s = spans.x0[k] + 0.5f + pad
                    val ei = floor(e).toInt(); val si = floor(s).toInt()
                    val ef = (e - ei) * norm; val sf = (s - si) * norm
                    val eg = norm - ef; val sg = norm - sf
                    val eo = row + ei * 4; val so = row + si * 4
                    for (i in 0 until len) {
                        out.v[base + i] += prefix[eo + i] * eg + prefix[eo + i + 4] * ef - prefix[so + i] * sg - prefix[so + i + 4] * sf
                    }
                }
            }
        }
        return out
    }
}
