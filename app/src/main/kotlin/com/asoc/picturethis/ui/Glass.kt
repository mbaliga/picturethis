package com.asoc.picturethis.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.asoc.picturethis.core.Aperture
import com.asoc.picturethis.core.ApertureShape
import com.asoc.picturethis.core.LightKind
import com.asoc.picturethis.core.Look
import com.asoc.picturethis.core.Scene
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** What you see when you look into each lens. Each picture is driven by the values, so the glass is also the read-out. */

private fun disc(c: Offset, r: Float) = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }

/** Seven blades around an opening. [open] runs from 0, shut, to 1. */
fun DrawScope.iris(c: Offset, r: Float, open: Float, blade: Color, edge: Color, alpha: Float, turn: Float = 0f) {
    val n = 7
    val inner = r * (0.015f + 0.80f * open.coerceIn(0f, 1f))
    val spin = turn + 34f * (1f - open)
    val pts = List(n) {
        val a = (it * 360f / n + spin) * PI.toFloat() / 180f
        Offset(c.x + inner * cos(a), c.y + inner * sin(a))
    }
    val hole = Path().apply { pts.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }
    val ring = Path().apply { op(disc(c, r * 0.955f), hole, PathOperation.Difference) }
    drawPath(ring, Brush.linearGradient(listOf(blade, blade.copy(alpha = 0.55f)), Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r)), alpha = alpha)
    clipPath(ring) {
        for (i in 0 until n) {
            val p = pts[i]; val q = pts[(i + 1) % n]
            val d = q - p
            val len = d.getDistance().coerceAtLeast(0.01f)
            drawLine(edge.copy(alpha = edge.alpha * alpha), p, p + d * (2.2f * r / len), 1.dp.toPx())
        }
    }
    drawPath(hole, edge.copy(alpha = edge.alpha * alpha), style = Stroke(1.2.dp.toPx()))
}

/** The virtual opening: its real outline, as wide as it is open, on dark blades. */
fun DrawScope.opening(skin: Skin, s: Scene, c: Offset, r: Float, alpha: Float) {
    val o = s.optics
    if (o.shape == ApertureShape.ROUND && o.stretch == 0f) {
        iris(c, r, 0.12f + 0.88f * o.opening, bladeOf(skin), skin.ink.copy(alpha = 0.55f), alpha, o.turn)
        return
    }
    val pts = Aperture.outline(o.shape, o.turn, o.stretch)
    val k = r * (0.10f + 0.52f * o.opening)
    val hole = Path().apply { for (i in pts.indices step 2) { val x = c.x + pts[i] * k; val y = c.y + pts[i + 1] * k; if (i == 0) moveTo(x, y) else lineTo(x, y) }; close() }
    val plate = Path().apply { op(disc(c, r * 0.955f), hole, PathOperation.Difference) }
    drawPath(plate, Brush.linearGradient(listOf(bladeOf(skin), bladeOf(skin).copy(alpha = 0.55f)), Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r)), alpha = alpha)
    drawPath(hole, skin.ink.copy(alpha = 0.85f * alpha), style = Stroke(1.4.dp.toPx()))
}

fun bladeOf(skin: Skin) = if (skin.metal) Color(0xFF3A342F) else Color(0xFF2A302B)

private fun lightColor(s: Scene): Color {
    val w = s.light.warmth
    val base = if (s.light.kind == LightKind.SUN) Triple(1f, 0.86f, 0.62f) else Triple(0.86f, 0.92f, 1f)
    return Color((base.first * (1f + 0.2f * w)).coerceIn(0f, 1f), base.second, (base.third * (1f - 0.4f * w)).coerceIn(0f, 1f))
}

