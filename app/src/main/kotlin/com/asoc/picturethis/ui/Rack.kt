package com.asoc.picturethis.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.asoc.picturethis.LocalFeel
import com.asoc.picturethis.core.Scale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/** The glass takes up this share of a lens; the ring around it is what turns. */
const val GLASS = 0.56f

/**
 * A rack of lenses seen from the front. The middle one is mounted: turn its ring to change [value], tap its glass
 * for [onGlass]. Swipe the glass, or tap a neighbour, to swap lenses.
 */
@Composable
fun Rack(
    count: Int,
    index: Int,
    onIndex: (Int) -> Unit,
    lensName: (Int) -> String,
    scale: Scale,
    ringName: String,
    value: Int,
    onTurn: (Int) -> Unit,
    onTurnEnd: () -> Unit,
    glassLabel: String,
    onGlass: () -> Unit,
    diameter: Dp,
    modifier: Modifier = Modifier,
    glassEnabled: Boolean = true,
    glass: DrawScope.(i: Int, centre: Offset, radius: Float, alpha: Float) -> Unit,
) {
    val skin = LocalSkin.current
    val feel = LocalFeel.current
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer(64)
    val position = remember { Animatable(index.toFloat()) }
    LaunchedEffect(index) { if (abs(position.targetValue - index) > 0.01f) position.animateTo(index.toFloat(), spring(0.78f, 420f)) }

    // Where the ring stands, in clicks. Follows the finger exactly, then settles on a click.
    val ring = remember(ringName, scale, index) { Animatable(value.toFloat()) }
    var turning by remember(ringName, index) { mutableStateOf(false) }
    LaunchedEffect(value, turning, ringName, index) { if (!turning && abs(ring.value - value) > 0.001f) ring.animateTo(value.toFloat(), spring(0.7f, Spring.StiffnessMediumLow)) }
    var pressed by remember { mutableFloatStateOf(0f) }

    val now by rememberUpdatedState(value)
    val turn by rememberUpdatedState(onTurn)
    val turnEnd by rememberUpdatedState(onTurnEnd)
    val pick by rememberUpdatedState(onIndex)
    val tapGlass by rememberUpdatedState(onGlass)
    val glassOn by rememberUpdatedState(glassEnabled)

    BoxWithConstraints(modifier.fillMaxWidth().height(diameter)) {
        val d = with(LocalDensity.current) { diameter.toPx() }
        val spacing = d * 0.93f
        Canvas(
            Modifier.fillMaxWidth().height(diameter).pointerInput(count, index, ringName, scale, d) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val centre = Offset(size.width / 2f, d / 2f)
                    val r = d / 2f
                    val from = down.position - centre
                    val reach = hypot(from.x, from.y)
                    val slop = viewConfiguration.touchSlop
                    if (reach in r * (GLASS + 0.02f)..r * 1.12f) {
                        // On the ring: turn it.
                        down.consume()
                        turning = true
                        var pos = now.toFloat()
                        var last = now
                        var angle = atan2(from.y, from.x)
                        var atEnd = false
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            val p = c.position - centre
                            if (hypot(p.x, p.y) > r * 0.12f) {
                                val a = atan2(p.y, p.x)
                                var delta = a - angle
                                if (delta > PI) delta -= (2 * PI).toFloat()
                                if (delta < -PI) delta += (2 * PI).toFloat()
                                angle = a
                                pos = (pos - delta * 180f / PI.toFloat() / scale.pitch)
                                val limit = (scale.steps - 1).toFloat()
                                if (pos < 0f || pos > limit) { if (!atEnd) { atEnd = true; feel.stop() } } else atEnd = false
                                pos = pos.coerceIn(0f, limit)
                                scope.launch { ring.snapTo(pos) }
                                val click = pos.roundToInt()
                                if (click != last) { last = click; feel.tick(click % scale.major == 0); turn(click) }
                            }
                            c.consume()
                        }
                        turning = false
                        turnEnd()
                    } else {
                        val inGlass = reach < r * (GLASS + 0.02f)
                        if (inGlass && glassOn) pressed = 1f
                        var moved = false
                        var dx = 0f
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            dx = c.position.x - down.position.x
                            if (!c.pressed) break
                            if (abs(dx) > slop && count > 1) {
                                moved = true; pressed = 0f
                                val t = (index - dx / spacing).coerceIn(-0.25f, count - 0.75f)
                                scope.launch { position.snapTo(t) }
                                c.consume()
                            }
                        }
                        pressed = 0f
                        val next = when {
                            moved -> (index - (dx / spacing * 1.6f).roundToInt().coerceIn(-1, 1)).coerceIn(0, count - 1)
                            inGlass -> index
                            from.x > 0 -> minOf(count - 1, index + 1)
                            else -> maxOf(0, index - 1)
                        }
                        if (!moved && inGlass && glassOn) tapGlass()
                        else if (next != index) { feel.swap(); pick(next) }
                        else if (moved) scope.launch { position.animateTo(index.toFloat(), spring(0.78f, 420f)) }
                    }
                }
            },
        ) {
            val centre = Offset(size.width / 2f, d / 2f)
            val first = (position.value - 2.2f).toInt().coerceAtLeast(0)
            for (i in first..minOf(count - 1, (position.value + 2.2f).toInt() + 1)) {
                val away = i - position.value
                val far = abs(away)
                if (far > 1.9f) continue
                val near = (1f - far).coerceIn(0f, 1f)
                val k = 1f - 0.2f * far.coerceAtMost(1f)
                val at = Offset(centre.x + away * spacing, centre.y + (1f - k) * d * 0.06f)
                val r = d / 2f * k
                val fade = 1f - 0.55f * far.coerceAtMost(1f)
                barrel(skin, at, r, fade, if (i == index) ring.value * scale.pitch else 0f)
                if (i == index && near > 0.02f) engraving(skin, measurer, at, r, scale, ring.value, near)
                glassBase(skin, at, r * GLASS, fade)
                glass(i, at, r * GLASS * (1f - 0.03f * if (i == index) pressed else 0f), fade)
                glassShine(skin, at, r * GLASS, fade)
                if (i == index) indexMark(skin, at, r, near)
            }
        }
        // The same controls for TalkBack, switch access and tests.
        Box(
            Modifier.size(diameter).align(Alignment.Center).testTag("ring").semantics {
                contentDescription = "${lensName(index)} lens, $ringName ring"
                stateDescription = scale.text(value)
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 0f..(scale.steps - 1f), maxOf(0, scale.steps - 2))
                setProgress { v -> val n = v.roundToInt().coerceIn(0, scale.steps - 1); if (n == value) false else { onTurn(n); onTurnEnd(); true } }
            },
        )
        Box(
            Modifier.size(diameter * GLASS).align(Alignment.Center).testTag("glass").semantics {
                contentDescription = glassLabel
                role = Role.Button
                if (glassEnabled) onClick { onGlass(); true } else disabled()
            },
        )
        if (index > 0) Neighbour(lensName(index - 1), diameter, -spacing) { feel.swap(); onIndex(index - 1) }
        if (index < count - 1) Neighbour(lensName(index + 1), diameter, spacing) { feel.swap(); onIndex(index + 1) }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.Neighbour(name: String, diameter: Dp, shift: Float, onPick: () -> Unit) {
    val x = with(LocalDensity.current) { (shift * 0.72f).toDp() }
    Box(
        Modifier.offset(x = x).size(48.dp).align(Alignment.Center).semantics {
            contentDescription = "Swap to $name lens"
            role = Role.Button
            onClick { onPick(); true }
        },
    )
}

