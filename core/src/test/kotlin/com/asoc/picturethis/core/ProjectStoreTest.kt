package com.asoc.picturethis.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream

class ProjectStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val photo = ByteArray(50_000) { (it * 31).toByte() }
    private var now = 1000L
    private fun store() = ProjectStore(File(temp.root, "projects")) { now++ }
    private fun ProjectStore.make() = create(photo.inputStream(), "image/jpeg") { 400 to 300 }

    @Test fun `the original is byte for byte the same after editing, saving and reopening`() {
        val s = store()
        var p = s.make()
        val mask = Mask(40, 30).apply { dab(10f, 10f, 5f, false) }
        repeat(5) {
            val id = s.saveMask(p.id, mask)
            p = s.save(p.copy(history = p.history.commit(Edit(p.history.revision, p.history.scene.copy(protectMask = id, air = Air(it / 5f)), "paint"))))
            p = s.save(p.copy(history = p.history.undo()))
            p = s.save(p.copy(history = p.history.redo()))
        }
        val again = store().open(p.id)
        assertEquals(p, again)
        assertArrayEquals(photo, s.original(again).readBytes())
        assertTrue(s.originalIntact(again))
        assertArrayEquals(mask.data, s.loadMask(p.id, again.history.scene.protectMask!!).data)
    }

    @Test fun `undo still works after reopening`() {
        val s = store(); val p = s.make()
        s.save(p.copy(history = p.history.commit(Edit(0, Scene(air = Air(0.5f)), "hour"))))
        assertEquals(Scene(), s.open(p.id).history.undo().scene)
    }

    @Test fun `a changed original is noticed`() {
        val s = store(); val p = s.make()
        s.original(p).appendBytes(byteArrayOf(1))
        assertFalse(s.originalIntact(p))
    }

    @Test fun `a failed import leaves nothing behind`() {
        val s = store()
        assertThrows(IOException::class.java) { s.create(photo.inputStream(), "image/jpeg") { 0 to 0 } }
        assertThrows(IOException::class.java) { s.create(ByteArray(0).inputStream(), "image/jpeg") { 1 to 1 } }
        val broken = object : InputStream() { var n = 0; override fun read(): Int = if (n++ < 100) 1 else throw IOException("gone") }
        assertThrows(IOException::class.java) { s.create(broken, "image/jpeg") { 1 to 1 } }
        assertEquals(0, File(temp.root, "projects").listFiles()!!.size)
    }

    @Test fun `leftovers from a crash are swept and never listed`() {
        val s = store(); val p = s.make()
        File(temp.root, "projects/.new-x").mkdirs(); File(temp.root, "projects/.gone-y/z").mkdirs()
        assertEquals(listOf(p.id), s.list().map { it.project.id })
        s.sweep()
        assertEquals(1, File(temp.root, "projects").listFiles()!!.size)
    }

    @Test fun `a torn project file falls back to the one before it`() {
        val s = store(); var p = s.make()
        p = s.save(p.copy(history = p.history.commit(Edit(0, Scene(air = Air(0.2f)), "a"))))
        s.save(p.copy(history = p.history.commit(Edit(1, Scene(air = Air(0.4f)), "b"))))
        File(s.folder(p.id), "project.json").writeText("{\"schema\":1,")
        assertEquals(0.2f, s.open(p.id).history.scene.air.hour)
    }

    @Test fun `a project from a newer version opens to look at only`() {
        val s = store(); val p = s.make()
        val f = File(s.folder(p.id), "project.json")
        f.writeText(f.readText().replace("\"schema\":1", "\"schema\":7").replace("\"NONE\"", "\"COMET\""))
        val o = s.open(p.id)
        assertTrue(o.readOnly)
        val before = f.readText(); s.save(o); assertEquals(before, f.readText())
    }

    @Test fun `project files cannot point outside their folder`() {
        val s = store(); val p = s.make()
        val f = File(s.folder(p.id), "project.json")
        f.writeText(f.readText().replace("original.jpg", "../../secret"))
        assertThrows(IOException::class.java) { s.open(p.id) }
        assertThrows(IllegalArgumentException::class.java) { s.folder("../x") }
        assertThrows(IllegalArgumentException::class.java) { s.loadMask(p.id, "../x") }
    }

    @Test fun `unused masks go, used ones stay`() {
        val s = store(); var p = s.make(); val m = Mask(8, 8)
        val used = s.saveMask(p.id, m); s.saveMask(p.id, m)
        p = s.save(p.copy(history = p.history.commit(Edit(0, Scene(subjectMask = used), "paint"))))
        assertEquals(listOf("mask-$used.ptm"), s.folder(p.id).list()!!.filter { it.startsWith("mask") })
    }

    @Test fun `deleting removes the project only, and the list is newest first`() {
        val s = store(); val a = s.make(); val b = s.make(); s.save(a)
        assertEquals(listOf(a.id, b.id), s.list().map { it.project.id })
        s.delete(a.id)
        assertEquals(listOf(b.id), s.list().map { it.project.id }); assertFalse(s.folder(a.id).exists())
    }
}
