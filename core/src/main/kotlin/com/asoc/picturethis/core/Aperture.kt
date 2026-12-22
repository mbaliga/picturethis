package com.asoc.picturethis.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Outlines of the openings, and the row spans a blur of a given radius needs. */
object Aperture {
    /** Closed outline as x,y pairs. All shapes have the same area as the unit disc, so blur strength stays even. */
    fun outline(shape: ApertureShape, turnDegrees: Float, stretch: Float): FloatArray {
        val pts: List<Pair<Double, Double>> = when (shape) {
            ApertureShape.ROUND -> List(48) { val a = 2 * PI * it / 48; cos(a) to sin(a) }
            ApertureShape.HEXAGON -> List(6) { val a = 2 * PI * it / 6 + PI / 6; cos(a) to sin(a) }
            ApertureShape.STAR -> List(10) {
                val a = -PI / 2 + 2 * PI * it / 10
                val r = if (it % 2 == 0) 1.0 else 0.45
                r * cos(a) to r * sin(a)
            }
            ApertureShape.HEART -> List(56) {
                val t = 2 * PI * it / 56
                val x = 16 * sin(t).pow(3)
                val y = -(13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t))
                x / 17 to (y - 2.5) / 17
            }
        }
        var area = 0.0
        for (i in pts.indices) {
            val (x0, y0) = pts[i]; val (x1, y1) = pts[(i + 1) % pts.size]
            area += x0 * y1 - x1 * y0
        }
        val k = sqrt(PI / (abs(area) / 2))
        val a = turnDegrees * PI / 180
        val sx = 1.0 - 0.5 * stretch
        val sy = 1.0 / sx.pow(0.35)
        val out = FloatArray(pts.size * 2)
        pts.forEachIndexed { i, (x, y) ->
            val rx = (x * cos(a) - y * sin(a)) * k
            val ry = (x * sin(a) + y * cos(a)) * k
            out[i * 2] = (rx * sx).toFloat()
            out[i * 2 + 1] = (ry * sy).toFloat()
        }
        return out
    }

    /** Horizontal runs covering the outline at [radius] pixels: row offset, start and end in pixels from the centre. */
    class Spans(val dy: IntArray, val x0: FloatArray, val x1: FloatArray, val area: Float, val reach: Int)

    /** The gather runs backwards: to spread a point into the shape, it looks through the shape turned half way round. */
    fun spans(shape: FloatArray, radius: Float): Spans {
        val outline = FloatArray(shape.size) { -shape[it] }
        val n = outline.size / 2
        var top = Float.MAX_VALUE; var bottom = -Float.MAX_VALUE; var side = 0f
        for (i in 0 until n) {
            val y = outline[i * 2 + 1] * radius
            if (y < top) top = y
            if (y > bottom) bottom = y
            side = maxOf(side, abs(outline[i * 2] * radius))
        }
        val rows = ArrayList<Triple<Int, Float, Float>>()
        for (row in ceil(top - 0.5f).toInt()..(bottom + 0.5f).toInt()) {
            val xs = ArrayList<Float>()
            for (i in 0 until n) {
                val j = (i + 1) % n
                val ay = outline[i * 2 + 1] * radius; val by = outline[j * 2 + 1] * radius
                if ((ay <= row) == (by <= row)) continue
                val ax = outline[i * 2] * radius; val bx = outline[j * 2] * radius
                xs += ax + (bx - ax) * (row - ay) / (by - ay)
            }
            xs.sort()
            for (i in 0 until xs.size - 1 step 2) if (xs[i + 1] - xs[i] > 0.02f) rows += Triple(row, xs[i], xs[i + 1])
        }
        if (rows.isEmpty()) rows += Triple(0, -0.5f, 0.5f)
        val reach = maxOf(ceil(side).toInt(), ceil(maxOf(-top, bottom)).toInt()) + 2
        return Spans(
            IntArray(rows.size) { rows[it].first },
            FloatArray(rows.size) { rows[it].second },
            FloatArray(rows.size) { rows[it].third },
            rows.sumOf { (it.third - it.second).toDouble() }.toFloat(),
            reach,
        )
    }
}