/** The moon at its phase, or the sun, or an empty lens. */
fun DrawScope.lightGlass(skin: Skin, s: Scene, c: Offset, r: Float, alpha: Float) {
    val body = r * (0.24f + 0.34f * s.light.size)
    val color = lightColor(s)
    when (s.light.kind) {
        LightKind.NONE -> drawCircle(skin.soft.copy(alpha = 0.55f * alpha), r * 0.36f, c, style = Stroke(1.2.dp.toPx()))
        LightKind.SUN -> {
            val glow = body * (1.5f + 1.3f * s.light.strength)
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.75f * alpha), color.copy(alpha = 0.16f * alpha), Color.Transparent), c, glow), glow.coerceAtMost(r), c)
            drawCircle(color.copy(alpha = alpha), body, c)
        }
        LightKind.MOON -> {
            val glow = (body * (1.2f + 0.9f * s.light.strength)).coerceAtMost(r)
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.32f * alpha), Color.Transparent), c, glow), glow, c)
            drawCircle(color.copy(alpha = 0.10f * alpha), body, c)
            drawPath(phase(c, body, s.light.phase), color.copy(alpha = (0.6f + 0.4f * s.light.strength) * alpha))
        }
    }
}

/** The lit part of a moon. [t] is 0 new, 0.5 full, 1 new again. */
private fun phase(c: Offset, r: Float, t: Float): Path = Path().apply {
    val waxing = t < 0.5f
    val k = cos(t * 2f * PI.toFloat())
    val n = 40
    val side = if (waxing) 1f else -1f
    for (i in 0..n) { val a = PI.toFloat() * i / n; val x = c.x + side * r * sin(a); val y = c.y - r * cos(a); if (i == 0) moveTo(x, y) else lineTo(x, y) }
    for (i in n downTo 0) { val a = PI.toFloat() * i / n; lineTo(c.x + side * r * k * sin(a), c.y - r * cos(a)) }
    close()
}

/** A stick on flat ground, with the shadow the present light would give it. */
fun DrawScope.shadowGlass(skin: Skin, s: Scene, c: Offset, r: Float, alpha: Float) = clipPath(disc(c, r * 0.95f)) {
    val horizon = c.y - r * 0.05f
    val foot = Offset(c.x, c.y + r * 0.30f)
    val top = Offset(c.x, c.y - r * 0.34f)
    drawLine(skin.soft.copy(alpha = 0.6f * alpha), Offset(c.x - r, horizon), Offset(c.x + r, horizon), 1.dp.toPx())
    val on = s.light.kind != LightKind.NONE && s.light.y < s.ground.horizon
    if (on && s.shadow.strength > 0f) {
        val light = Offset(c.x + (s.light.x - 0.5f) * r * 1.7f, horizon - (s.ground.horizon - s.light.y) * r * 1.7f - r * 0.32f)
        val under = Offset(light.x, horizon)
        // Same construction as the renderer: light through the top, and the point under the light through the foot.
        val gap = (top.y - light.y) - (foot.y - horizon)
        val t = if (gap <= 1f) 6f else ((horizon - light.y) / gap).coerceIn(1f, 6f)
        val tip = under + (foot - under) * t
        val wide = r * (0.03f + 0.10f * s.shadow.softness)
        drawPath(
            Path().apply { moveTo(foot.x - wide * 0.6f, foot.y); lineTo(foot.x + wide * 0.6f, foot.y); lineTo(tip.x + wide * t.coerceAtMost(3f), tip.y); lineTo(tip.x - wide * t.coerceAtMost(3f), tip.y); close() },
            skin.ink.copy(alpha = (0.15f + 0.5f * s.shadow.strength) * alpha),
        )
    }
    drawLine(skin.ink.copy(alpha = alpha), foot, top, 3.dp.toPx(), StrokeCap.Round)
}

