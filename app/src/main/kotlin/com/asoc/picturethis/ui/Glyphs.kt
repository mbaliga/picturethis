package com.asoc.picturethis.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

enum class Glyph { BACK, UNDO, REDO, COMPARE, EXPORT, INFO }

/** Thin line icons on a 24 unit square, drawn here so they share one weight. */
@Composable
fun Icon(glyph: Glyph, color: Color, modifier: Modifier = Modifier, filled: Boolean = false) {
    Canvas(modifier.size(24.dp)) {
        val k = size.minDimension / 24f
        val pen = Stroke(1.6f * k, cap = StrokeCap.Round)
        fun line(vararg p: Float) {
            val path = Path().apply { moveTo(p[0] * k, p[1] * k); for (i in 2 until p.size step 2) lineTo(p[i] * k, p[i + 1] * k) }
            drawPath(path, color, style = pen)
        }
        when (glyph) {
            Glyph.BACK -> line(14.5f, 5f, 7.5f, 12f, 14.5f, 19f)
            Glyph.UNDO -> turn(color, k, pen, false)
            Glyph.REDO -> turn(color, k, pen, true)
            Glyph.COMPARE -> {
                drawCircle(color, 7.5f * k, Offset(12 * k, 12 * k), style = pen)
                if (filled) drawCircle(color, 7.5f * k, Offset(12 * k, 12 * k))
                else drawArc(color, 90f, 180f, true, Offset(4.5f * k, 4.5f * k), Size(15 * k, 15 * k))
            }
            Glyph.EXPORT -> { line(12f, 15f, 12f, 4f); line(8f, 8f, 12f, 4f, 16f, 8f); line(5f, 14f, 5f, 19.5f, 19f, 19.5f, 19f, 14f) }
            Glyph.INFO -> { line(12f, 10.5f, 12f, 17f); drawCircle(color, 1.15f * k, Offset(12 * k, 7f * k)) }
        }
    }
}

private fun DrawScope.turn(color: Color, k: Float, pen: Stroke, flip: Boolean) {
    fun x(v: Float) = (if (flip) 24f - v else v) * k
    drawPath(Path().apply { moveTo(x(8.5f), 5f * k); lineTo(x(4.5f), 9f * k); lineTo(x(8.5f), 13f * k) }, color, style = pen)
    drawPath(
        Path().apply {
            moveTo(x(4.5f), 9f * k); lineTo(x(14.5f), 9f * k)
            cubicTo(x(21.5f), 9f * k, x(21.5f), 18.5f * k, x(14.5f), 18.5f * k); lineTo(x(10f), 18.5f * k)
        }, color, style = pen,
    )
}
