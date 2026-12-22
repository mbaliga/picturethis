package com.asoc.picturethis.ui

import android.graphics.BitmapFactory
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.asoc.picturethis.AppModel
import com.asoc.picturethis.BuildConfig
import com.asoc.picturethis.Place
import com.asoc.picturethis.core.Entry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date

@Composable
private fun Head(title: String, onBack: () -> Unit, end: @Composable () -> Unit = {}) {
    val skin = LocalSkin.current
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tap("Back", onBack, Modifier.testTag("back")) { Icon(Glyph.BACK, skin.ink) }
            Say(title, Modifier.padding(start = 4.dp).semantics { heading() }, size = 22, weight = FontWeight.Medium)
        }
        end()
    }
}

/** Every project is its picture. The details sit beside it on the open ground. */
@Composable
fun ProjectsScreen(app: AppModel) {
    val skin = LocalSkin.current
    val import = rememberImport(app)
    val list = app.projects
    Box(Modifier.fillMaxSize().ground(skin).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize()) {
            Head("Projects", { app.back() }) { Do("import", import, strong = true, size = 15) }
            when {
                list == null -> Unit
                list.isEmpty() -> Box(Modifier.fillMaxSize().padding(48.dp), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Say("Nothing here yet.", size = 18)
                        Say("Photos you edit are kept here with every step.", Modifier.padding(top = 8.dp), skin.soft, 15, align = TextAlign.Center)
                    }
                }
                else -> LazyColumn(Modifier.fillMaxSize().testTag("projects"), contentPadding = PaddingValues(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(30.dp)) {
                    items(list, key = { it.project.id }) { e -> ProjectRow(e, { app.open(e.project.id, Place.PROJECTS) }, { app.delete(e.project.id) }) }
                }
            }
        }
        app.notice?.let { Notice(it) { app.notice = null } }
    }
}

@Composable
private fun ProjectRow(e: Entry, onOpen: () -> Unit, onDelete: () -> Unit) {
    val skin = LocalSkin.current
    val context = LocalContext.current
    var sure by remember { mutableStateOf(false) }
    val thumb by produceState<ImageBitmap?>(null, e.project.modified, e.thumb) {
        value = withContext(Dispatchers.IO) { e.thumb?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }
    }
    val date = Date(e.project.modified)
    val day = DateFormat.getMediumDateFormat(context).format(date); val time = DateFormat.getTimeFormat(context).format(date)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Tap("Open the project from $day, $time", onOpen, Modifier.weight(1.35f).testTag("project")) {
            val b = thumb
            if (b != null) Image(b, null, Modifier.fillMaxWidth().heightIn(max = 340.dp), Alignment.CenterStart, ContentScale.FillWidth)
            else Box(Modifier.fillMaxWidth().heightIn(min = 120.dp), Alignment.Center) { Say("Open", color = skin.soft) }
        }
        Column(Modifier.weight(1f).padding(start = 18.dp)) {
            Say(day, size = 15)
            Say(time, color = skin.soft, size = 14)
            val n = e.project.history.past.size
            Say(if (n == 1) "1 step" else "$n steps", Modifier.padding(top = 10.dp), skin.soft, 14)
            Say(Formatter.formatShortFileSize(context, e.bytes), color = skin.soft, size = 14)
            if (!sure) Do("delete", { sure = true }, Modifier.padding(top = 4.dp).offset(x = (-11).dp), label = "Delete this project") else {
                Say("Delete for good? Photos in your gallery stay.", Modifier.padding(top = 10.dp), size = 14)
                Row(Modifier.offset(x = (-11).dp)) { Do("delete", onDelete, strong = true, label = "Yes, delete it"); Do("keep", { sure = false }) }
            }
        }
    }
}

@Composable
fun SettingsScreen(app: AppModel) {
    val skin = LocalSkin.current
    val prefs = app.prefs
    var page by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize().ground(skin).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize()) {
            Head("Settings", { app.back() })
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 14.dp), Arrangement.spacedBy(20.dp)) {
                Choice("surface", listOf("OLED", "metal"), if (prefs.metal) 1 else 0) { prefs.metal = it == 1 }
                Choice("sound", listOf("on", "off"), if (prefs.sound) 0 else 1) { prefs.sound = it == 0; app.feel.tick(true) }
                Choice("touch", listOf("on", "off"), if (prefs.haptics) 0 else 1) { prefs.haptics = it == 0; app.feel.tick(true) }
                Choice("hand", listOf("right", "left"), if (prefs.leftHanded) 1 else 0) { prefs.leftHanded = it == 1 }
                Row(Modifier.padding(top = 18.dp).offset(x = (-11).dp)) {
                    Do("about", { page = "about" }, Modifier, size = 16)
                    Do("privacy", { page = "privacy" }, size = 16)
                }
            }
        }
        page?.let { p ->
            Sheet({ page = null }) {
                Say(if (p == "about") "Picture This" else "Privacy", size = 24, weight = FontWeight.Medium)
                if (p == "about") {
                    Say("Version ${BuildConfig.VERSION_NAME}", Modifier.padding(top = 4.dp), skin.soft, 15)
                    Say("A System of Cells", Modifier.padding(top = 2.dp), skin.soft, 15)
                    Say("Light, shadow and focus are drawn from the lines and areas you mark. They are approximate. The app has no AI model.", Modifier.padding(top = 14.dp), size = 16)
                    Say("Photos over 25 megapixels are edited and exported at half their width and height. Your original stays as it was.", Modifier.padding(top = 10.dp), size = 16)
                    Say("Built with Kotlin, Jetpack Compose and CameraX, all under the Apache License 2.0.", Modifier.padding(top = 10.dp), skin.soft, 14)
                } else {
                    Say("Picture This works offline. It has no internet permission, so nothing can leave your phone through it.", Modifier.padding(top = 12.dp), size = 16)
                    Say("Photos you take go to your gallery. Projects, with a copy of the original, stay inside the app until you delete them or remove the app.", Modifier.padding(top = 10.dp), size = 16)
                    Say("No account, no ads, no tracking. Location is never read or added.", Modifier.padding(top = 10.dp), size = 16)
                }
                Do("close", { page = null }, Modifier.padding(top = 14.dp).align(Alignment.End), strong = true, size = 15)
            }
        }
    }
}

@Composable
private fun Choice(name: String, options: List<String>, chosen: Int, onChoose: (Int) -> Unit) {
    val skin = LocalSkin.current
    Row(Modifier.fillMaxWidth().widthIn(max = 520.dp), verticalAlignment = Alignment.CenterVertically) {
        Say(name, Modifier.weight(1f), skin.soft, 16)
        options.forEachIndexed { i, o -> Word(o, i == chosen, { onChoose(i) }, size = 16, tag = "$name-$o", label = "$name $o") }
    }
}
