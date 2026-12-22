package com.asoc.picturethis.ui

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Random

/** The two looks. They share every control, label and gesture; only the surface differs. */
class Skin(
    val metal: Boolean,
    val ground: Color,
    val ink: Color,
    /** Secondary text. Kept at 4.5:1 or better on [ground]. */
    val soft: Color,
    /** Engraving and hairlines that carry no text. */
    val faint: Color,
    val accent: Color,
)

val Oled = Skin(false, Color.Black, Color(0xFFF4F5F2), Color(0xFF9B9F9A), Color(0xFF3B3E3B), Color(0xFF9BE8A4))
val Metal = Skin(true, Color(0xFF1B1816), Color(0xFFF3ECE2), Color(0xFFB0A598), Color(0xFF51483F), Color(0xFFF2A24A))

val LocalSkin = staticCompositionLocalOf { Oled }

/** Engraved numerals: narrow, even width. */
val Engraved = FontFamily(
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Normal),
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Medium),
)

private val grainTile by lazy {
    val r = Random(7)
    Bitmap.createBitmap(IntArray(128 * 128) { val v = r.nextInt(255); (11 shl 24) or (v shl 16) or (v shl 8) or v }, 128, 128, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** The surface behind everything: pure black, or warm charcoal with a trace of grain. */
@Composable
fun Modifier.ground(skin: Skin): Modifier {
    if (!skin.metal) return drawBehind { drawRect(Color.Black) }
    val grain = remember { ShaderBrush(ImageShader(grainTile, TileMode.Repeated, TileMode.Repeated)) }
    return drawBehind {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF26211E), Color(0xFF1B1816), Color(0xFF12100E))))
        drawRect(grain)
    }
}

@Composable
fun Say(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalSkin.current.ink,
    size: Int = 15,
    weight: FontWeight = FontWeight.Normal,
    align: TextAlign = TextAlign.Start,
    engraved: Boolean = false,
    lines: Int = Int.MAX_VALUE,
) = BasicText(
    text, modifier,
    style = TextStyle(
        color = color, fontSize = size.sp, lineHeight = (size * 1.42f).sp, fontWeight = weight, textAlign = align,
        fontFamily = if (engraved) Engraved else FontFamily.Default,
        letterSpacing = if (engraved) 0.02.sp else 0.01.sp,
        fontFeatureSettings = if (engraved) "tnum" else null,
    ),
    maxLines = lines,
)

/** A tap target of at least 48 dp with nothing drawn around it. */
@Composable
fun Tap(label: String, onTap: () -> Unit, modifier: Modifier = Modifier, size: Dp = 48.dp, enabled: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .defaultMinSize(size, size)
            .clickable(remember { MutableInteractionSource() }, null, enabled, role = Role.Button, onClick = onTap)
            .semantics(mergeDescendants = true) { contentDescription = label },
        contentAlignment = Alignment.Center,
        content = content,
    )
}
