package com.asoc.picturethis.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.OrientationEventListener
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** Tilt of the phone away from level, in degrees, or null when it lies too flat to say or has no sensor. */
@Composable
fun rememberTilt(on: Boolean): State<Float?> {
    val context = LocalContext.current
    val tilt = remember { mutableStateOf<Float?>(null) }
    DisposableEffect(on) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (!on || sensor == null) { tilt.value = null; return@DisposableEffect onDispose { } }
        var x = 0f; var y = 0f; var z = 0f; var first = true
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
            override fun onSensorChanged(e: SensorEvent) {
                val k = if (first) 1f else 0.14f
                first = false
                x += (e.values[0] - x) * k; y += (e.values[1] - y) * k; z += (e.values[2] - z) * k
                val flat = hypot(x, y)
                val next = if (flat < abs(z) * 0.35f) null else {
                    val a = atan2(x, y) * 180f / PI.toFloat()
                    // Measured from the nearest upright position, so it works held either way.
                    val near = Math.round(a / 90f) * 90f
                    // Steps of a fifth of a degree: finer than the line can show, and still when the phone is still.
                    Math.round((a - near) * 5f) / 5f
                }
                if (next != tilt.value) tilt.value = next
            }
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager.unregisterListener(listener) }
    }
    return tilt
}

/** Follows how the phone is held, so photos are upright even with rotation locked. */
@Composable
fun FollowRotation(onRotation: (Int) -> Unit) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val l = object : OrientationEventListener(context) {
            override fun onOrientationChanged(o: Int) {
                if (o == ORIENTATION_UNKNOWN) return
                onRotation(when (o) { in 45 until 135 -> Surface.ROTATION_270; in 135 until 225 -> Surface.ROTATION_180; in 225 until 315 -> Surface.ROTATION_90; else -> Surface.ROTATION_0 })
            }
        }
        if (l.canDetectOrientation()) l.enable()
        onDispose { l.disable() }
    }
}
