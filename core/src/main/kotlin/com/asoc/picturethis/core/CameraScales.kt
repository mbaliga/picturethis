package com.asoc.picturethis.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt

/** Turns what a camera reports into the clicks engraved on the capture rings. Nothing outside the reported range. */
object CameraScales {
    private val SPEEDS = longArrayOf(
        // Third stops, nanoseconds, slow to fast.
        30_000_000_000, 25_000_000_000, 20_000_000_000, 15_000_000_000, 13_000_000_000, 10_000_000_000, 8_000_000_000,
        6_000_000_000, 5_000_000_000, 4_000_000_000, 3_200_000_000, 2_500_000_000, 2_000_000_000, 1_600_000_000, 1_300_000_000,
        1_000_000_000, 800_000_000, 600_000_000, 500_000_000, 400_000_000, 300_000_000,
    )
    private val FRACTIONS = intArrayOf(
        4, 5, 6, 8, 10, 13, 15, 20, 25, 30, 40, 50, 60, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800,
        1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400, 8000, 10000, 12500, 16000, 20000, 25000, 32000,
    )
    private val ISOS = intArrayOf(
        25, 32, 40, 50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200,
        4000, 5000, 6400, 8000, 10000, 12800, 16000, 20000, 25600,
    )

    /** Shutter speeds in nanoseconds within the reported range, slow to fast. */
    fun speeds(min: Long, max: Long): List<Long> =
        (SPEEDS.toList() + FRACTIONS.map { 1_000_000_000L / it }).filter { it in min..max }

    fun speedText(ns: Long): String {
        if (ns >= 1_000_000_000L) return trim(ns / 1e9) + " s"
        if (ns >= 300_000_000L) return trim(ns / 1e9) + " s"
        val f = FRACTIONS.minByOrNull { abs(ln(it * (ns / 1e9))) }!!
        return "1/$f"
    }

    private fun trim(v: Double): String { val t = (v * 10).roundToInt(); return if (t % 10 == 0) "${t / 10}" else "${t / 10}.${t % 10}" }

    fun isos(min: Int, max: Int): List<Int> = ISOS.filter { it in min..max }

    /** Focus clicks from infinity (0) to the nearest the lens reports, in dioptres. */
    fun focus(nearest: Float, clicks: Int = 41): List<Float> = List(clicks) { nearest * it / (clicks - 1) }

    /** Distance for a focus click. Only call this when the camera says its distances mean something. */
    fun distanceText(dioptres: Float): String {
        if (dioptres <= 0.02f) return "∞"
        val m = 1f / dioptres
        return when {
            m >= 10f -> "${m.roundToInt()} m"
            m >= 1f -> "${trim(m.toDouble())} m"
            else -> "${(m * 100f).roundToInt()} cm"
        }
    }

    /** Focal length on full frame film that sees the same field, from sensor size and real focal length in mm. */
    fun equivalent(focal: Float, sensorWidth: Float, sensorHeight: Float): Float {
        val d = hypot(sensorWidth, sensorHeight)
        return if (d <= 0f) focal else focal * 43.27f / d
    }

    /** One place on the zoom range where a real lens sits. */
    data class Stop(val zoom: Float, val label: String)

    /**
     * Lens stops for a camera that switches lenses as it zooms. [main] is the equivalent focal length at zoom 1,
     * [others] the equivalents of every physical lens the phone reports behind it.
     */
    fun stops(main: Float, others: List<Float>, minZoom: Float, maxZoom: Float): List<Stop> {
        val all = (others + main).filter { it > 0f }.map { it / main to it }
            .filter { it.first >= minZoom * 0.97f && it.first <= maxZoom * 1.001f }
            .sortedBy { it.first }
        val kept = ArrayList<Pair<Float, Float>>()
        for (s in all) {
            val last = kept.lastOrNull()
            if (last != null && s.first / last.first < 1.18f) { if (abs(s.first - 1f) < 0.02f) kept[kept.size - 1] = s } else kept += s
        }
        return kept.map { Stop(it.first.coerceIn(minZoom, maxZoom), "${it.second.roundToInt()}") }
    }

    /** Exposure value difference between two settings, in stops. */
    fun stopsBetween(aNs: Long, aIso: Int, bNs: Long, bIso: Int): Double = ln((aNs.toDouble() * aIso) / (bNs.toDouble() * bIso)) / ln(2.0)

    fun nearest(list: List<Long>, v: Long): Int = list.indices.minByOrNull { abs(ln(list[it].toDouble() / v)) } ?: 0
    fun nearestIso(list: List<Int>, v: Int): Int = list.indices.minByOrNull { abs(ln(list[it].toDouble() / v)) } ?: 0

}
