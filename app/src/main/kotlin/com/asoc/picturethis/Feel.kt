package com.asoc.picturethis

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.staticCompositionLocalOf

/** Clicks you hear and feel. Uses the system's own touch feedback, so it needs no vibration permission. */
class Feel(context: Context, private val prefs: Prefs) {
    private val pool = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
    ).build()
    private val tick = pool.load(context, R.raw.tick, 1)
    private val stop = pool.load(context, R.raw.stop, 1)
    private val swap = pool.load(context, R.raw.swap, 1)
    private val shutter = pool.load(context, R.raw.shutter, 1)
    private var last = 0L
    var view: View? = null

    private fun play(id: Int, volume: Float) { if (prefs.sound) pool.play(id, volume, volume, 1, 0, 1f) }
    private fun touch(constant: Int) { if (prefs.haptics) view?.performHapticFeedback(constant) }

    /** One click of a ring. Fast turns are thinned out so they purr instead of rattling. */
    fun tick(major: Boolean) {
        val now = System.nanoTime() / 1_000_000
        if (now - last < 22 && !major) return
        last = now
        touch(HapticFeedbackConstants.CLOCK_TICK)
        play(tick, if (major) 0.5f else 0.26f)
    }

    /** The ring has reached its end. */
    fun stop() { touch(HapticFeedbackConstants.VIRTUAL_KEY); play(stop, 0.35f) }

    fun swap() { touch(HapticFeedbackConstants.VIRTUAL_KEY); play(swap, 0.4f) }

    fun shutter() {
        touch(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
        play(shutter, 0.7f)
    }

    fun release() = pool.release()
}

val LocalFeel = staticCompositionLocalOf<Feel> { error("no feel") }
