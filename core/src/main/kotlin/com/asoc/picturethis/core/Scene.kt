package com.asoc.picturethis.core

/** Which light the person has placed in the picture. */
enum class LightKind { NONE, MOON, SUN }

/** Shape of the opening that out-of-focus points take on. */
enum class ApertureShape { ROUND, HEXAGON, HEART, STAR }

/** GROUND: depth follows a ground plane below the horizon line. BACKDROP: everything but the subject is far away. */
enum class DepthShape { GROUND, BACKDROP }

enum class Look { CLEAR, SILVER, AMBER, COBALT, EMBER, LINEN, MOSS }

/**
 * Positions are normalised to the orientation-corrected, uncropped source: x right, y down, origin top left.
 * A light may sit outside the frame, so its range is wider than 0..1.
 */
data class Light(
    val kind: LightKind = LightKind.NONE,
    val x: Float = 0.72f,
    val y: Float = 0.2f,
    val strength: Float = 0.6f,
    val warmth: Float = 0f,
    val size: Float = 0.35f,
    val phase: Float = 0.5f,
)

/**
 * [focus] is relative nearness (0 = horizon, 1 = bottom edge of the ground), not a distance.
 * [opening] is a relative blur amount. Neither is a physical unit: the depth is shaped by hand.
 */
data class Optics(
    val focus: Float = 0.45f,
    val opening: Float = 0f,
    val shape: ApertureShape = ApertureShape.ROUND,
    val turn: Float = 0f,
    val sparkle: Float = 0.4f,
    val stretch: Float = 0f,
)

data class Ground(
    val horizon: Float = 0.5f,
    val foot: Float = 0.8f,
    val depth: DepthShape = DepthShape.GROUND,
)

data class Shadow(val strength: Float = 0f, val softness: Float = 0.3f)

data class Air(val hour: Float = 0f, val haze: Float = 0f, val stars: Float = 0f)

data class Glass(
    val look: Look = Look.CLEAR,
    val depth: Float = 0.7f,
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val vignette: Float = 0f,
    val grain: Float = 0f,
)

/** Everything the person has set. The photo itself is never part of it. Masks are referred to by id. */
data class Scene(
    val light: Light = Light(),
    val optics: Optics = Optics(),
    val ground: Ground = Ground(),
    val shadow: Shadow = Shadow(),
    val air: Air = Air(),
    val glass: Glass = Glass(),
    val subjectMask: String? = null,
    val protectMask: String? = null,
) {
    val opticsActive: Boolean get() = optics.opening > 0f
    val shadowActive: Boolean
        get() = shadow.strength > 0f && subjectMask != null && light.kind != LightKind.NONE && light.y < ground.horizon

    /** True when the picture would come out exactly as it went in. */
    val isUntouched: Boolean
        get() = light.kind == LightKind.NONE && !opticsActive && air == Air() &&
            (glass.look == Look.CLEAR || glass.depth == 0f) &&
            glass.exposure == 0f && glass.contrast == 0f && glass.vignette == 0f && glass.grain == 0f

    /** Clamps every value into its allowed range. NaN and infinities fall back to the default. */
    fun sane(): Scene {
        val d = Scene()
        fun f(v: Float, lo: Float, hi: Float, def: Float) =
            if (v.isNaN() || v.isInfinite()) def else v.coerceIn(lo, hi)
        return copy(
            light = light.copy(
                x = f(light.x, LIGHT_MIN, LIGHT_MAX, d.light.x),
                y = f(light.y, LIGHT_MIN, LIGHT_MAX, d.light.y),
                strength = f(light.strength, 0f, 1f, d.light.strength),
                warmth = f(light.warmth, -1f, 1f, d.light.warmth),
                size = f(light.size, 0f, 1f, d.light.size),
                phase = f(light.phase, 0f, 1f, d.light.phase),
            ),
            optics = optics.copy(
                focus = f(optics.focus, 0f, 1f, d.optics.focus),
                opening = f(optics.opening, 0f, 1f, d.optics.opening),
                turn = f(optics.turn, 0f, 360f, d.optics.turn),
                sparkle = f(optics.sparkle, 0f, 1f, d.optics.sparkle),
                stretch = f(optics.stretch, 0f, 1f, d.optics.stretch),
            ),
            ground = ground.copy(
                horizon = f(ground.horizon, 0.02f, 0.95f, d.ground.horizon),
                foot = f(ground.foot, 0.05f, 1f, d.ground.foot),
            ),
            shadow = Shadow(
                f(shadow.strength, 0f, 1f, d.shadow.strength),
                f(shadow.softness, 0f, 1f, d.shadow.softness),
            ),
            air = Air(
                f(air.hour, 0f, 1f, 0f),
                f(air.haze, 0f, 1f, 0f),
                f(air.stars, 0f, 1f, 0f),
            ),
            glass = glass.copy(
                depth = f(glass.depth, 0f, 1f, d.glass.depth),
                exposure = f(glass.exposure, -2f, 2f, 0f),
                contrast = f(glass.contrast, -1f, 1f, 0f),
                vignette = f(glass.vignette, 0f, 1f, 0f),
                grain = f(glass.grain, 0f, 1f, 0f),
            ),
        )
    }

    companion object {
        const val LIGHT_MIN = -0.5f
        const val LIGHT_MAX = 1.5f
    }
}
