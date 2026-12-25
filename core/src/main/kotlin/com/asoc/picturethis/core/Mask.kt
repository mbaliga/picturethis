package com.asoc.picturethis.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Painted coverage, 0..255, on a grid laid over the whole source picture.
 * 255 is full coverage. For protection, a source pixel is locked when the cell it falls in is 255.
 */
class Mask(val width: Int, val height: Int, val data: ByteArray = ByteArray(width * height)) {
    init { require(width > 0 && height > 0 && data.size == width * height) { "bad mask size" } }

    /** Goes up with every dab, so anything worked out from the mask knows when it is out of date. */
    @Volatile internal var version = 0
        private set
    private var boundsAt = -1
    private var boundsNow: Bounds? = null
    private var softAt = -1
    private var softNow: List<Mask> = emptyList()

    /** Result of [make], kept until the mask changes. Drawing asks for this on every frame. */
    @Synchronized
    internal fun softened(make: (Mask) -> List<Mask>): List<Mask> {
        val v = version
        if (softAt != v) { softNow = make(this); softAt = v }
        return softNow
    }

    /** The painted rectangle, one cell wider on each side so smooth edges are inside it. Null when empty. */
    @Synchronized
    fun bounds(): Bounds? {
        val v = version
        if (boundsAt != v) { boundsNow = measure(); boundsAt = v }
        return boundsNow
    }

    fun copy() = Mask(width, height, data.copyOf())
    val isEmpty: Boolean get() = data.all { it.toInt() == 0 }
    fun at(x: Int, y: Int): Int = data[y * width + x].toInt() and 255

    private fun measure(): Bounds? {
        var x0 = width; var x1 = -1; var y0 = height; var y1 = -1
        for (y in 0 until height) {
            val row = y * width
            var a = 0
            while (a < width && data[row + a].toInt() == 0) a++
            if (a == width) continue
            var b = width - 1
            while (data[row + b].toInt() == 0) b--
            if (a < x0) x0 = a
            if (b > x1) x1 = b
            if (y < y0) y0 = y
            y1 = y
        }
        return if (y1 < 0) null else Bounds((x0 - 1f) / width, (y0 - 1f) / height, (x1 + 2f) / width, (y1 + 2f) / height)
    }