/** A slice of sky at the chosen hour. */
fun DrawScope.airGlass(s: Scene, c: Offset, r: Float, alpha: Float) = clipPath(disc(c, r * 0.95f)) {
    val t = s.air.hour
    val skies = listOf(
        Triple(0f, Color(0xFF6E9FC4), Color(0xFFD3DEE0)), Triple(0.28f, Color(0xFF7C88A0), Color(0xFFF2B872)), Triple(0.52f, Color(0xFF3C3A5E), Color(0xFFD9755E)),
        Triple(0.75f, Color(0xFF121F42), Color(0xFF3F5C8F)), Triple(1f, Color(0xFF03050B), Color(0xFF101A30)),
    )
    val i = skies.indexOfLast { it.first <= t }.coerceIn(0, 3)
    val k = ((t - skies[i].first) / (skies[i + 1].first - skies[i].first)).coerceIn(0f, 1f)
    val high = androidx.compose.ui.graphics.lerp(skies[i].second, skies[i + 1].second, k)
    val low = androidx.compose.ui.graphics.lerp(skies[i].third, skies[i + 1].third, k)
    drawRect(Brush.verticalGradient(listOf(high, low), c.y - r, c.y + r * 0.55f), Offset(c.x - r, c.y - r), Size(r * 2, r * 2), alpha = alpha * 0.92f)
    if (s.air.haze > 0f) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.7f * s.air.haze * alpha)), c.y - r * 0.5f, c.y + r * 0.6f), Offset(c.x - r, c.y - r), Size(r * 2, r * 2))
    if (s.air.stars > 0f) for (n in 0 until 26) {
        val a = n * 2.399963f; val q = r * 0.92f * kotlin.math.sqrt((n + 0.6f) / 26f)
        val p = Offset(c.x + q * cos(a), c.y + q * sin(a))
        if (p.y < c.y + r * 0.35f) drawCircle(Color.White.copy(alpha = s.air.stars * alpha * (0.4f + 0.6f * ((n * 7) % 5) / 4f)), (0.7f + ((n * 3) % 4) * 0.35f).dp.toPx(), p)
    }
}

private fun tintOf(look: Look) = when (look) {
    Look.CLEAR -> Color(0xFFDDE4E2); Look.SILVER -> Color(0xFFA9A9A9); Look.AMBER -> Color(0xFFE79A3C); Look.COBALT -> Color(0xFF3E6FD0)
    Look.EMBER -> Color(0xFFD4472B); Look.LINEN -> Color(0xFFE6D8BC); Look.MOSS -> Color(0xFF6F8F4C)
}

/** The picture seen through the tinted glass. */
fun DrawScope.tintGlass(s: Scene, picture: ImageBitmap?, c: Offset, r: Float, alpha: Float) {
    if (picture != null) through(picture, c, r, 0.5f, 0.5f, minOf(picture.width, picture.height) * 0.5f, alpha * 0.9f)
    val k = if (s.glass.look == Look.CLEAR) 0.05f else 0.12f + 0.38f * s.glass.depth
    drawCircle(Brush.radialGradient(listOf(tintOf(s.glass.look).copy(alpha = k * 0.7f * alpha), tintOf(s.glass.look).copy(alpha = k * alpha)), c, r), r, c)
}

/** A magnified piece of [picture] centred on (u, v), [half] picture pixels from the middle to the rim. */
fun DrawScope.through(picture: ImageBitmap, c: Offset, r: Float, u: Float, v: Float, half: Float, alpha: Float, over: ImageBitmap? = null) = clipPath(disc(c, r)) {
    val k = r / half
    fun put(b: ImageBitmap) {
        val z = k * picture.width / b.width
        drawImage(
            b, IntOffset.Zero, IntSize(b.width, b.height),
            IntOffset((c.x - u * b.width * z).roundToInt(), (c.y - v * b.height * z).roundToInt()),
            IntSize((b.width * z).roundToInt(), (b.height * z).roundToInt()), alpha = alpha, filterQuality = FilterQuality.Medium,
        )
    }
    put(picture)
    over?.let(::put)
}

/** The brush at its present size, held over the subject or the lock. */
fun DrawScope.brushGlass(skin: Skin, size: Float, locked: Boolean, picture: ImageBitmap?, c: Offset, r: Float, alpha: Float) {
    if (picture != null) through(picture, c, r, 0.5f, 0.5f, minOf(picture.width, picture.height) * 0.5f, alpha * 0.28f)
    val b = r * (0.08f + 0.72f * size)
    val lines = Path().apply {
        val step = 6.dp.toPx(); var x = -2 * b
        while (x < 2 * b) { if (locked) { moveTo(c.x + x, c.y - b); lineTo(c.x + x + 2 * b, c.y + b) } else { moveTo(c.x + x + 2 * b, c.y - b); lineTo(c.x + x, c.y + b) }; x += step }
    }
    clipPath(disc(c, b)) { drawPath(lines, (if (locked) skin.accent else skin.ink).copy(alpha = 0.75f * alpha), style = Stroke(1.2.dp.toPx())) }
    drawCircle(skin.ink.copy(alpha = alpha), b, c, style = Stroke(1.6.dp.toPx()))
}
