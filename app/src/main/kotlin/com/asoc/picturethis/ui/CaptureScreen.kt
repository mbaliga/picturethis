package com.asoc.picturethis.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.asoc.picturethis.AppModel
import com.asoc.picturethis.LocalFeel
import com.asoc.picturethis.Place
import com.asoc.picturethis.camera.CameraStatus
import com.asoc.picturethis.camera.FollowRotation
import com.asoc.picturethis.camera.rememberTilt
import com.asoc.picturethis.core.Scale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val Idle = Scale(1, 1, 30f, { "" })

@Composable
fun rememberImport(app: AppModel): () -> Unit {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) app.import(uri) }
    return { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

@Composable
fun CaptureScreen(app: AppModel) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val feel = LocalFeel.current
    val skin = LocalSkin.current
    val desk = app.camera
    val prefs = app.prefs
    val scope = rememberCoroutineScope()
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; refused = !it && activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = granted() }
    val import = rememberImport(app)
    LaunchedEffect(app.wantsImport) { if (app.wantsImport) { app.wantsImport = false; import() } }

    val ready = allowed && desk.status is CameraStatus.Ready
    var count by remember { mutableIntStateOf(0) }
    var waiting by remember { mutableStateOf<Job?>(null) }
    val blink = remember { Animatable(0f) }

    fun shoot() {
        feel.shutter()
        desk.take { uri, problem ->
            if (uri != null) app.taken(uri)
            app.notice = problem
        }
        scope.launch { blink.snapTo(1f); blink.animateTo(0f, tween(260)) }
    }

    fun press() {
        when {
            !allowed && refused -> context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            !allowed -> ask.launch(Manifest.permission.CAMERA)
            desk.status is CameraStatus.Trouble -> desk.retry()
            !ready -> Unit
            waiting != null -> { waiting?.cancel(); waiting = null; count = 0 }
            prefs.timer > 0 -> waiting = scope.launch {
                for (n in prefs.timer downTo 1) { count = n; feel.tick(true); delay(1000) }
                count = 0; waiting = null; shoot()
            }
            else -> shoot()
        }
    }

    val shutter by rememberUpdatedState({ press() })
    DisposableEffect(ready) { if (ready) app.onShutterKey = { shutter() }; onDispose { app.onShutterKey = null } }

    val open by animateFloatAsState(if (!allowed) 0.03f else if (desk.taking) 0.05f else if (ready) 0.62f else 0.16f, tween(if (desk.taking) 70 else 420), label = "iris")

    val rack: @Composable (Modifier, androidx.compose.ui.unit.Dp) -> Unit = { m, d ->
        val ring = if (ready) desk.ring else null
        val lenses = if (ready) desk.lenses else emptyList()
        Rack(
            count = maxOf(1, lenses.size), index = if (lenses.isEmpty()) 0 else desk.lens, onIndex = { desk.chooseLens(it) },
            lensName = { lenses.getOrNull(it)?.label?.let { l -> if (l.all(Char::isDigit)) "$l mm" else l } ?: "Camera" },
            scale = ring?.scale ?: Idle, ringName = ring?.name ?: "", value = ring?.value ?: 0, onTurn = { ring?.turn?.invoke(it) }, onTurnEnd = {},
            glassLabel = when { !allowed && refused -> "Allow the camera in settings"; !allowed -> "Open the camera"; desk.status is CameraStatus.Trouble -> "Try the camera again"; waiting != null -> "Stop the timer"; else -> "Take a photo" },
            onGlass = { press() }, diameter = d, modifier = m,
        ) { i, c, r, a ->
            val here = lenses.isEmpty() || i == desk.lens
            if (here) {
                if (open > 0.04f) drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.95f * a), skin.ink.copy(alpha = 0.62f * a)), c, r * 0.7f), r * 0.7f, c)
                iris(c, r, open, bladeOf(skin), skin.ink.copy(alpha = 0.5f), a)
            } else iris(c, r, 0.34f, bladeOf(skin), skin.ink.copy(alpha = 0.4f), a, 20f * i)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().ground(skin).safeDrawingPadding()) {
        val wide = maxWidth > maxHeight
        val view: @Composable (Modifier) -> Unit = { m ->
            Finder(app, allowed, refused, m, blink.value, count, import)
        }
        val top: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.Center) {
                if (ready) {
                    desk.flash?.let { f ->
                        val s = when (f) { ImageCapture.FLASH_MODE_ON -> "on"; ImageCapture.FLASH_MODE_AUTO -> "auto"; else -> "off" }
                        Word(if (s == "off") "flash" else "flash $s", s != "off", { desk.nextFlash() }, size = 13, label = "Flash $s")
                    }
                    Word(if (prefs.timer == 0) "timer" else "timer ${prefs.timer}", prefs.timer > 0, { prefs.timer = when (prefs.timer) { 0 -> 3; 3 -> 10; else -> 0 } }, size = 13, tag = "timer", label = if (prefs.timer == 0) "Timer off" else "Timer ${prefs.timer} seconds")
                    Word("grid", prefs.grid, { prefs.grid = !prefs.grid }, size = 13, label = if (prefs.grid) "Grid on" else "Grid off")
                    Word("level", prefs.level, { prefs.level = !prefs.level }, size = 13, label = if (prefs.level) "Level on" else "Level off")
                    if (desk.canLock) Word("lock", desk.locked, { desk.toggleLock() }, size = 13, label = if (desk.locked) "Exposure and white balance locked" else "Lock exposure and white balance")
                }
            }
        }
        val controls: @Composable (androidx.compose.ui.unit.Dp) -> Unit = { d ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val ring = if (ready) desk.ring else null
                if (ring != null) {
                    Words(desk.rings.map { it.name }, desk.rings.indexOfFirst { it.id == ring.id }, { desk.ringId = desk.rings[it].id }, size = 13, tag = "ring", describe = { "$it ring" })
                    Reading(
                        ring.scale.text(ring.value), { if (ring.value > 0) { feel.tick(true); ring.turn(ring.value - 1) } else feel.stop() },
                        { if (ring.value < ring.scale.steps - 1) { feel.tick(true); ring.turn(ring.value + 1) } else feel.stop() }, ring.name,
                    )
                } else Box(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(d * 0.95f), Alignment.TopCenter) { rack(Modifier.wrapContentHeight(Alignment.Top, unbounded = true), d) }
                val flip = prefs.leftHanded
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    val last: @Composable () -> Unit = { LastShot(app) }
                    if (!flip) last()
                    Do("import", import)
                    Do("projects", { app.go(Place.PROJECTS) })
                    Do("settings", { app.go(Place.SETTINGS) })
                    if (flip) last()
                }
            }
        }
        if (!wide) {
            val d = minOf(maxWidth * 0.60f, maxHeight * 0.285f).coerceIn(150.dp, 300.dp)
            Column(Modifier.fillMaxSize()) { top(); view(Modifier.fillMaxWidth().aspectRatio(3f / 4f)) }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                Canvas(Modifier.matchParentSize()) { 
                    // The viewfinder can run behind the controls on shorter screens, so the shade starts above them.
                    val up = 64.dp.toPx(); val h = size.height + up
                    drawRect(
                        Brush.verticalGradient(0f to Color.Transparent, up / h to skin.ground.copy(alpha = 0.70f), (up + 40.dp.toPx()) / h to skin.ground.copy(alpha = 0.88f), 0.5f to skin.ground, startY = -up, endY = size.height),
                        Offset(0f, -up), androidx.compose.ui.geometry.Size(size.width, h),
                    )
                 }
                controls(d)
            }
        } else {
            val side = (maxWidth * 0.42f).coerceIn(260.dp, 460.dp)
            val d = minOf(side * 0.66f, maxHeight * 0.52f).coerceAtLeast(130.dp)
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                val a: @Composable () -> Unit = { Column(Modifier.width(side).fillMaxHeight(), Arrangement.Center) { controls(d) } }
                val b: @Composable () -> Unit = { Column(Modifier.width(this@BoxWithConstraints.maxWidth - side).fillMaxHeight()) { top(); Box(Modifier.fillMaxSize(), Alignment.Center) { view(Modifier.fillMaxHeight().aspectRatio(4f / 3f, matchHeightConstraintsFirst = true)) } } }
                if (prefs.leftHanded) { a(); b() } else { b(); a() }
            }
        }
        app.notice?.let { Notice(it) { app.notice = null } }
    }
}

