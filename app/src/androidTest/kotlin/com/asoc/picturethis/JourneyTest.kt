package com.asoc.picturethis

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.provider.MediaStore
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.asoc.picturethis.core.ProjectStore
import com.asoc.picturethis.testdata.SyntheticPhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** First launch without the camera, then import, edit with every lens, export, leave and come back. */
@RunWith(AndroidJUnit4::class)
class JourneyTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val hands = Hands(rule)
    private val context = hands.context

    @Test fun theAppCannotGoOnline() {
        val asked = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toList()
        assertFalse(android.Manifest.permission.INTERNET in asked)
        assertFalse(asked.any { it.contains("LOCATION") || it.contains("RECORD_AUDIO") || it.contains("READ_MEDIA") })
    }

    @Test fun importEditExportReopen() {
        File(context.filesDir, "projects").deleteRecursively()
        hands.launch().use {
            hands.await("finder")
            hands.shot("01-first-launch")
        }

        val photo = hands.drawnPhoto()
        val source = context.contentResolver.openInputStream(photo)!!.use { it.readBytes() }
        hands.launchWith(photo).use { app ->
            hands.await("photo")
            rule.waitUntil(30_000) { hands.exists("lens-Light") }
            Thread.sleep(1500)
            hands.shot("02-scene")

            // Light: a tap on the glass puts up a moon, a drag moves it.
            hands.tag("glass").performClick()
            hands.set("strength", 78); hands.set("size", 46); hands.set("phase", 11)
            hands.drag(0.7f to 0.25f, 0.42f to 0.17f)

            // Subject: strokes along the drawn cat, held at its edge.
            hands.lens("Subject")
            hands.set("edge", 62); hands.set("brush", 34); hands.ring("brush")
            hands.drag(0.576f to 0.60f, 0.560f to 0.62f, 0.592f to 0.62f, 0.576f to 0.66f, 0.572f to 0.72f, 0.60f to 0.70f, 0.63f to 0.74f, 0.60f to 0.78f, 0.55f to 0.79f)
            hands.drag(0.65f to 0.76f, 0.63f to 0.78f, 0.59f to 0.76f)
            hands.set("brush", 12); hands.ring("brush")
            hands.drag(0.66f to 0.795f, 0.71f to 0.785f, 0.75f to 0.765f, 0.78f to 0.742f)
            hands.shot("04-subject")

            hands.lens("Shadow")
            hands.set("horizon", (SyntheticPhoto.HORIZON * 100).toInt()); hands.set("foot", (SyntheticPhoto.FOOT * 100).toInt())
            hands.set("shadow", 80); hands.set("softness", 24)
            hands.shot("05-shadow")

            hands.lens("Air")
            hands.set("stars", 60); hands.set("hour", 66)
            hands.shot("06-air")

            hands.lens("Light")
            hands.shot("03-light")

            hands.lens("Focus")
            hands.set("shape", 2); hands.set("sparkle", 80)
            hands.drag(0.60f to 0.72f, 0.601f to 0.72f)
            hands.set("opening", 64)
            hands.shot("07-focus")

            hands.lens("Glass")
            hands.set("look", 4); hands.set("strength", 42)
            hands.shot("08-glass")

            // Protect a patch of the far shore and prove it in the saved file.
            hands.lens("Protect")
            hands.set("brush", 45)
            hands.holding(0.16f to 0.42f, 0.36f to 0.42f) { hands.shot("14-loupe") }
            hands.shot("09-protect")

            // The same things by finger: turn the ring, swipe to the next lens and back.
            hands.lens("Glass"); hands.ring("strength")
            hands.turn(-54f)
            assertTrue(hands.reading(), hands.reading().toInt() in 57..65)
            hands.tag("undo").performClick(); rule.waitForIdle(); assertEquals("42", hands.reading())
            hands.swipe(-0.9f); rule.waitUntil(5_000) { hands.name().startsWith("Protect") }
            hands.swipe(0.9f); rule.waitUntil(5_000) { hands.name().startsWith("Glass") }

            // Undo and redo.
            hands.lens("Glass"); hands.ring("strength")
            assertEquals("42", hands.reading())
            hands.set("strength", 90); assertEquals("90", hands.reading())
            hands.tag("undo").performClick(); rule.waitForIdle(); assertEquals("42", hands.reading())
            hands.tag("redo").performClick(); rule.waitForIdle(); assertEquals("90", hands.reading())
            hands.tag("undo").performClick(); rule.waitForIdle()

            hands.tag("export").performClick()
            hands.await("save-PNG"); hands.shot("10-export")
            hands.tag("save-PNG").performClick()
            hands.await("saved", 120_000)
            hands.shot("11-saved")
            val proof = hands.tag("proof").fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)!!.joinToString { it.text }
            assertTrue(proof, proof.contains("All equal"))
            hands.tag("do-done").performClick()

            checkFile(photo)

            // Leave, find the project, open it again.
            hands.tag("back").performClick(); rule.waitForIdle()
            hands.await("do-projects"); hands.tag("do-projects").performClick()
            hands.await("project"); Thread.sleep(800); hands.shot("12-projects")
            val store = ProjectStore(File(context.filesDir, "projects"))
            val p = store.list().single().project
            assertTrue(store.originalIntact(p))
            assertTrue(source.contentEquals(store.original(p).readBytes()))
            app.recreate()
            hands.await("project"); hands.tag("project").performClick()
            hands.await("photo"); Thread.sleep(2500)
            hands.lens("Glass"); hands.ring("strength"); assertEquals("42", hands.reading())
            hands.shot("13-reopened")
        }
    }

    /** Independent of the app's own check: read both files here and compare. */
    private fun checkFile(photo: android.net.Uri) {
        val r = context.contentResolver
        val saved = r.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf("_id"), "relative_path=?", arrayOf("Pictures/Picture This/"), "_id DESC")!!.use { c ->
            assertTrue(c.moveToFirst()); android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
        }
        fun read(u: android.net.Uri): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(r, u)) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
        val a = read(photo); val b = read(saved)
        assertEquals(a.width, b.width); assertEquals(a.height, b.height)
        for (x in 280..500 step 4) for (dy in -30..30 step 5) { val y = (0.42f * a.height).toInt() + dy; assertEquals("$x,$y", a.getPixel(x, y), b.getPixel(x, y)) }
        assertNotEquals(a.getPixel(750, 150), b.getPixel(750, 150))
    }

    @Test fun metalSurface() {
        Prefs(context).metal = true
        try {
            hands.launchWith(hands.drawnPhoto()).use {
                hands.await("photo"); Thread.sleep(1500)
                hands.tag("glass").performClick(); hands.drag(0.7f to 0.3f, 0.36f to 0.16f)
                hands.shot("20-metal-light")
                hands.lens("Focus"); hands.set("opening", 55)
                hands.shot("21-metal-focus")
                hands.tag("info").performClick(); hands.shot("22-metal-info")
                hands.tag("do-close").performClick()
            }
            hands.launch().use {
                hands.await("do-settings"); hands.tag("do-settings").performClick()
                hands.shot("23-metal-settings")
            }
        } finally { Prefs(context).metal = false; Thread.sleep(500) }
    }
}
