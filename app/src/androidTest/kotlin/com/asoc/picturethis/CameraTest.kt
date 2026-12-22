package com.asoc.picturethis

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Against the emulator's simulated camera. Shows that the camera path runs, not how a phone's camera behaves. */
@RunWith(AndroidJUnit4::class)
class CameraTest {
    @get:Rule(order = 0) val camera: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.CAMERA)
    @get:Rule(order = 1) val rule = createEmptyComposeRule()
    private val hands = Hands(rule)

    @Test fun takeAPhotoAndOpenIt() {
        hands.launch().use { app ->
            hands.await("ring-light", 60_000)
            Thread.sleep(2500)
            hands.shot("30-capture")
            for (r in listOf("focus", "speed", "iso", "white")) if (hands.exists("ring-$r")) { hands.ring(r); hands.tag("more").performClick(); hands.tag("more").performClick() }
            hands.shot("31-capture-manual")
            for (r in listOf("speed", "focus")) if (hands.exists("ring-$r")) hands.set(r, 0)
            hands.tag("aim").performTouchInput { click(center) }
            hands.tag("word-grid").performClick()
            hands.shot("32-capture-focus")
            hands.tag("glass").performClick()
            try { rule.waitUntil(40_000) {
                rule.onNodeWithTagSafe("last")?.config?.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("Edit") } == true
            } } catch (t: Throwable) { hands.shot("39-failed"); throw t }
            hands.shot("33-taken")
            // Leaving and returning must give the camera back and take it again.
            app.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); Thread.sleep(800)
            app.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            hands.await("ring-light", 60_000)
            hands.tag("last").performClick()
            hands.await("photo", 40_000); Thread.sleep(2000)
            hands.shot("34-taken-scene")
            hands.tag("back").performClick()
            hands.await("ring-light", 60_000)
        }
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteractionsProvider.onNodeWithTagSafe(t: String) =
        onAllNodes(androidx.compose.ui.test.hasTestTag(t), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()
}
