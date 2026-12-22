package com.asoc.picturethis.camera

import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.asoc.picturethis.Pictures
import com.asoc.picturethis.core.CameraScales
import com.asoc.picturethis.core.Rings
import com.asoc.picturethis.core.Scale
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/** One lens a person can pick: a real lens behind the back camera's zoom, or the front camera. */
class LensStop(val label: String, val zoom: Float, val front: Boolean)

/** A ring on the camera. It exists only when the camera reports that the control works. */
class CameraRing(val id: String, val name: String, val scale: Scale, val value: Int, val turn: (Int) -> Unit)

sealed interface CameraStatus {
    data object Starting : CameraStatus
    data object Ready : CameraStatus
    data class Trouble(val message: String) : CameraStatus
}

/** What the open camera says it can do. Everything the rings offer comes from here. */
private class Report(
    val evMin: Int, val evMax: Int, val evStep: Float,
    val speeds: List<Long>, val isos: List<Int>,
    val focus: List<Float>, val focusInMetres: Boolean,
    val whites: List<Int>,
    val lockExposure: Boolean, val lockWhite: Boolean, val flash: Boolean,
    val minZoom: Float, val maxZoom: Float,
)

/**
 * The one owner of the camera. CameraX runs the preview and the capture; manual values go through Camera2 request
 * options on the same session.
 */
@OptIn(ExperimentalCamera2Interop::class)
class CameraDesk(private val context: Context) {
    var status by mutableStateOf<CameraStatus>(CameraStatus.Starting)
        private set
    var lenses by mutableStateOf<List<LensStop>>(emptyList())
        private set
    var lens by mutableStateOf(0)
        private set
    var rings by mutableStateOf<List<CameraRing>>(emptyList())
        private set
    var ringId by mutableStateOf("light")
    var zoom by mutableStateOf(1f)
        private set
    var locked by mutableStateOf(false)
        private set
    var canLock by mutableStateOf(false)
        private set
    /** Null when the camera has no flash, otherwise an ImageCapture.FLASH_MODE_ value. */
    var flash by mutableStateOf<Int?>(null)
        private set
    var taking by mutableStateOf(false)
        private set

    // Settings of the person's own choosing. They stay when the camera is closed and opened again.
    private var ev = 0
    private var speed = AUTO
    private var iso = AUTO
    private var focus = AUTO
    private var white = 0

    private val main = ContextCompat.getMainExecutor(context)
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var capture: ImageCapture? = null
    private var report: Report? = null
    private var front = false
    private var owner: LifecycleOwner? = null
    private var view: PreviewView? = null
    @Volatile private var metered: Pair<Long, Int>? = null
    var rotation = 0
        set(value) { field = value; capture?.targetRotation = value }

    val ring: CameraRing? get() = rings.firstOrNull { it.id == ringId } ?: rings.firstOrNull()