    /** Normalised to the picture. */
    class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        fun row(v: Float) = v in top..bottom
        /** The columns of a row [w] pixels wide that can hold any coverage. */
        fun from(w: Int) = maxOf(0, floor(left * w).toInt() - 1)
        fun to(w: Int) = minOf(w, ceil(right * w).toInt() + 1)
    }

    /** Smooth coverage 0..1 at a normalised position. */
    fun sample(u: Float, v: Float): Float {
        val fx = u * width - 0.5f
        val fy = v * height - 0.5f
        val x0 = floor(fx).toInt(); val y0 = floor(fy).toInt()
        val ax = fx - x0; val ay = fy - y0
        val xa = x0.coerceIn(0, width - 1); val xb = (x0 + 1).coerceIn(0, width - 1)
        val ya = y0.coerceIn(0, height - 1) * width; val yb = (y0 + 1).coerceIn(0, height - 1) * width
        val a = (data[ya + xa].toInt() and 255); val b = (data[ya + xb].toInt() and 255)
        val c = (data[yb + xa].toInt() and 255); val d = (data[yb + xb].toInt() and 255)
        return (mix(mix(a.toFloat(), b.toFloat(), ax), mix(c.toFloat(), d.toFloat(), ax), ay)) / 255f
    }

    /**
     * One dab of the brush. [radius] is in cells. With [hold] above 0 and a [guide] picture the size of the mask,
     * the dab keeps to colours close to the one under its centre, which helps it stop at an edge.
     */
    fun dab(cx: Float, cy: Float, radius: Float, erase: Boolean, guide: Frame? = null, hold: Float = 0f) {
        val r = maxOf(0.75f, radius)
        val x0 = maxOf(0, floor(cx - r).toInt()); val x1 = minOf(width - 1, ceil(cx + r).toInt())
        val y0 = maxOf(0, floor(cy - r).toInt()); val y1 = minOf(height - 1, ceil(cy + r).toInt())
        if (x0 > x1 || y0 > y1) return
        val useGuide = guide != null && hold > 0f && guide.width == width && guide.height == height
        var gr = 0f; var gg = 0f; var gb = 0f
        if (useGuide) {
            val k = maxOf(1, (r * 0.18f).toInt()); var n = 0
            for (y in (cy.toInt() - k)..(cy.toInt() + k)) for (x in (cx.toInt() - k)..(cx.toInt() + k)) {
                if (x !in 0 until width || y !in 0 until height) continue
                val p = guide!!.argb[y * width + x]
                gr += (p shr 16) and 255; gg += (p shr 8) and 255; gb += p and 255; n++
            }
            if (n > 0) { gr /= n; gg /= n; gb /= n }
        }
        val limit = mix(170f, 26f, hold)
        val inner = r * 0.82f
        for (y in y0..y1) for (x in x0..x1) {
            val d = hypot(x + 0.5f - cx, y + 0.5f - cy)
            if (d >= r) continue
            var w = if (d <= inner) 1f else 1f - (d - inner) / (r - inner)
            if (useGuide) {
                val p = guide!!.argb[y * width + x]
                val dr = ((p shr 16) and 255) - gr; val dg = ((p shr 8) and 255) - gg; val db = (p and 255) - gb
                w *= 1f - smooth(limit * 0.75f, limit * 1.25f, sqrt(dr * dr + dg * dg + db * db))
            }
            val i = y * width + x
            val old = data[i].toInt() and 255
            val v = (w * 255f + 0.5f).toInt()
            data[i] = (if (erase) minOf(old, 255 - v) else maxOf(old, v)).toByte()
        }
        version++
    }

    /** A straight run of dabs. Positions are in cells. */
    fun stroke(ax: Float, ay: Float, bx: Float, by: Float, radius: Float, erase: Boolean, guide: Frame? = null, hold: Float = 0f) {
        val gap = maxOf(0.5f, radius * 0.25f)
        val n = maxOf(1, ceil(hypot(bx - ax, by - ay) / gap).toInt())
        for (i in 1..n) dab(mix(ax, bx, i / n.toFloat()), mix(ay, by, i / n.toFloat()), radius, erase, guide, hold)
    }

    fun toBytes(): ByteArray {
        val crc = CRC32().apply { update(data) }
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply { writeInt(MAGIC); writeInt(width); writeInt(height); writeInt(crc.value.toInt()); flush() }
        val z = Deflater(Deflater.BEST_SPEED)
        DeflaterOutputStream(bytes, z).use { it.write(data) }
        z.end()
        return bytes.toByteArray()
    }

    companion object {
        private const val MAGIC = 0x50544d31 // PTM1
        const val LONG_SIDE = 1536
        const val MAX_SIDE = 4096

        /** The grid used for a source of this size: the source itself, or 1536 on the long side. */
        fun gridFor(width: Int, height: Int): Pair<Int, Int> {
            val long = maxOf(width, height)
            if (long <= LONG_SIDE) return width to height
            return maxOf(1, Math.round(width * LONG_SIDE.toFloat() / long)) to maxOf(1, Math.round(height * LONG_SIDE.toFloat() / long))
        }

        fun fromBytes(bytes: ByteArray): Mask {
            val head = DataInputStream(ByteArrayInputStream(bytes))
            if (bytes.size < 17 || head.readInt() != MAGIC) throw IOException("not a mask")
            val w = head.readInt(); val h = head.readInt(); val sum = head.readInt()
            if (w !in 1..MAX_SIDE || h !in 1..MAX_SIDE) throw IOException("mask size out of range")
            val data = ByteArray(w * h)
            InflaterInputStream(ByteArrayInputStream(bytes, 16, bytes.size - 16)).use { z ->
                var n = 0
                while (n < data.size) {
                    val k = try { z.read(data, n, data.size - n) } catch (e: Exception) { throw IOException("mask is damaged", e) }
                    if (k < 0) throw IOException("mask is cut short")
                    n += k
                }
                if (z.read() != -1) throw IOException("mask is too long")
            }
            if (CRC32().apply { update(data) }.value.toInt() != sum) throw IOException("mask is damaged")
            return Mask(w, h, data)
        }
    }
}
