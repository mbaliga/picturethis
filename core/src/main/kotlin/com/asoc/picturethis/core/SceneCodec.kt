package com.asoc.picturethis.core

/** Reads and writes a scene. Missing fields take their default; wrong types are an error; values are clamped. */
object SceneCodec {
    class SchemaException(message: String) : Exception(message)

    fun toMap(s: Scene): Map<String, Any?> = linkedMapOf(
        "light" to linkedMapOf(
            "kind" to s.light.kind.name, "x" to s.light.x, "y" to s.light.y, "strength" to s.light.strength,
            "warmth" to s.light.warmth, "size" to s.light.size, "phase" to s.light.phase,
        ),
        "optics" to linkedMapOf(
            "focus" to s.optics.focus, "opening" to s.optics.opening, "shape" to s.optics.shape.name,
            "turn" to s.optics.turn, "sparkle" to s.optics.sparkle, "stretch" to s.optics.stretch,
        ),
        "ground" to linkedMapOf("horizon" to s.ground.horizon, "foot" to s.ground.foot, "depth" to s.ground.depth.name),
        "shadow" to linkedMapOf("strength" to s.shadow.strength, "softness" to s.shadow.softness),
        "air" to linkedMapOf("hour" to s.air.hour, "haze" to s.air.haze, "stars" to s.air.stars),
        "glass" to linkedMapOf(
            "look" to s.glass.look.name, "depth" to s.glass.depth, "exposure" to s.glass.exposure,
            "contrast" to s.glass.contrast, "vignette" to s.glass.vignette, "grain" to s.glass.grain,
        ),
        "subjectMask" to s.subjectMask,
        "protectMask" to s.protectMask,
    )

    fun fromMap(m: Map<*, *>): Scene {
        val d = Scene()
        val l = m.obj("light"); val o = m.obj("optics"); val g = m.obj("ground")
        val h = m.obj("shadow"); val a = m.obj("air"); val c = m.obj("glass")
        return Scene(
            light = Light(
                l.enum("kind", d.light.kind), l.num("x", d.light.x), l.num("y", d.light.y),
                l.num("strength", d.light.strength), l.num("warmth", d.light.warmth),
                l.num("size", d.light.size), l.num("phase", d.light.phase),
            ),
            optics = Optics(
                o.num("focus", d.optics.focus), o.num("opening", d.optics.opening), o.enum("shape", d.optics.shape),
                o.num("turn", d.optics.turn), o.num("sparkle", d.optics.sparkle), o.num("stretch", d.optics.stretch),
            ),
            ground = Ground(g.num("horizon", d.ground.horizon), g.num("foot", d.ground.foot), g.enum("depth", d.ground.depth)),
            shadow = Shadow(h.num("strength", d.shadow.strength), h.num("softness", d.shadow.softness)),
            air = Air(a.num("hour", 0f), a.num("haze", 0f), a.num("stars", 0f)),
            glass = Glass(
                c.enum("look", d.glass.look), c.num("depth", d.glass.depth), c.num("exposure", 0f),
                c.num("contrast", 0f), c.num("vignette", 0f), c.num("grain", 0f),
            ),
            subjectMask = m.id("subjectMask"),
            protectMask = m.id("protectMask"),
        ).sane()
    }

    internal fun Map<*, *>.obj(k: String): Map<*, *> = when (val v = this[k]) {
        null -> emptyMap<String, Any?>()
        is Map<*, *> -> v
        else -> throw SchemaException("$k is not an object")
    }

    internal fun Map<*, *>.num(k: String, def: Float): Float = when (val v = this[k]) {
        null -> def
        is Number -> v.toFloat()
        else -> throw SchemaException("$k is not a number")
    }

    internal fun Map<*, *>.id(k: String): String? = when (val v = this[k]) {
        null -> null
        is String -> if (ID.matches(v)) v else throw SchemaException("$k is not a valid id")
        else -> throw SchemaException("$k is not text")
    }

    internal inline fun <reified T : Enum<T>> Map<*, *>.enum(k: String, def: T): T = when (val v = this[k]) {
        null -> def
        is String -> enumValues<T>().firstOrNull { it.name == v } ?: throw SchemaException("$k has an unknown value")
        else -> throw SchemaException("$k is not text")
    }

    /** Ids become file names, so only plain characters are allowed. */
    internal val ID = Regex("[A-Za-z0-9-]{1,64}")
}
