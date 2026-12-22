package com.asoc.picturethis

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.asoc.picturethis.testdata.SyntheticPhoto

/** Shared steps for the tests that run the real app. */
class Hands(private val rule: ComposeTestRule) {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context: Context = instrumentation.targetContext

    fun drawnPhoto(w: Int = 1500, h: Int = 2000): Uri = put("drawn_${System.nanoTime()}", "Pictures/Drawn", Bitmap.createBitmap(SyntheticPhoto.draw(w, h), w, h, Bitmap.Config.ARGB_8888), Bitmap.CompressFormat.JPEG)

    private fun put(name: String, folder: String, b: Bitmap, format: Bitmap.CompressFormat): Uri {
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.RELATIVE_PATH, folder)
            put(MediaStore.Images.Media.MIME_TYPE, if (format == Bitmap.CompressFormat.PNG) "image/png" else "image/jpeg")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)!!
        context.contentResolver.openOutputStream(uri)!!.use { b.compress(format, if (folder.endsWith("shots")) 80 else 95, it) }
        return uri
    }

    fun launch(): ActivityScenario<MainActivity> = ActivityScenario.launch(MainActivity::class.java)

    /** The way a photo reaches the app from any gallery's share menu. */
    fun launchWith(uri: Uri): ActivityScenario<MainActivity> = ActivityScenario.launch(
        Intent(context, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )

    fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(2600)
        android.util.Log.i("PT", "shot $name")
        val b = instrumentation.uiAutomation.takeScreenshot()?.copy(Bitmap.Config.ARGB_8888, false) ?: return
        val k = 430f / minOf(b.width, b.height)
        put(name, "Pictures/shots", Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true), Bitmap.CompressFormat.JPEG)
    }

    fun tag(t: String): SemanticsNodeInteraction = rule.onNodeWithTag(t, useUnmergedTree = true)

    fun await(t: String, ms: Long = 30_000) = rule.waitUntil(ms) { exists(t) }
    fun exists(t: String) = (rule as SemanticsNodeInteractionsProvider).onAllNodes(hasTestTag(t), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    fun lens(name: String) { tag("lens-$name").performScrollTo(); tag("lens-$name").performClick(); rule.waitForIdle() }
    fun ring(name: String) { tag("ring-$name").performScrollTo(); tag("ring-$name").performClick(); rule.waitForIdle() }

    /** Turns the mounted ring to a click through the same action TalkBack uses. */
    fun set(ring: String, click: Int) { ring(ring); tag("ring").performSemanticsAction(SemanticsActions.SetProgress) { it(click.toFloat()) }; rule.waitForIdle() }

    fun reading(): String = tag("ring").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription) ?: ""

    fun drag(vararg p: Pair<Float, Float>) {
        val aspect = 0.75f
        tag("photo").performTouchInput {
            val w = minOf(width.toFloat(), height * aspect); val h = w / aspect
            fun at(q: Pair<Float, Float>) = Offset(center.x + (q.first - 0.5f) * w, center.y + (q.second - 0.5f) * h)
            down(at(p[0]))
            advanceEventTime(150)
            for (i in 1 until p.size) {
                val a = at(p[i - 1]); val b = at(p[i])
                for (k in 1..8) { moveTo(a + (b - a) * (k / 8f)); advanceEventTime(16) }
            }
            up()
        }
        rule.waitForIdle()
    }
}
