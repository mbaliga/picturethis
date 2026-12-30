package com.asoc.picturethis

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.asoc.picturethis.camera.CameraDesk
import com.asoc.picturethis.core.Entry
import com.asoc.picturethis.core.Lens
import com.asoc.picturethis.core.ProjectStore
import com.asoc.picturethis.core.Way
import com.asoc.picturethis.widgets.Home
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class Place { CAPTURE, SCENE, PROJECTS, SETTINGS }

class Shot(val uri: Uri, val thumb: Bitmap?)

class AppModel(app: Application, private val memory: SavedStateHandle) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    val feel = Feel(app, prefs)
    val camera = CameraDesk(app)
    private val store = ProjectStore(File(app.filesDir, "projects"))

    var place by mutableStateOf(Place.CAPTURE)
        private set
    private var back = Place.CAPTURE
    var scene by mutableStateOf<SceneModel?>(null)
        private set
    var projects by mutableStateOf<List<Entry>?>(null)
        private set
    var shot by mutableStateOf<Shot?>(null)
        private set
    var opening by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
    /** Set while the viewfinder is up, so the volume keys can take the photo. */
    var onShutterKey: (() -> Unit)? = null
    /** Set by a widget. The camera screen opens the photo picker once and clears it. */
    var wantsImport by mutableStateOf(false)
    private val listing = Mutex()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            store.sweep()
            refresh()
            Home.start(app)
        }
        memory.get<String>("project")?.let { open(it) }
    }

    fun go(to: Place) {
        notice = null
        if (to == Place.SETTINGS || to == Place.PROJECTS) back = Place.CAPTURE
        if (to == Place.PROJECTS) refresh()
        place = to
    }

    /** Where the back gesture leads. False when it should leave the app. */
    fun back(): Boolean {
        when (place) {
            Place.CAPTURE -> return false
            Place.SCENE -> {
                scene?.let { s -> if (s.export != null) { s.stopExport(); s.export = null; return true } }
                close(); if (back == Place.PROJECTS) refresh(); place = back
            }
            else -> place = Place.CAPTURE
        }
        return true
    }

    fun refresh() { viewModelScope.launch(Dispatchers.IO) { val l = listing.withLock { store.list().also { Home.changed(getApplication(), it) } }; withContext(Dispatchers.Main) { projects = l } } }

    fun open(id: String, from: Place = Place.CAPTURE, lens: Lens? = null) {
        viewModelScope.launch {
            try {
                val p = withContext(Dispatchers.IO) { store.open(id) }
                show(p, from)
                lens?.let { scene?.choose(it) }
            } catch (e: Exception) { memory["project"] = null; notice = "This project could not be opened." }
        }
    }

    /** A press on a home screen widget. It goes where the back gesture could have gone, and never stops an export. */
    fun arrive(way: Way) {
        val s = scene
        if (s?.export is Export.Working || opening) return
        if (way is Way.Open && s != null && s.project.id == way.id) { s.export = null; way.lens?.let(s::choose); place = Place.SCENE; return }
        s?.let { close() }
        go(Place.CAPTURE)
        when (way) {
            Way.Camera -> Unit
            is Way.Timer -> prefs.timer = way.seconds
            Way.Import -> wantsImport = true
            Way.Projects -> go(Place.PROJECTS)
            is Way.Open -> open(way.id, lens = way.lens)
        }
    }

    private fun show(p: com.asoc.picturethis.core.Project, from: Place) {
        close()
        back = from
        memory["project"] = p.id
        scene = SceneModel(getApplication(), store, p, viewModelScope) { refresh() }
        place = Place.SCENE
    }

    private fun close() { scene?.close(); scene = null; memory["project"] = null }

    /** Copies a picture into a new project. The picture it came from is only read. */
    fun import(uri: Uri, from: Place = place) {
        if (opening) return
        opening = true
        notice = null
        viewModelScope.launch {
            try {
                val p = withContext(Dispatchers.IO) {
                    val r = getApplication<Application>().contentResolver
                    val mime = r.getType(uri) ?: "image/jpeg"
                    (r.openInputStream(uri) ?: throw IOException("the file is not there")).use { s ->
                        store.create(s, mime) { f -> Pictures.measure(ImageDecoder.createSource(f)) }
                    }
                }
                show(p, if (from == Place.SCENE) Place.CAPTURE else from)
            } catch (e: Exception) {
                notice = "Could not open that picture: ${e.message ?: "unknown reason"}."
            } finally { opening = false }
        }
    }

    fun delete(id: String) {
        viewModelScope.launch(Dispatchers.IO) { store.delete(id); refresh() }
    }

    fun taken(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) { val t = Pictures.thumbnail(getApplication(), uri); withContext(Dispatchers.Main) { shot = Shot(uri, t) } }
    }

    override fun onCleared() { scene?.close(); feel.release(); camera.release() }
}