@Composable
private fun LastShot(app: AppModel) {
    val skin = LocalSkin.current
    val shot = app.shot
    Tap(if (shot == null) "No photo taken yet" else "Edit the last photo", { shot?.let { app.import(it.uri, Place.CAPTURE) } }, Modifier.testTag("last"), enabled = shot != null) {
        Canvas(Modifier.padding(4.dp).height(40.dp).width(40.dp)) {
            val r = size.minDimension / 2f
            val b = shot?.thumb?.asImageBitmap()
            if (b != null) {
                val clip = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, r)) }
                clipPath(clip) {
                    val k = 2 * r / minOf(b.width, b.height)
                    drawImage(b, IntOffset.Zero, IntSize(b.width, b.height), IntOffset((center.x - b.width * k / 2).roundToInt(), (center.y - b.height * k / 2).roundToInt()), IntSize((b.width * k).roundToInt(), (b.height * k).roundToInt()))
                }
            }
            drawCircle(if (b != null) skin.ink.copy(alpha = 0.7f) else skin.faint, r, style = Stroke(1.dp.toPx()))
        }
    }
}

@Composable
private fun Finder(app: AppModel, allowed: Boolean, refused: Boolean, modifier: Modifier, blink: Float, count: Int, import: () -> Unit) {
    val skin = LocalSkin.current
    val desk = app.camera
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    Box(modifier.testTag("finder")) {
        if (!allowed) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 40.dp).align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Say(if (refused) "The camera is off for this app." else "Tap the lens to open the camera.", size = 17, align = TextAlign.Center)
                Say(if (refused) "Tap the lens to allow it in settings, or" else "or", Modifier.padding(top = 10.dp), skin.soft, 14, align = TextAlign.Center)
                Do("import a photo", import, strong = true, size = 15)
            }
            return@Box
        }
        val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; scaleType = PreviewView.ScaleType.FIT_CENTER; importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO } }
        DisposableEffect(owner, view) { desk.open(owner, view); onDispose { desk.close() } }
        FollowRotation { desk.rotation = it }
        var target by remember { mutableStateOf<Offset?>(null) }
        var found by remember { mutableStateOf(false) }
        val grip = remember { Animatable(1f) }
        LaunchedEffect(target) { if (target != null) { grip.snapTo(1.5f); grip.animateTo(1f, tween(220)); delay(1600); target = null } }
        AndroidView({ view }, Modifier.fillMaxSize())
        val tilt by rememberTilt(app.prefs.level && desk.status is CameraStatus.Ready)
        Canvas(
            Modifier.fillMaxSize().testTag("aim").semantics { contentDescription = "Viewfinder. Tap to focus, pinch to zoom." }
                .pointerInput(Unit) { detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) desk.zoomBy(zoom) } }
                .pointerInput(Unit) {
                    detectTapGestures { p ->
                        found = false; target = p
                        desk.meter(view.meteringPointFactory.createPoint(p.x, p.y)) { found = it }
                    }
                },
        ) {
            if (app.prefs.grid) thirds(skin)
            tilt?.let { level(skin, it) }
            target?.let { brackets(skin, it, 30.dp.toPx() * grip.value, found) }
            if (blink > 0f) drawRect(Color.Black.copy(alpha = blink))
        }
        if (desk.zoomed) Say("${(desk.zoom * 10).roundToInt() / 10f}×", Modifier.align(Alignment.TopCenter).padding(top = 10.dp), skin.ink, 15, FontWeight.Medium, engraved = true)
        if (count > 0) Say("$count", Modifier.align(Alignment.Center).semantics { liveRegion = LiveRegionMode.Assertive }, skin.ink, 112, FontWeight.Normal, engraved = true)
        (desk.status as? CameraStatus.Trouble)?.let {
            Box(Modifier.fillMaxSize().ground(skin), Alignment.Center) {
                Column(Modifier.padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Say(it.message, size = 16, align = TextAlign.Center)
                    Do("try again", { desk.retry() }, strong = true, size = 15)
                }
            }
        }
    }
}

