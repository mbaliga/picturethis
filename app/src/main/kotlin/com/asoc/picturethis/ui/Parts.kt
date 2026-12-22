package com.asoc.picturethis.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A row of plain words. The chosen one is brighter, heavier and has a short tick under it, so it never depends on
 * colour. Scrolls when it does not fit, and keeps the chosen word in view.
 */
@Composable
fun Words(words: List<String>, chosen: Int, onChoose: (Int) -> Unit, modifier: Modifier = Modifier, size: Int = 14, tag: String = "word", describe: (String) -> String = { it }) {
    val skin = LocalSkin.current
    val scroll = rememberScrollState()
    val middles = remember(words) { mutableStateMapOf<Int, Float>() }
    BoxWithConstraints(modifier.fillMaxWidth().fadeSides(scroll), contentAlignment = Alignment.Center) {
        val half = with(LocalDensity.current) { maxWidth.toPx() / 2f }
        val target = middles[chosen]
        LaunchedEffect(chosen, target, scroll.maxValue) { if (target != null && scroll.maxValue in 1 until Int.MAX_VALUE) scroll.animateScrollTo((target - half).toInt().coerceIn(0, scroll.maxValue)) }
        Row(Modifier.horizontalScroll(scroll).widthIn(min = maxWidth).padding(horizontal = 12.dp), Arrangement.Center, Alignment.CenterVertically) {
            words.forEachIndexed { i, w ->
                Word(w, i == chosen, { onChoose(i) }, Modifier.onGloballyPositioned { middles[i] = it.positionInParent().x + it.size.width / 2f }, size, "$tag-$w", describe(w))
            }
        }
    }
}

@Composable
fun Word(text: String, chosen: Boolean, onTap: () -> Unit, modifier: Modifier = Modifier, size: Int = 14, tag: String = "word-$text", label: String = text, color: Color? = null) {
    val skin = LocalSkin.current
    val mark by animateFloatAsState(if (chosen) 1f else 0f, label = "mark")
    Box(
        modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .selectable(chosen, remember { MutableInteractionSource() }, null, role = Role.Tab, onClick = onTap)
            .testTag(tag).semantics(mergeDescendants = true) { contentDescription = label }
            .drawBehind {
                if (mark > 0f) {
                    val y = this.size.height / 2f + size.sp.toPx() * 1.0f
                    drawLine(skin.accent.copy(alpha = mark), Offset(center.x - 5.dp.toPx() * mark, y), Offset(center.x + 5.dp.toPx() * mark, y), 2.dp.toPx(), StrokeCap.Round)
                }
            }.padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Say(text, Modifier.clearAndSetSemantics { }, color ?: if (chosen) skin.ink else skin.soft, size, if (chosen) FontWeight.Medium else FontWeight.Normal, lines = 1)
    }
}

/** A word that does something, as opposed to one that is chosen. */
@Composable
fun Do(text: String, onTap: () -> Unit, modifier: Modifier = Modifier, strong: Boolean = false, size: Int = 14, label: String = text) {
    val skin = LocalSkin.current
    Tap(label, onTap, modifier.testTag("do-$text")) {
        Say(text, Modifier.padding(horizontal = 11.dp).clearAndSetSemantics { }, if (strong) skin.accent else skin.ink, size, if (strong) FontWeight.Medium else FontWeight.Normal, lines = 1)
    }
}

private fun Modifier.fadeSides(scroll: ScrollState) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val w = 26.dp.toPx()
    if (scroll.value > 0) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, w), size = size.copy(width = w), blendMode = BlendMode.DstIn)
    if (scroll.value < scroll.maxValue && scroll.maxValue != Int.MAX_VALUE) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - w, size.width), Offset(size.width - w, 0f), size.copy(width = w), blendMode = BlendMode.DstIn)
}

/** The value under the index mark, with a step to either side for anyone who would rather tap than turn. */
@Composable
fun Reading(text: String, onLess: () -> Unit, onMore: () -> Unit, name: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val skin = LocalSkin.current
    Row(modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
        Tap("Less $name", onLess, Modifier.testTag("less"), enabled = enabled) { Say("−", Modifier.clearAndSetSemantics { }, skin.soft, 20, engraved = true) }
        Say(
            text, Modifier.widthIn(min = 116.dp).testTag("reading").semantics { contentDescription = "$name $text"; liveRegion = LiveRegionMode.Polite },
            skin.ink, 22, FontWeight.Medium, TextAlign.Center, engraved = true, lines = 1,
        )
        Tap("More $name", onMore, Modifier.testTag("more"), enabled = enabled) { Say("+", Modifier.clearAndSetSemantics { }, skin.soft, 20, engraved = true) }
    }
}
