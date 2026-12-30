package com.asoc.picturethis.core

import com.asoc.picturethis.core.SceneCodec.num
import com.asoc.picturethis.core.SceneCodec.obj
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

/** The photo a project started from. [width] and [height] are after turning it upright. */
data class SourceInfo(
    val file: String,
    val mime: String,
    val sha256: String,
    val bytes: Long,
    val width: Int,
    val height: Int,
)

data class Project(
    val id: String,
    val created: Long,
    val modified: Long,
    val source: SourceInfo,
    val history: History = History(),
    /** Set when the file came from a newer version of the app. It can be looked at and exported, not changed. */
    val readOnly: Boolean = false,
)

class Entry(val project: Project, val bytes: Long, val thumb: File?)

/**
 * Projects as plain folders. Every file is written next to its place and renamed into it, so a crash leaves either the
 * old file or the new one. The original is written once and never opened for writing again.
 */
class ProjectStore(private val root: File, private val clock: () -> Long = System::currentTimeMillis) {
    init { root.mkdirs() }

    fun folder(id: String): File {
        require(SceneCodec.ID.matches(id)) { "bad project id" }
        return File(root, id)
    }

    fun original(p: Project): File = File(folder(p.id), p.source.file)

    /** Copies [input] in, then lets [measure] read the finished copy. Nothing is kept if any step fails. */
    fun create(input: InputStream, mime: String, measure: (File) -> Pair<Int, Int>): Project {
        val id = UUID.randomUUID().toString()
        val temp = File(root, NEW + id)
        if (!temp.mkdirs()) throw IOException("no room for a new project")
        try {
            val ext = when (mime) { "image/png" -> "png"; "image/webp" -> "webp"; "image/heic", "image/heif" -> "heic"; else -> "jpg" }
            val file = File(temp, "original.$ext")
            val sha = MessageDigest.getInstance("SHA-256")
            var n = 0L
            FileOutputStream(file).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val k = input.read(buf)
                    if (k < 0) break
                    sha.update(buf, 0, k); out.write(buf, 0, k); n += k
                    if (n > MAX_SOURCE_BYTES) throw IOException("file is too large")
                }
                out.fd.sync()
            }
            if (n == 0L) throw IOException("file is empty")
            val (w, h) = measure(file)
            if (w <= 0 || h <= 0) throw IOException("not a picture")
            val now = clock()
            val p = Project(id, now, now, SourceInfo(file.name, mime, sha.digest().hex(), n, w, h))
            write(File(temp, INDEX), Json.write(toMap(p)).toByteArray())
            if (!temp.renameTo(folder(id))) throw IOException("could not save the project")
            return p
        } catch (t: Throwable) {
            temp.deleteRecursively()
            throw t
        }
    }

    /** Saves the project's settings and drops masks nothing refers to any more. */
    fun save(p: Project): Project {
        if (p.readOnly) return p
        val dir = folder(p.id)
        if (!dir.isDirectory) throw IOException("project is gone")
        val next = p.copy(modified = clock())
        val file = File(dir, INDEX)
        if (file.exists()) file.copyTo(File(dir, "$INDEX.bak"), overwrite = true)
        write(file, Json.write(toMap(next)).toByteArray())
        val keep = next.history.masks()
        dir.listFiles().orEmpty().forEach { f ->
            if (f.name.startsWith(MASK) && f.name.endsWith(".ptm") && f.name.removePrefix(MASK).removeSuffix(".ptm") !in keep) f.delete()
        }
        return next
    }

    fun saveMask(projectId: String, mask: Mask): String {
        val id = UUID.randomUUID().toString()
        write(File(folder(projectId), "$MASK$id.ptm"), mask.toBytes())
        return id
    }

    fun loadMask(projectId: String, id: String): Mask {
        require(SceneCodec.ID.matches(id)) { "bad mask id" }
        return Mask.fromBytes(File(folder(projectId), "$MASK$id.ptm").readBytes())
    }

    fun saveThumb(projectId: String, jpeg: ByteArray) = write(File(folder(projectId), THUMB), jpeg)

    fun thumb(projectId: String): File? = File(folder(projectId), THUMB).takeIf { it.exists() }

    fun open(id: String): Project {
        val dir = folder(id)
        val file = File(dir, INDEX)
        return try {
            fromMap(Json.parse(file.readText()) as? Map<*, *> ?: throw IOException("project file is damaged"))
        } catch (e: Exception) {
            val bak = File(dir, "$INDEX.bak")
            if (!bak.exists()) throw IOException("project file is damaged", e)
            try { fromMap(Json.parse(bak.readText()) as Map<*, *>) } catch (e2: Exception) { throw IOException("project file is damaged", e2) }
        }
    }

    /** Newest first. A project that cannot be read is left where it is and left out of the list. */
    fun list(): List<Entry> = root.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(".") && SceneCodec.ID.matches(it.name) }
        .mapNotNull { dir ->
            val p = try { open(dir.name) } catch (_: Exception) { return@mapNotNull null }
            Entry(p, dir.listFiles().orEmpty().sumOf { it.length() }, File(dir, THUMB).takeIf { it.exists() })
        }
        .sortedByDescending { it.project.modified }

    /** Removes the app's own copy. A photo in the gallery is a different file and is not touched. */
    fun delete(id: String) {
        val dir = folder(id)
        val gone = File(root, GONE + id)
        if (dir.renameTo(gone)) gone.deleteRecursively() else dir.deleteRecursively()
    }

    /** Clears what an interrupted create or delete left behind. Call once at start. */
    fun sweep() {
        root.listFiles().orEmpty().filter { it.name.startsWith(NEW) || it.name.startsWith(GONE) }.forEach { it.deleteRecursively() }
    }

    /** True while the stored original is byte for byte what came in. */
    fun originalIntact(p: Project): Boolean {
        val f = original(p)
        if (f.length() != p.source.bytes) return false
        val sha = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val b = ByteArray(64 * 1024); while (true) { val k = s.read(b); if (k < 0) break; sha.update(b, 0, k) } }
        return sha.digest().hex() == p.source.sha256
    }

    private fun write(file: File, bytes: ByteArray) {
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        try {
            FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
            if (!tmp.renameTo(file)) throw IOException("could not write ${file.name}")
        } finally {
            tmp.delete()
        }
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    private fun toMap(p: Project): Map<String, Any?> = linkedMapOf(
        "schema" to SCHEMA, "id" to p.id, "created" to p.created, "modified" to p.modified,
        "source" to linkedMapOf(
            "file" to p.source.file, "mime" to p.source.mime, "sha256" to p.source.sha256, "bytes" to p.source.bytes,
            "width" to p.source.width, "height" to p.source.height,
        ),
        "revision" to p.history.revision,
        "scene" to SceneCodec.toMap(p.history.scene),
        "past" to p.history.past.map(SceneCodec::toMap),
        "future" to p.history.future.map(SceneCodec::toMap),
    )

    private fun fromMap(m: Map<*, *>): Project {
        val schema = (m["schema"] as? Double)?.toInt() ?: throw SceneCodec.SchemaException("no schema number")
        if (schema < 1) throw SceneCodec.SchemaException("unknown schema $schema")
        val newer = schema > SCHEMA
        val s = m.obj("source")
        fun text(k: String) = s[k] as? String ?: throw SceneCodec.SchemaException("source has no $k")
        fun long(from: Map<*, *>, k: String) = (from[k] as? Double)?.toLong() ?: throw SceneCodec.SchemaException("no $k")
        val file = text("file")
        if (!FILE.matches(file)) throw SceneCodec.SchemaException("bad file name")
        val source = SourceInfo(file, text("mime"), text("sha256"), long(s, "bytes"), long(s, "width").toInt(), long(s, "height").toInt())
        fun scenes(k: String): List<Scene> = (m[k] as? List<*>).orEmpty().map { SceneCodec.fromMap(it as? Map<*, *> ?: throw SceneCodec.SchemaException("bad step")) }
        val history = try {
            History(SceneCodec.fromMap(m.obj("scene")), m.num("revision", 0f).toInt(), scenes("past").takeLast(History.LIMIT), scenes("future").take(History.LIMIT))
        } catch (e: SceneCodec.SchemaException) {
            if (newer) History() else throw e
        }
        val id = m["id"] as? String ?: throw SceneCodec.SchemaException("no id")
        if (!SceneCodec.ID.matches(id)) throw SceneCodec.SchemaException("bad id")
        return Project(id, long(m, "created"), long(m, "modified"), source, history, newer)
    }

    companion object {
        const val SCHEMA = 1
        const val MAX_SOURCE_BYTES = 200L * 1024 * 1024
        private const val INDEX = "project.json"
        private const val THUMB = "thumb.jpg"
        private const val MASK = "mask-"
        private const val NEW = ".new-"
        private const val GONE = ".gone-"
        private val FILE = Regex("original\\.(jpg|png|webp|heic)")
    }
}
