package com.asoc.picturethis.core

import kotlin.math.pow

/** sRGB 8-bit to linear light and back. The round trip is exact for all 256 values (tested). */
object Color {
    private const val STEPS = 65535
    private val toLinear = FloatArray(256) { decode(it / 255f) }
    private val toByte = ByteArray(STEPS + 1) { (encode(it / STEPS.toFloat()) * 255f + 0.5f).toInt().toByte() }

    fun decode(v: Float): Float = if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    fun encode(v: Float): Float = if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1f / 2.4f) - 0.055f

    fun linear(byte: Int): Float = toLinear[byte and 255]

    fun index(linear: Float): Int {
        val i = (linear * STEPS + 0.5f).toInt()
        return if (i < 0) 0 else if (i > STEPS) STEPS else i
    }

    fun byte(linear: Float): Int = toByte[index(linear)].toInt() and 255

    fun argb(r: Int, g: Int, b: Int): Int = (255 shl 24) or (r shl 16) or (g shl 8) or b

    fun luma(r: Float, g: Float, b: Float): Float = 0.2126f * r + 0.7152f * g + 0.0722f * b

    const val TABLE_SIZE = STEPS + 1
}

internal fun smooth(e0: Float, e1: Float, v: Float): Float {
    if (e0 == e1) return if (v < e0) 0f else 1f
    val t = ((v - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/** A small whole image in memory: 0xAARRGGBB, row by row. */
class Frame(val width: Int, val height: Int, val argb: IntArray = IntArray(width * height)) {
    init {
        require(width > 0 && height > 0) { "empty image" }
        require(argb.size == width * height) { "pixel count does not match $width x $height" }
    }
}

/** Reads rows of a picture that may be too large to hold twice. */
interface RowSource {
    val width: Int
    val height: Int
    fun read(y: Int, rows: Int, out: IntArray)
}

class FrameSource(private val frame: Frame) : RowSource {
    override val width get() = frame.width
    override val height get() = frame.height
    override fun read(y: Int, rows: Int, out: IntArray) {
        System.arraycopy(frame.argb, y * width, out, 0, rows * width)
    }
}

/** Area-average downsample in linear light. */
fun RowSource.reduced(longSide: Int): Frame {
    val long = maxOf(width, height)
    if (long <= longSide) {
        val f = Frame(width, height)
        val row = IntArray(width)
        for (y in 0 until height) { read(y, 1, row); System.arraycopy(row, 0, f.argb, y * width, width) }
        return f
    }
    val w = maxOf(1, Math.round(width.toLong() * longSide / long.toFloat()))
    val h = maxOf(1, Math.round(height.toLong() * longSide / long.toFloat()))
    val out = Frame(w, h)
    val row = IntArray(width)
    val acc = FloatArray(w * 3)
    val xOf = IntArray(width) { minOf(w - 1, (it.toLong() * w / width).toInt()) }
    val count = IntArray(w); for (x in xOf) count[x]++
    var oy = 0
    var rows = 0
    fun flush() {
        for (x in 0 until w) {
            val n = 1f / (count[x] * rows)
            out.argb[oy * w + x] = Color.argb(Color.byte(acc[x * 3] * n), Color.byte(acc[x * 3 + 1] * n), Color.byte(acc[x * 3 + 2] * n))
        }
        acc.fill(0f); rows = 0
    }
    for (y in 0 until height) {
        val ty = minOf(h - 1, (y.toLong() * h / height).toInt())
        if (ty != oy) { flush(); oy = ty }
        read(y, 1, row)
        for (x in 0 until width) {
            val p = row[x]; val o = xOf[x] * 3
            acc[o] += Color.linear(p shr 16); acc[o + 1] += Color.linear(p shr 8); acc[o + 2] += Color.linear(p)
        }
        rows++
    }
    flush()
    return out
}