private fun on(c: Offset, r: Float, degrees: Float): Offset {
    val a = (degrees - 90f) * PI.toFloat() / 180f
    return Offset(c.x + r * cos(a), c.y + r * sin(a))
}

/** How visible the engraving is by its angle from the top: it sinks away round the sides. */
private fun sunk(degrees: Float): Float {
    val a = abs(((degrees % 360f) + 540f) % 360f - 180f)
    return (1f - ((a - 30f) / 95f).coerceIn(0f, 1f)).let { it * it }
}

private fun DrawScope.barrel(skin: Skin, c: Offset, r: Float, alpha: Float, turned: Float) {
    if (!skin.metal) {
        // Grip: fine teeth that move with the ring.
        val n = 120
        for (i in 0 until n) {
            val a = i * 360f / n + turned.mod(3f) * -1f
            val v = 0.10f + 0.34f * sunk(a)
            drawLine(skin.ink.copy(alpha = v * alpha), on(c, r * 0.985f, a), on(c, r * 0.955f, a), 1.dp.toPx())
        }
        return
    }
    drawCircle(Brush.radialGradient(0.90f to Color.Black.copy(alpha = 0.55f * alpha), 1f to Color.Transparent, center = Offset(c.x, c.y + r * 0.05f), radius = r * 1.13f), r * 1.13f, Offset(c.x, c.y + r * 0.05f))
    val steel = Brush.sweepGradient(
        0f to Color(0xFF5B544D), 0.10f to Color(0xFF2B2724), 0.25f to Color(0xFF3B3632), 0.40f to Color(0xFF24211E), 0.52f to Color(0xFF6B635B),
        0.63f to Color(0xFFC2B8AB), 0.72f to Color(0xFF7D746A), 0.80f to Color(0xFFD9CFC2), 0.90f to Color(0xFF6B635B), 1f to Color(0xFF5B544D), center = c,
    )
    drawCircle(steel, r, c, alpha = alpha)
    val n = 90
    for (i in 0 until n) {
        val a = i * 4f - turned.mod(4f)
        drawLine(Color.Black.copy(alpha = 0.55f * alpha), on(c, r * 0.995f, a), on(c, r * 0.925f, a), 2.2.dp.toPx())
        drawLine(Color.White.copy(alpha = 0.16f * alpha), on(c, r * 0.99f, a + 1.3f), on(c, r * 0.93f, a + 1.3f), 0.8.dp.toPx())
    }
    drawCircle(Brush.verticalGradient(listOf(Color(0xFF0E0D0C), Color(0xFF211D1A)), c.y - r, c.y + r), r * 0.915f, c, alpha = alpha)
    drawCircle(Color.White.copy(alpha = 0.14f * alpha), r * 0.915f, c, style = Stroke(1.dp.toPx()))
}

