package com.asoc.picturethis.widgets

import android.app.PendingIntent
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import com.asoc.picturethis.MainActivity
import com.asoc.picturethis.R
import com.asoc.picturethis.core.Entry
import com.asoc.picturethis.core.Glance
import com.asoc.picturethis.core.Lens
import com.asoc.picturethis.core.ProjectStore
import com.asoc.picturethis.core.Setting
import com.asystemofcells.widgetkit.KitWidget
import com.asystemofcells.widgetkit.Snapshot
import com.asystemofcells.widgetkit.WidgetKit
import java.io.File
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** What the home screen widgets share: a short summary the app keeps, and the words to say it with (docs/WIDGETS.md). */
internal object Home {
    private const val FILE = "projects"
    private const val WAIT = 1200L

    private val ofProjects = arrayOf<Class<out KitWidget>>(LastProjectWidget::class.java, LensesWidget::class.java, ProjectsWidget::class.java)
    private val all = arrayOf<Class<out KitWidget>>(CameraWidget::class.java, *ofProjects)

    private val main = Handler(Looper.getMainLooper())
    private var redraw: Runnable? = null
    private var kept: String? = null
    /** Held here because the settings file only keeps a weak hold on its listeners. */
    private var watch: SharedPreferences.OnSharedPreferenceChangeListener? = null

    /** Once per process, when the app itself opens. Call off the main thread. */
    @Synchronized fun start(app: Context) {
        if (watch != null) return
        watch = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == "timer") WidgetKit.refresh(app, CameraWidget::class.java) }
            .also { settings(app).registerOnSharedPreferenceChangeListener(it) }
        WidgetKit.followTextSize(app, *all)
        WidgetKit.offerPreviews(app, *all)
    }

    /** The app has just listed its projects. Nothing happens unless something a widget shows is different. */
    @Synchronized fun changed(app: Context, projects: List<Entry>) {
        val text = Glance.of(projects).write()
        if (text == kept || !Snapshot.write(app, FILE, text)) return
        kept = text
        // One turn of a ring saves the settings and then the preview: draw once for both.
        redraw?.let(main::removeCallbacks)
        redraw = Runnable { WidgetKit.refresh(app, *ofProjects) }.also { main.postDelayed(it, WAIT) }
    }

    /** The summary, or the projects themselves when the app has not left one yet. */
    fun glance(c: Context): Glance = Snapshot.read(c, FILE)?.let { Glance.read(it.toString()) } ?: Glance.of(store(c).list())

    fun store(c: Context) = ProjectStore(File(c.filesDir, "projects"))
    fun timer(c: Context) = settings(c).getInt("timer", 0)
    private fun settings(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** [way] is read back by [com.asoc.picturethis.core.Way]. */
    fun open(c: Context, way: String): PendingIntent = WidgetKit.open(c, MainActivity::class.java, way)

    /** "30 Dec": a date and not "today", because nothing redraws a widget at midnight. */
    fun day(c: Context, at: Long): String {
        val year = Calendar.getInstance().get(Calendar.YEAR); val then = Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.YEAR)
        return DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), if (year == then) "dMMM" else "dMMMyyyy"), at).toString()
    }
    fun time(c: Context, at: Long): String = DateFormat.getTimeFormat(c).format(Date(at))
    fun stamp(c: Context, at: Long): String = c.getString(R.string.pw_date_time, day(c, at), time(c, at))

    fun used(c: Context, i: Glance.Item): String = if (i.used.isEmpty()) c.getString(R.string.pw_no_changes) else i.used.joinToString(", ") { name(c, it) }

    fun name(c: Context, l: Lens) = c.getString(when (l) {
        Lens.LIGHT -> R.string.pw_light; Lens.FOCUS -> R.string.pw_focus; Lens.SUBJECT -> R.string.pw_subject; Lens.SHADOW -> R.string.pw_shadow
        Lens.AIR -> R.string.pw_air; Lens.GLASS -> R.string.pw_glass; Lens.PROTECT -> R.string.pw_protect
    })

    fun mark(l: Lens) = when (l) {
        Lens.LIGHT -> R.drawable.pw_light; Lens.FOCUS -> R.drawable.pw_focus; Lens.SUBJECT -> R.drawable.pw_subject; Lens.SHADOW -> R.drawable.pw_shadow
        Lens.AIR -> R.drawable.pw_air; Lens.GLASS -> R.drawable.pw_glass; Lens.PROTECT -> R.drawable.pw_protect
    }

    fun word(c: Context, s: Setting) = c.getString(when (s) {
        Setting.OFF -> R.string.pw_set_off; Setting.AS_SHOT -> R.string.pw_set_as_shot; Setting.CLEAR -> R.string.pw_set_clear; Setting.NONE -> R.string.pw_set_none
        Setting.MOON -> R.string.pw_set_moon; Setting.SUN -> R.string.pw_set_sun; Setting.BLURRED -> R.string.pw_set_blurred; Setting.PAINTED -> R.string.pw_set_painted
        Setting.ON -> R.string.pw_set_on; Setting.GOLDEN -> R.string.pw_set_golden; Setting.DUSK -> R.string.pw_set_dusk; Setting.BLUE -> R.string.pw_set_blue
        Setting.NIGHT -> R.string.pw_set_night; Setting.HAZE -> R.string.pw_set_haze; Setting.STARS -> R.string.pw_set_stars; Setting.SILVER -> R.string.pw_set_silver
        Setting.AMBER -> R.string.pw_set_amber; Setting.COBALT -> R.string.pw_set_cobalt; Setting.EMBER -> R.string.pw_set_ember; Setting.LINEN -> R.string.pw_set_linen
        Setting.MOSS -> R.string.pw_set_moss; Setting.ADJUSTED -> R.string.pw_set_adjusted
    })
}
