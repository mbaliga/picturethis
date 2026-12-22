package com.asoc.picturethis.core

import kotlin.math.abs
import kotlin.math.roundToInt

/** How a value is laid out around a lens: a number of clicks, how far apart they sit, and what is engraved. */
class Scale(
    val steps: Int,
    val major: Int,
    /** Degrees between two clicks. */
    val pitch: Float,
    val text: (Int) -> String,
    val mark: (Int) -> String = { "" },
)

/** Brush settings. They belong to the hand, not to the picture, so they are not part of the scene or of undo. */
data class Tools(val brush: Float = 0.35f, val hold: Float = 0.6f)

data class Bench(val scene: Scene, val tools: Tools = Tools())

class Ring(
    val id: String,
    val name: String,
    val scale: Scale,
    val get: (Bench) -> Int,
    val set: (Bench, Int) -> Bench,
)

/** What a finger does on the picture while a lens is in use. */
enum class Touch { MOVE_LIGHT, SET_FOCUS, PAINT_SUBJECT, PAINT_PROTECT, MOVE_GROUND, NONE }

/** The lenses of the scene editor and the rings each one carries. */
enum class Lens(val title: String, val touch: Touch, val about: String) {
    LIGHT(
        "Light", Touch.MOVE_LIGHT,
        "Puts a moon or a sun in the sky. Drag it across the picture; it can sit outside the frame. " +
            "The light on the scene is worked out from where the light stands, not from real surfaces, so it is approximate. " +
            "Whatever you paint with the Subject lens stands in front of it.",
    ),
    FOCUS(
        "Focus", Touch.SET_FOCUS,
        "Moves the focus and opens the lens after the shot. Tap the picture where it should be sharp. " +
            "Depth comes from your horizon line and the subject you paint, not from a measurement. " +
            "Focus can blur what is sharp. It cannot sharpen what the camera missed.",
    ),
    SUBJECT(
        "Subject", Touch.PAINT_SUBJECT,
        "Paint the thing that stands on its own: a person, a post, a cup. It then holds its own focus, " +
            "blocks the moon and casts the shadow. Edge makes the brush keep to the colour you start on.",
    ),
    SHADOW(
        "Shadow", Touch.MOVE_GROUND,
        "Casts the subject's shadow away from the light. Set two lines: the horizon, and the foot, where the subject " +
            "touches the ground. The shape is right for flat ground and an upright subject, and approximate for anything else.",
    ),
    AIR(
        "Air", Touch.NONE,
        "Hour takes the picture from the time you shot it to night. Haze thickens with distance. " +
            "Stars show only in dark sky above the horizon line.",
    ),
    GLASS(
        "Glass", Touch.NONE,
        "A tinted glass over the whole picture. Turn the look, then how strong it is.",
    ),
    PROTECT(
        "Protect", Touch.PAINT_PROTECT,
        "Paint what must not change. Those pixels are copied from your original after every other step. " +
            "PNG keeps them exactly. JPEG compresses the file, so its pixels can shift slightly.",
    );

    val rings: List<Ring> get() = Rings.of(this)
}

object Rings {
    private fun percent(name: (Int) -> String = { "$it" }) = Scale(101, 10, 2.7f, name) { "$it" }
    private fun signed(name: (Int) -> String = { signedText(it - 50) }) = Scale(101, 10, 2.7f, name) { signedText(it - 50) }
    private fun signedText(v: Int) = if (v > 0) "+$v" else if (v < 0) "−${-v}" else "0"
    private fun stops(vararg names: String) = Scale(names.size, 1, 34f, { names[it] }, { names[it] })
    private fun p(v: Float) = (v * 100f).roundToInt()

    private fun unit(id: String, name: String, scale: Scale = percent(), get: (Scene) -> Float, set: (Scene, Float) -> Scene) =
        Ring(id, name, scale, { p(get(it.scene)) }, { b, i -> b.copy(scene = set(b.scene, i / 100f)) })

    private fun balance(id: String, name: String, get: (Scene) -> Float, set: (Scene, Float) -> Scene) =
        Ring(id, name, signed(), { (get(it.scene) * 50f).roundToInt() + 50 }, { b, i -> b.copy(scene = set(b.scene, (i - 50) / 50f)) })

    private val horizon = unit("horizon", "horizon", get = { it.ground.horizon }) { s, v -> s.copy(ground = s.ground.copy(horizon = v)) }
    private val foot = unit("foot", "foot", get = { it.ground.foot }) { s, v -> s.copy(ground = s.ground.copy(foot = v)) }
    private val brush = Ring(
        "brush", "brush", percent { if (it == 0) "fine" else "$it" }, { p(it.tools.brush) }, { b, i -> b.copy(tools = b.tools.copy(brush = i / 100f)) },
    )

    private fun place(id: String, name: String, get: (Scene) -> Float, set: (Scene, Float) -> Scene) = Ring(
        id, name, Scale(201, 10, 2.7f, { "${it - 50}" }, { "${it - 50}" }),
        { p(get(it.scene)) + 50 }, { b, i -> b.copy(scene = set(b.scene, (i - 50) / 100f)) },
    )