    fun open(owner: LifecycleOwner, view: PreviewView) {
        this.owner = owner
        this.view = view
        status = CameraStatus.Starting
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try { provider = future.get(); if (this.view === view) bind() } catch (e: Exception) { status = CameraStatus.Trouble("This phone's camera did not start.") }
        }, main)
    }

    fun close() {
        provider?.unbindAll()
        camera = null; capture = null; owner = null; view = null
        taking = false
    }

    fun release() = close()

    fun retry() { val o = owner; val v = view; if (o != null && v != null) open(o, v) }

    private fun has(selector: CameraSelector) = try { provider?.hasCamera(selector) == true } catch (_: Exception) { false }

    private fun bind() {
        val provider = provider ?: return
        val owner = owner ?: return
        val view = view ?: return
        val hasBack = has(CameraSelector.DEFAULT_BACK_CAMERA); val hasFront = has(CameraSelector.DEFAULT_FRONT_CAMERA)
        if (!hasBack && !hasFront) { status = CameraStatus.Trouble("No camera found. You can still import a photo."); return }
        if (front && !hasFront) front = false
        if (!front && !hasBack) front = true
        val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val shape = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)).build()
        val previewBuilder = Preview.Builder().setResolutionSelector(shape)
        Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                val t = result.get(CaptureResult.SENSOR_EXPOSURE_TIME); val s = result.get(CaptureResult.SENSOR_SENSITIVITY)
                if (t != null && s != null && result.get(CaptureResult.CONTROL_AE_MODE) != CameraMetadata.CONTROL_AE_MODE_OFF) metered = t to s
            }
        })
        val preview = previewBuilder.build().apply { setSurfaceProvider(view.surfaceProvider) }
        val still = ImageCapture.Builder().setResolutionSelector(shape).setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setJpegQuality(96).setTargetRotation(rotation).build()
        try {
            provider.unbindAll()
            val c = provider.bindToLifecycle(owner, selector, UseCaseGroup.Builder().addUseCase(preview).addUseCase(still).build())
            camera = c; capture = still
            val r = read(c); report = r
            lenses = stops(c, r, hasBack, hasFront)
            lens = lenses.indexOfFirst { it.front == front && (front || abs(it.zoom - zoom) < 0.02f) }.takeIf { it >= 0 }
                ?: lenses.indexOfFirst { it.front == front && abs(it.zoom - 1f) < 0.02f }.coerceAtLeast(0)
            zoom = lenses[lens].zoom
            c.cameraControl.setZoomRatio(zoom.coerceIn(r.minZoom, r.maxZoom))
            flash = if (r.flash) (flash ?: ImageCapture.FLASH_MODE_OFF) else null
            still.flashMode = flash ?: ImageCapture.FLASH_MODE_OFF
            canLock = r.lockExposure || r.lockWhite
            locked = false
            // Keep earlier settings only where this camera supports them.
            if (speed !in -1 until r.speeds.size || iso !in -1 until r.isos.size) { speed = AUTO; iso = AUTO }
            if (focus !in -1 until r.focus.size) focus = AUTO
            if (white !in r.whites.indices) white = 0
            ev = ev.coerceIn(r.evMin, r.evMax)
            apply()
            c.cameraInfo.cameraState.observe(owner) { s -> watch(s) }
            status = CameraStatus.Ready
        } catch (e: Exception) {
            status = CameraStatus.Trouble("The camera could not be opened. Close other camera apps and try again.")
        }
    }

    private fun watch(s: CameraState) {
        val e = s.error
        status = when {
            e == null -> if (s.type == CameraState.Type.OPEN) CameraStatus.Ready else status
            e.code == CameraState.ERROR_CAMERA_IN_USE || e.code == CameraState.ERROR_MAX_CAMERAS_IN_USE -> CameraStatus.Trouble("Another app is using the camera. Close it and try again.")
            e.code == CameraState.ERROR_CAMERA_DISABLED -> CameraStatus.Trouble("The camera is turned off on this phone.")
            e.code == CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> CameraStatus.Trouble("Do Not Disturb is blocking the camera.")
            e.code == CameraState.ERROR_OTHER_RECOVERABLE_ERROR -> status
            else -> CameraStatus.Trouble("The camera stopped. Try again.")
        }
    }

    private fun read(c: Camera): Report {
        val i = Camera2CameraInfo.from(c.cameraInfo)
        fun <T> get(k: CameraCharacteristics.Key<T>): T? = try { i.getCameraCharacteristic(k) } catch (_: Exception) { null }
        val can = get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val manual = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in can
        val times = get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val sens = get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val near = get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val af = get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
        val calibration = get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION) ?: 0
        val state = c.cameraInfo.exposureState
        val whites = (get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: IntArray(0)).toList()
        val z = c.cameraInfo.zoomState.value
        return Report(
            evMin = if (state.isExposureCompensationSupported) state.exposureCompensationRange.lower else 0,
            evMax = if (state.isExposureCompensationSupported) state.exposureCompensationRange.upper else 0,
            evStep = state.exposureCompensationStep.toFloat(),
            speeds = if (manual && times != null) CameraScales.speeds(times.lower, minOf(times.upper, LONGEST)) else emptyList(),
            isos = if (manual && sens != null) CameraScales.isos(sens.lower, sens.upper) else emptyList(),
            focus = if (near > 0f && CameraMetadata.CONTROL_AF_MODE_OFF in af && (manual || CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_READ_SENSOR_SETTINGS in can)) CameraScales.focus(near) else emptyList(),
            focusInMetres = calibration == CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE || calibration == CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED,
            whites = WHITES.keys.filter { it in whites },
            lockExposure = get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE) == true,
            lockWhite = get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE) == true,
            flash = c.cameraInfo.hasFlashUnit(),
            minZoom = z?.minZoomRatio ?: 1f, maxZoom = z?.maxZoomRatio ?: 1f,
        )
    }

    /** Real lenses, named by the focal length a photographer would call them. */
    private fun stops(c: Camera, r: Report, back: Boolean, hasFront: Boolean): List<LensStop> {
        val list = ArrayList<LensStop>()
        if (back) {
            val known = if (front) null else backStops(c, r)
            backLenses = known ?: backLenses ?: listOf(LensStop("back", 1f, false))
            list += backLenses!!
        }
        if (hasFront) list += LensStop("front", 1f, true)
        return list
    }

    private var backLenses: List<LensStop>? = null

    private fun backStops(c: Camera, r: Report): List<LensStop> {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        fun equivalent(id: String): Float? = try {
            val k = manager.getCameraCharacteristics(id)
            val f = k.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull()
            val s = k.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            if (f != null && s != null && s.width > 0f) CameraScales.equivalent(f, s.width, s.height) else null
        } catch (_: Exception) { null }
        val id = Camera2CameraInfo.from(c.cameraInfo).cameraId
        val main = equivalent(id) ?: return listOf(LensStop("back", 1f, false))
        val others = try { manager.getCameraCharacteristics(id).physicalCameraIds.mapNotNull(::equivalent) } catch (_: Exception) { emptyList() }
        return CameraScales.stops(main, others, r.minZoom, r.maxZoom).map { LensStop(it.label, it.zoom, false) }
            .ifEmpty { listOf(LensStop("back", 1f, false)) }
    }

    fun chooseLens(i: Int) {
        val next = lenses.getOrNull(i) ?: return
        lens = i
        zoom = next.zoom
        if (next.front != front) { front = next.front; status = CameraStatus.Starting; bind() }
        else camera?.cameraControl?.setZoomRatio(next.zoom)
    }

    /** Pinch zoom within what the camera reports. The mounted lens follows. */
    fun zoomBy(factor: Float) {
        val r = report ?: return
        zoom = (zoom * factor).coerceIn(r.minZoom, r.maxZoom)
        camera?.cameraControl?.setZoomRatio(zoom)
        val i = lenses.indices.filter { lenses[it].front == front && lenses[it].zoom <= zoom * 1.01f }.maxByOrNull { lenses[it].zoom }
        if (i != null) lens = i
    }

    val zoomed: Boolean get() = lenses.getOrNull(lens)?.let { abs(it.zoom - zoom) > 0.03f } ?: false

    // Manual values

    private val manualExposure get() = speed != AUTO && iso != AUTO

    private fun apply() {
        val c = camera ?: return
        val r = report ?: return
        val o = CaptureRequestOptions.Builder()
        if (manualExposure) {
            o.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            o.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, r.speeds[speed])
            o.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, r.isos[iso])
        } else if (locked && r.lockExposure) o.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
        if (locked && r.lockWhite) o.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, true)
        if (focus != AUTO) {
            o.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            o.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, r.focus[focus])
        }
        r.whites.getOrNull(white)?.let { if (it != CameraMetadata.CONTROL_AWB_MODE_AUTO) o.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, it) }
        Camera2CameraControl.from(c.cameraControl).setCaptureRequestOptions(o.build())
        if (!manualExposure && r.evMax > r.evMin) c.cameraControl.setExposureCompensationIndex(ev)
        rings = build(r)
    }

    private fun build(r: Report): List<CameraRing> = buildList {
        if (!manualExposure && r.evMax > r.evMin) {
            val per = (1f / r.evStep).roundToInt().coerceAtLeast(1)
            add(CameraRing("light", "light", Scale(r.evMax - r.evMin + 1, 1.coerceAtLeast(per), (220f / (r.evMax - r.evMin + 1)).coerceIn(4f, 12f), { Rings.evText(it + r.evMin, per) }, { "${((it + r.evMin) / per)}".replace('-', '−') }), ev - r.evMin) { ev = it + r.evMin; apply() })
        }
        if (r.focus.isNotEmpty()) add(
            CameraRing("focus", "focus", Scale(r.focus.size + 1, 5, 6f, { focusText(r, it - 1) }, { if (it == 0) "auto" else if (r.focusInMetres) focusText(r, it - 1) else "${(it - 1) * 100 / (r.focus.size - 1)}" }), focus + 1) { focus = it - 1; apply() },
        )
        if (r.speeds.isNotEmpty() && r.isos.isNotEmpty()) {
            add(CameraRing("speed", "speed", Scale(r.speeds.size + 1, 3, 11f, { if (it == 0) "auto" else CameraScales.speedText(r.speeds[it - 1]) }, { if (it == 0) "auto" else CameraScales.speedText(r.speeds[it - 1]).removePrefix("1/").removeSuffix(" s").let { t -> if (r.speeds[it - 1] >= 300_000_000L) "$t″" else t } }), speed + 1) { v ->
                exposure(r, v - 1, iso, bySpeed = true)
            })
            add(CameraRing("iso", "iso", Scale(r.isos.size + 1, 3, 11f, { if (it == 0) "auto" else "${r.isos[it - 1]}" }, { if (it == 0) "auto" else "${r.isos[it - 1]}" }), iso + 1) { v ->
                exposure(r, speed, v - 1, bySpeed = false)
            })
        }
        if (r.whites.size > 1) add(CameraRing("white", "white", Scale(r.whites.size, 1, 34f, { WHITES.getValue(r.whites[it]) }, { WHITES.getValue(r.whites[it]) }), white) { white = it; apply() })
    }

    private fun focusText(r: Report, i: Int) = when {
        i < 0 -> "auto"
        r.focusInMetres -> CameraScales.distanceText(r.focus[i])
        i == 0 -> "far"
        else -> "${i * 100 / (r.focus.size - 1)}"
    }

    /**
     * Shutter and ISO go manual together, because a phone cannot meter with only one of them. The one that was not
     * touched starts from what the camera had just measured.
     */
    private fun exposure(r: Report, newSpeed: Int, newIso: Int, bySpeed: Boolean) {
        val touched = if (bySpeed) newSpeed else newIso
        if (touched == AUTO) { speed = AUTO; iso = AUTO } else {
            val m = metered ?: (16_666_666L to 200)
            speed = if (newSpeed == AUTO) CameraScales.nearest(r.speeds, m.first) else newSpeed
            iso = if (newIso == AUTO) CameraScales.nearestIso(r.isos, m.second) else newIso
        }
        locked = false
        apply()
    }

    fun toggleLock() { locked = !locked; apply() }

    fun nextFlash() {
        flash = when (flash) { null -> null; ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO; ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON; else -> ImageCapture.FLASH_MODE_OFF }
        capture?.flashMode = flash ?: ImageCapture.FLASH_MODE_OFF
    }

    /** Focus and meter at a point. Manual focus and manual exposure stay as they are set. */
    fun meter(point: MeteringPoint, done: (Boolean) -> Unit) {
        val c = camera ?: return
        if (locked) { locked = false; apply() }
        var flags = 0
        if (focus == AUTO) flags = flags or FocusMeteringAction.FLAG_AF
        if (!manualExposure) flags = flags or FocusMeteringAction.FLAG_AE
        if (flags == 0) { done(false); return }
        val a = FocusMeteringAction.Builder(point, flags).setAutoCancelDuration(6, TimeUnit.SECONDS).build()
        if (!c.cameraInfo.isFocusMeteringSupported(a)) { done(false); return }
        val f = c.cameraControl.startFocusAndMetering(a)
        f.addListener({ done(try { f.get().isFocusSuccessful } catch (_: Exception) { false }) }, main)
    }

    fun take(done: (Uri?, String?) -> Unit) {
        val still = capture
        if (still == null || taking) return
        taking = true
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "PT_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(now)))
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/" + Pictures.FOLDER)
        }
        val out = ImageCapture.OutputFileOptions.Builder(context.contentResolver, MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values).build()
        still.takePicture(out, main, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) { taking = false; done(r.savedUri, if (r.savedUri == null) "The photo was not saved." else null) }
            override fun onError(e: ImageCaptureException) {
                android.util.Log.w("PT", "capture failed, code ${e.imageCaptureError}", e)
                taking = false
                done(null, when (e.imageCaptureError) {
                    ImageCapture.ERROR_FILE_IO -> "The photo was not saved. Check free space."
                    ImageCapture.ERROR_CAMERA_CLOSED -> "The camera closed before the photo was taken."
                    else -> "The photo was not taken. Try again."
                })
            }
        })
    }

    private companion object {
        const val AUTO = -1
        /** Longer single exposures need a different capture path, so the ring stops here. */
        const val LONGEST = 1_000_000_000L
        val WHITES = linkedMapOf(
            CameraMetadata.CONTROL_AWB_MODE_AUTO to "auto",
            CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT to "bulb",
            CameraMetadata.CONTROL_AWB_MODE_WARM_FLUORESCENT to "warm tube",
            CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT to "tube",
            CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT to "sun",
            CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT to "cloud",
            CameraMetadata.CONTROL_AWB_MODE_TWILIGHT to "dusk",
            CameraMetadata.CONTROL_AWB_MODE_SHADE to "shade",
        )
    }
}
