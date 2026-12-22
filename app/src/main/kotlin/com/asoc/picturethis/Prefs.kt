package com.asoc.picturethis

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Settings, kept on the phone. Reading one inside a composable follows its changes. */
class Prefs(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private inner class Flag(private val key: String, default: Boolean) : ReadWriteProperty<Any?, Boolean> {
        private var state by mutableStateOf(store.getBoolean(key, default))
        override fun getValue(thisRef: Any?, property: KProperty<*>) = state
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) { state = value; store.edit().putBoolean(key, value).apply() }
    }

    private inner class Number(private val key: String, default: Int) : ReadWriteProperty<Any?, Int> {
        private var state by mutableStateOf(store.getInt(key, default))
        override fun getValue(thisRef: Any?, property: KProperty<*>) = state
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) { state = value; store.edit().putInt(key, value).apply() }
    }

    /** False is OLED, true is skeuomorphic. */
    var metal by Flag("metal", false)
    var sound by Flag("sound", true)
    var haptics by Flag("haptics", true)
    var leftHanded by Flag("left_handed", false)
    var grid by Flag("grid", false)
    var level by Flag("level", true)
    /** Seconds: 0, 3 or 10. */
    var timer by Number("timer", 0)
}
