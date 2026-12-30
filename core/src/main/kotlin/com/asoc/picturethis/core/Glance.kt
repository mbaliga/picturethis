package com.asoc.picturethis.core

/** What one lens is set to, in a word. The app holds the words themselves. */
enum class Setting(val changed: Boolean = true) {
    OFF(false), AS_SHOT(false), CLEAR(false), NONE(false),
    MOON, SUN, BLURRED, PAINTED, ON, GOLDEN, DUSK, BLUE, NIGHT, HAZE, STARS,
    SILVER, AMBER, COBALT, EMBER, LINEN, MOSS, ADJUSTED;

    companion object {
        fun of(lens: Lens, s: Scene): Setting = when (lens) {
            Lens.LIGHT -> when (s.light.kind) { LightKind.NONE -> OFF; LightKind.MOON -> MOON; LightKind.SUN -> SUN }
            Lens.FOCUS -> if (s.opticsActive) BLURRED else AS_SHOT
            Lens.SUBJECT -> if (s.subjectMask != null) PAINTED else NONE
            // A shadow that can't fall yet (no subject, no light, light below the horizon) isn't in the picture.
            Lens.SHADOW -> if (s.shadowActive) ON else OFF
            Lens.AIR -> {
                val hour = Math.round(s.air.hour * 100f)
                when {
                    hour >= 88 -> NIGHT; hour >= 63 -> BLUE; hour >= 38 -> DUSK; hour > 0 -> GOLDEN
                    s.air.haze > 0f -> HAZE
                    s.air.stars > 0f -> STARS
                    else -> AS_SHOT
                }
            }
            Lens.GLASS -> {
                val g = s.glass
                when {
                    g.look != Look.CLEAR && g.depth > 0f -> valueOf(g.look.name)
                    g.exposure != 0f || g.contrast != 0f || g.vignette != 0f || g.grain != 0f -> ADJUSTED
                    else -> CLEAR
                }
            }
            Lens.PROTECT -> if (s.protectMask != null) PAINTED else NONE
        }
    }
}

/** The few facts the home screen widgets show. No picture and no place in here: [Item.picture] only says when the preview was drawn. */
data class Glance(val count: Int, val bytes: Long, val latest: List<Item>) {
    data class Item(val id: String, val modified: Long, val steps: Int, val picture: Long, val settings: Map<Lens, Setting>) {
        /** The lenses that did something, in the app's own order. */
        val used: List<Lens> get() = Lens.entries.filter { settings[it]?.changed == true }
    }

    fun write(): String = Json.write(
        linkedMapOf(
            "count" to count, "bytes" to bytes,
            "latest" to latest.map { i ->
                linkedMapOf("id" to i.id, "modified" to i.modified, "steps" to i.steps, "picture" to i.picture, "settings" to i.settings.entries.associate { it.key.name to it.value.name })
            },
        ),
    )

    companion object {
        const val KEPT = 6

        /** [entries] newest first, as [ProjectStore.list] gives them. */
        fun of(entries: List<Entry>) = Glance(
            entries.size, entries.sumOf { it.bytes },
            entries.take(KEPT).map { e ->
                val h = e.project.history
                Item(e.project.id, e.project.modified, h.past.size, e.thumb?.lastModified() ?: 0L, Lens.entries.associateWith { Setting.of(it, h.scene) })
            },
        )

        /** Null when the text isn't one of ours, so the caller reads the projects themselves. */
        fun read(text: String): Glance? = try {
            val m = Json.parse(text) as Map<*, *>
            fun Map<*, *>.long(k: String) = (this[k] as Double).toLong()
            Glance(
                m.long("count").toInt(), m.long("bytes"),
                (m["latest"] as List<*>).map { x ->
                    val i = x as Map<*, *>
                    val id = i["id"] as String
                    require(SceneCodec.ID.matches(id))
                    Item(id, i.long("modified"), i.long("steps").toInt(), i.long("picture"), (i["settings"] as Map<*, *>).entries.associate { Lens.valueOf(it.key as String) to Setting.valueOf(it.value as String) })
                },
            )
        } catch (_: Exception) { null }
    }
}

/** What the last project widget may show of its picture. Hidden until the person asks. */
enum class Reveal {
    NOTHING, HIDDEN, SHOWN;

    companion object { fun of(item: Glance.Item?, asked: Boolean) = if (item == null || item.picture == 0L) NOTHING else if (asked) SHOWN else HIDDEN }
}

/** The screens a widget may open. Anything else is ignored. */
sealed interface Way {
    data object Camera : Way
    data class Timer(val seconds: Int) : Way
    data object Import : Way
    data object Projects : Way
    data class Open(val id: String, val lens: Lens? = null) : Way

    companion object {
        fun parse(text: String?): Way? {
            val p = (text ?: return null).split(':')
            return when {
                text == "camera" -> Camera
                text == "timer:3" || text == "timer:10" -> Timer(p[1].toInt())
                text == "import" -> Import
                text == "projects" -> Projects
                p[0] == "project" && p.size in 2..3 && SceneCodec.ID.matches(p[1]) ->
                    if (p.size == 2) Open(p[1]) else Lens.entries.firstOrNull { it.name == p[2] }?.let { Open(p[1], it) }
                else -> null
            }
        }
    }
}