private fun DrawScope.engraving(skin: Skin, measurer: TextMeasurer, c: Offset, r: Float, scale: Scale, pos: Float, alpha: Float) {
    val outer = if (skin.metal) r * 0.895f else r * 0.93f
    val reach = 150f / scale.pitch
    val from = maxOf(0, (pos - reach).toInt()); val to = minOf(scale.steps - 1, (pos + reach).toInt() + 1)
    val thin = scale.pitch < 4f
    for (i in from..to) {
        val a = (i - pos) * scale.pitch
        val v = sunk(a) * alpha
        if (v < 0.02f) continue
        val major = i % scale.major == 0
        val long = if (major) 0.075f else 0.038f
        val near = (1f - abs(i - pos)).coerceIn(0f, 1f)
        val tone = if (major) 0.95f else if (thin) 0.42f else 0.55f
        val color = skin.ink.copy(alpha = (tone + (1f - tone) * near) * v)
        drawLine(color, on(c, outer, a), on(c, outer - r * long, a), (if (major) 1.6.dp else 1.dp).toPx(), StrokeCap.Round)
        if (major) {
            val word = scale.mark(i)
            if (word.isNotEmpty()) {
                val t: TextLayoutResult = measurer.measure(
                    word, TextStyle(fontSize = (if (r < 84.dp.toPx()) 10 else 12).sp, fontFamily = Engraved, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false,
                )
                rotate(a, c) {
                    val at = Offset(c.x - t.size.width / 2f, c.y - outer + r * 0.105f)
                    if (skin.metal) drawText(t, Color.Black.copy(alpha = 0.8f * v), at + Offset(0f, 1.dp.toPx()))
                    drawText(t, (if (near > 0.5f) skin.accent else skin.ink).copy(alpha = v), at)
                }
            }
        }
    }
}

private fun DrawScope.indexMark(skin: Skin, c: Offset, r: Float, alpha: Float) {
    val top = c.y - r
    drawLine(skin.accent.copy(alpha = alpha), Offset(c.x, top + r * 0.005f), Offset(c.x, top + r * 0.085f), 2.4.dp.toPx(), StrokeCap.Round)
}

private fun DrawScope.glassBase(skin: Skin, c: Offset, r: Float, alpha: Float) {
    if (skin.metal) {
        drawCircle(Brush.verticalGradient(listOf(Color.Black, Color(0xFF6E655C)), c.y - r * 1.05f, c.y + r * 1.05f), r * 1.045f, c, alpha = alpha)
        drawCircle(Color(0xFF070608), r, c, alpha = alpha)
    } else {
        drawCircle(Color(0xFF050605), r, c, alpha = alpha)
    }
}

/** Light on the front element: a rim and the coloured reflections a coated lens shows. */
private fun DrawScope.glassShine(skin: Skin, c: Offset, r: Float, alpha: Float) {
    val k = if (skin.metal) 1f else 0.55f
    drawCircle(Brush.radialGradient(0.55f to Color.Transparent, 1f to Color(0xFF7B5CC8).copy(alpha = 0.22f * k * alpha), center = c, radius = r), r, c)
    drawCircle(
        Brush.radialGradient(listOf(Color(0xFF8FE3C0).copy(alpha = 0.20f * k * alpha), Color.Transparent), Offset(c.x - r * 0.42f, c.y - r * 0.5f), r * 0.62f),
        r, c,
    )
    val pen = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round)
    val q = r * 0.9f
    drawArc(Color.White.copy(alpha = 0.34f * k * alpha), 200f, 62f, false, Offset(c.x - q, c.y - q), Size(q * 2, q * 2), style = pen)
    drawCircle(skin.ink.copy(alpha = (if (skin.metal) 0.12f else 0.30f) * alpha), r, c, style = Stroke(1.dp.toPx()))
}
