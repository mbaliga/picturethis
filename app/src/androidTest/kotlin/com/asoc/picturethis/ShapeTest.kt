package com.asoc.picturethis

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Run by CI once with large text and once lying on its side. */
@RunWith(AndroidJUnit4::class)
class ShapeTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val hands = Hands(rule)

    @Test fun everyControlIsStillReachable() {
        val name = androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("shape", "plain")
        hands.launchWith(hands.drawnPhoto(900, 1200)).use {
            hands.await("photo"); Thread.sleep(1200)
            if (name == "wide") { it.onActivity { a -> a.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }; Thread.sleep(2500); hands.await("photo") }
            for (lens in listOf("Focus", "Protect", "Light")) hands.lens(lens)
            hands.tag("glass").performClick(); hands.set("strength", 60)
            hands.shot("40-$name-scene")
            hands.tag("export").performClick(); hands.await("save-JPEG"); hands.shot("41-$name-export")
            hands.tag("save-JPEG").performClick(); hands.await("saved", 120_000)
        }
    }
}