    private val table: Map<Lens, List<Ring>> = mapOf(
        Lens.LIGHT to listOf(
            Ring("source", "source", stops("off", "moon", "sun"), { it.scene.light.kind.ordinal }) { b, i ->
                b.copy(scene = b.scene.copy(light = b.scene.light.copy(kind = LightKind.entries[i])))
            },
            unit("strength", "strength", get = { it.light.strength }) { s, v -> s.copy(light = s.light.copy(strength = v)) },
            balance("warmth", "warmth", { it.light.warmth }) { s, v -> s.copy(light = s.light.copy(warmth = v)) },
            unit("size", "size", get = { it.light.size }) { s, v -> s.copy(light = s.light.copy(size = v)) },
            Ring("phase", "phase", Scale(29, 7, 9f, ::phaseText) { "$it" }, { (it.scene.light.phase * 28f).roundToInt() }) { b, i ->
                b.copy(scene = b.scene.copy(light = b.scene.light.copy(phase = i / 28f)))
            },
            place("across", "across", { it.light.x }) { s, v -> s.copy(light = s.light.copy(x = v)) },
            place("down", "down", { it.light.y }) { s, v -> s.copy(light = s.light.copy(y = v)) },
        ),
        Lens.FOCUS to listOf(
            unit("focus", "focus", percent { if (it == 0) "far" else if (it == 100) "near" else "$it" }, { it.optics.focus }) { s, v ->
                s.copy(optics = s.optics.copy(focus = v))
            },
            unit("opening", "opening", percent { if (it == 0) "as shot" else "$it" }, { it.optics.opening }) { s, v ->
                s.copy(optics = s.optics.copy(opening = v))
            },
            Ring("shape", "shape", stops("round", "six", "heart", "star"), { it.scene.optics.shape.ordinal }) { b, i ->
                b.copy(scene = b.scene.copy(optics = b.scene.optics.copy(shape = ApertureShape.entries[i])))
            },
            Ring("turn", "turn", Scale(73, 6, 5f, { "${it * 5}°" }, { "${it * 5}" }), { (it.scene.optics.turn / 5f).roundToInt() }) { b, i ->
                b.copy(scene = b.scene.copy(optics = b.scene.optics.copy(turn = i * 5f)))
            },
            unit("sparkle", "sparkle", get = { it.optics.sparkle }) { s, v -> s.copy(optics = s.optics.copy(sparkle = v)) },
            unit("stretch", "stretch", get = { it.optics.stretch }) { s, v -> s.copy(optics = s.optics.copy(stretch = v)) },
            Ring("depth", "depth", stops("ground", "backdrop"), { it.scene.ground.depth.ordinal }) { b, i ->
                b.copy(scene = b.scene.copy(ground = b.scene.ground.copy(depth = DepthShape.entries[i])))
            },
            horizon,
        ),
        Lens.SUBJECT to listOf(
            brush,
            Ring("edge", "edge", percent { if (it == 0) "free" else "$it" }, { p(it.tools.hold) }) { b, i -> b.copy(tools = b.tools.copy(hold = i / 100f)) },
            foot,
        ),
        Lens.SHADOW to listOf(
            unit("shadow", "shadow", percent { if (it == 0) "off" else "$it" }, { it.shadow.strength }) { s, v -> s.copy(shadow = s.shadow.copy(strength = v)) },
            unit("softness", "softness", get = { it.shadow.softness }) { s, v -> s.copy(shadow = s.shadow.copy(softness = v)) },
            horizon,
            foot,
        ),
        Lens.AIR to listOf(
            unit("hour", "hour", Scale(101, 25, 2.7f, ::hourText) { listOf("shot", "gold", "dusk", "blue", "night")[it / 25] }, { it.air.hour }) { s, v ->
                s.copy(air = s.air.copy(hour = v))
            },
            unit("haze", "haze", get = { it.air.haze }) { s, v -> s.copy(air = s.air.copy(haze = v)) },
            unit("stars", "stars", get = { it.air.stars }) { s, v -> s.copy(air = s.air.copy(stars = v)) },
        ),
        Lens.GLASS to listOf(
            Ring("look", "look", stops("clear", "silver", "amber", "cobalt", "ember", "linen", "moss"), { it.scene.glass.look.ordinal }) { b, i ->
                b.copy(scene = b.scene.copy(glass = b.scene.glass.copy(look = Look.entries[i])))
            },
            unit("strength", "strength", get = { it.glass.depth }) { s, v -> s.copy(glass = s.glass.copy(depth = v)) },
            Ring("exposure", "exposure", Scale(41, 5, 6f, { evText(it - 20, 10) }, { evText(it - 20, 10) }), { (it.scene.glass.exposure * 10f).roundToInt() + 20 }) { b, i ->
                b.copy(scene = b.scene.copy(glass = b.scene.glass.copy(exposure = (i - 20) / 10f)))
            },
            balance("contrast", "contrast", { it.glass.contrast }) { s, v -> s.copy(glass = s.glass.copy(contrast = v)) },
            unit("vignette", "vignette", get = { it.glass.vignette }) { s, v -> s.copy(glass = s.glass.copy(vignette = v)) },
            unit("grain", "grain", get = { it.glass.grain }) { s, v -> s.copy(glass = s.glass.copy(grain = v)) },
        ),
        Lens.PROTECT to listOf(brush),
    )

    fun of(lens: Lens): List<Ring> = table.getValue(lens)

    /** [n] parts of [per] to a stop, as photographers write it: +0.7, 0, −1.3. */
    fun evText(n: Int, per: Int): String {
        if (n == 0) return "0"
        val t = (abs(n) * 10f / per).roundToInt()
        return (if (n > 0) "+" else "−") + "${t / 10}.${t % 10}"
    }

    private fun phaseText(i: Int) = when (i) {
        0, 28 -> "new"
        7 -> "first quarter"
        14 -> "full"
        21 -> "last quarter"
        else -> "day $i"
    }

    private fun hourText(i: Int) = when {
        i == 0 -> "as shot"
        i < 38 -> "golden $i"
        i < 63 -> "dusk $i"
        i < 88 -> "blue $i"
        else -> "night $i"
    }
}