private fun DrawScope.thirds(skin: Skin) {
    val c = skin.ink.copy(alpha = 0.30f); val w = 0.7.dp.toPx()
    for (i in 1..2) {
        drawLine(c, Offset(size.width * i / 3f, 0f), Offset(size.width * i / 3f, size.height), w)
        drawLine(c, Offset(0f, size.height * i / 3f), Offset(size.width, size.height * i / 3f), w)
    }
}

/** Two short marks for true level and one line that tilts with the phone; they join when it is straight. */
private fun DrawScope.level(skin: Skin, tilt: Float) {
    val straight = abs(tilt) < 0.7f
    val far = 62.dp.toPx(); val near = 40.dp.toPx(); val pen = 1.6.dp.toPx()
    val fixed = if (straight) skin.accent else skin.ink.copy(alpha = 0.7f)
    drawLine(fixed, Offset(center.x - far, center.y), Offset(center.x - near - 5.dp.toPx(), center.y), pen, StrokeCap.Round)
    drawLine(fixed, Offset(center.x + near + 5.dp.toPx(), center.y), Offset(center.x + far, center.y), pen, StrokeCap.Round)
    rotate(if (straight) 0f else tilt, center) {
        drawLine(if (straight) skin.accent else skin.ink, Offset(center.x - near, center.y), Offset(center.x + near, center.y), pen, StrokeCap.Round)
    }
}

/** Corner marks, the same ones as in the app's icon. */
fun DrawScope.brackets(skin: Skin, at: Offset, half: Float, firm: Boolean) {
    val arm = half * 0.42f
    val path = Path()
    for ((sx, sy) in listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)) {
        val x = at.x + sx * half; val y = at.y + sy * half
        path.moveTo(x - sx * arm, y); path.lineTo(x, y); path.lineTo(x, y - sy * arm)
    }
    drawPath(path, Color.Black.copy(alpha = 0.35f), style = Stroke(3.4.dp.toPx(), cap = StrokeCap.Round))
    drawPath(path, if (firm) skin.accent else skin.ink, style = Stroke((if (firm) 2.2.dp else 1.6.dp).toPx(), cap = StrokeCap.Round))
}

/** One line at the top that says what went wrong. Tap to put it away. */
@Composable
fun BoxScope.Notice(text: String, onDone: () -> Unit) {
    val skin = LocalSkin.current
    LaunchedEffect(text) { delay(9000); onDone() }
    Box(
        Modifier.align(Alignment.TopCenter).fillMaxWidth().ground(skin).pointerInput(text) { detectTapGestures { onDone() } }
            .padding(horizontal = 24.dp, vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Assertive }.testTag("notice"),
    ) { Say(text, size = 14, align = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
}
