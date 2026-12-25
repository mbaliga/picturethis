package com.asoc.picturethis

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.content.IntentCompat
import com.asoc.picturethis.ui.CaptureScreen
import com.asoc.picturethis.ui.LocalSkin
import com.asoc.picturethis.ui.Metal
import com.asoc.picturethis.ui.Oled
import com.asoc.picturethis.ui.ProjectsScreen
import com.asoc.picturethis.ui.Say
import com.asoc.picturethis.ui.SceneScreen
import com.asoc.picturethis.ui.SettingsScreen
import com.asoc.picturethis.ui.ground

class MainActivity : ComponentActivity() {
    private val app: AppModel by viewModels()

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receive(intent)
        setContent {
            val view = LocalView.current
            SideEffect { app.feel.view = view }
            val skin = if (app.prefs.metal) Metal else Oled
            CompositionLocalProvider(LocalSkin provides skin, LocalFeel provides app.feel) {
                BackHandler(app.place != Place.CAPTURE) { app.back() }
                Box(Modifier.fillMaxSize().ground(skin).semantics { testTagsAsResourceId = true }) {
                    Crossfade(app.place to app.scene, animationSpec = tween(180), label = "place") { (place, scene) ->
                        when (place) {
                            Place.CAPTURE -> CaptureScreen(app)
                            Place.SCENE -> scene?.let { SceneScreen(app, it) }
                            Place.PROJECTS -> ProjectsScreen(app)
                            Place.SETTINGS -> SettingsScreen(app)
                        }
                    }
                    if (app.opening) Box(Modifier.fillMaxSize(), Alignment.Center) { Say("opening") }
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val shutter = app.onShutterKey
        if (shutter != null && (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_CAMERA)) {
            if (event.repeatCount == 0) shutter()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); receive(intent) }

    /** A picture shared from another app. */
    private fun receive(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND || intent.type?.startsWith("image/") != true) return
        IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { app.import(it, Place.CAPTURE) }
    }
}
