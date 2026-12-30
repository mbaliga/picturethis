package com.asoc.picturethis.widgets

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import com.asystemofcells.widgetkit.Art
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The project's own small preview, filling its place with rounded corners. */
internal class PictureArt private constructor(private val b: Bitmap) : Art {
    override fun aspect() = b.width / b.height.toFloat()
    override fun differsAtNight() = false

    override fun draw(canvas: Canvas, w: Int, h: Int, dp: Float, night: Boolean) {
        canvas.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 12 * dp, 12 * dp, Path.Direction.CW) })
        val k = minOf(b.width / w.toFloat(), b.height / h.toFloat())
        val cw = (w * k).toInt().coerceIn(1, b.width); val ch = (h * k).toInt().coerceIn(1, b.height)
        val x = (b.width - cw) / 2; val y = (b.height - ch) / 2
        canvas.drawBitmap(b, Rect(x, y, x + cw, y + ch), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }

    companion object { fun read(f: File?): PictureArt? = f?.let { BitmapFactory.decodeFile(it.path) }?.let(::PictureArt) }
}

/** The app's seven blades, shut: there is a picture, and it is not being shown. */
internal object ShutArt : Art {
    override fun draw(canvas: Canvas, w: Int, h: Int, dp: Float, night: Boolean) {
        val x = w / 2f; val y = h / 2f; val r = minOf(w, h) / 2f - dp
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = if (night) 0xFF2A302B.toInt() else 0xFFE6E8E5.toInt()
        canvas.drawCircle(x, y, r, p)
        canvas.clipPath(Path().apply { addCircle(x, y, r, Path.Direction.CW) })
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * dp; p.strokeCap = Paint.Cap.ROUND
        p.color = if (night) 0xFF8F958F.toInt() else 0xFF7C827C.toInt()
        val at = List(7) { val a = (it * 360f / 7 + 34f) * PI.toFloat() / 180f; x + r * 0.05f * cos(a) to y + r * 0.05f * sin(a) }
        for (i in at.indices) {
            val (ax, ay) = at[i]; val (bx, by) = at[(i + 1) % 7]
            val k = 2.2f * r / hypot(bx - ax, by - ay)
            canvas.drawLine(ax, ay, ax + (bx - ax) * k, ay + (by - ay) * k, p)
        }
    }
}
