package io.github.ndev.spotsight

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.mutableIntStateOf
import io.github.ndev.spotsight.ai.Engine
import io.github.ndev.spotsight.camera.CameraHost
import io.github.ndev.spotsight.core.things.Picks
import io.github.ndev.spotsight.data.Db
import io.github.ndev.spotsight.data.Updates
import io.github.ndev.spotsight.spot.Spotter
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** App-wide singletons: settings, storage, the AI engine, the camera and the live spotter. */
class App : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var db: Db
        private set
    lateinit var engine: Engine
        private set
    lateinit var camera: CameraHost
        private set
    val spotter: Spotter by lazy { Spotter(this) }

    /** Checks GitHub for a newer release. */
    val updates: Updates by lazy { Updates(this) }

    /** A photo shared to the app ("Share → SpotSight"), waiting to be looked at. */
    val sharedPhoto = MutableStateFlow<Uri?>(null)

    /** Bumped when something is kept or deleted, so the list reloads. */
    val dataVersion = MutableStateFlow(0)

    fun dataChanged() {
        dataVersion.update { it + 1 }
    }

    /** Background work that mustn't hold up the camera: saving, and loading models. */
    val io = Executors.newSingleThreadExecutor()
    val ioDispatcher by lazy { io.asCoroutineDispatcher() }

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        db = Db(this)
        engine = Engine(this)
        camera = CameraHost(this)
        updates.checkIfDue()
        // Start loading the finder so the camera is ready sooner.
        io.execute { runCatching { engine.net(spotter.finder()) } }
    }

    fun haptic(ms: Long = 14) {
        runCatching {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            v?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // In the background and the phone wants memory: the models load again when they're needed.
        @Suppress("DEPRECATION")
        if (level >= TRIM_MEMORY_BACKGROUND) io.execute { spotter.whenIdle { engine.releaseAll() } }
    }

    companion object {
        lateinit var instance: App
            private set
    }
}

/**
 * Settings, kept in SharedPreferences. Reading one from a screen subscribes it to changes, so screens redraw
 * when a setting changes.
 */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("spotsight", Context.MODE_PRIVATE)
    private val changes = mutableIntStateOf(0)

    private inline fun <T> pref(crossinline get: () -> T, crossinline set: (T) -> Unit) = object : ReadWriteProperty<Any?, T> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): T {
            changes.intValue
            return get()
        }

        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            set(value)
            changes.intValue += 1
        }
    }

    private fun str(key: String, def: String) = pref({ sp.getString(key, def) ?: def }, { sp.edit().putString(key, it).apply() })
    private fun bool(key: String, def: Boolean) = pref({ sp.getBoolean(key, def) }, { sp.edit().putBoolean(key, it).apply() })
    private fun int(key: String, def: Int) = pref({ sp.getInt(key, def) }, { sp.edit().putInt(key, it).apply() })
    private fun long(key: String, def: Long) = pref({ sp.getLong(key, def) }, { sp.edit().putLong(key, it).apply() })

    // ---------------------------------------------------------------- what to spot
    private var picksText by str("picks", "")

    @Volatile
    private var picksCache: Pair<String, Picks>? = null

    /** What's ticked in the menus. */
    var picks: Picks
        get() {
            val s = picksText
            picksCache?.let { if (it.first == s) return it.second }
            return Picks.parse(s).also { picksCache = s to it }
        }
        set(v) {
            picksText = v.write()
        }

    /** low | medium | high */
    var sensitivity by str("sensitivity", "medium")

    /** auto | tiny | nano */
    var finder by str("finder", "auto")

    /** Hold the focus at a distance rather than letting the camera refocus on things close to it. */
    var focusFar by bool("focus_far", false)

    // ---------------------------------------------------------------- app
    var debug by bool("debug", false)

    /** The speed test was offered (once, at first launch). */
    var speedTestOffered by bool("speed_offered", false)

    /** Look for a newer release on GitHub once a day. */
    var updateCheck by bool("update_check", true)
    var lastUpdateCheck by long("update_last", 0L)

    /** The latest release the last check found (JSON), so the update banner shows between checks. */
    var latestRelease by str("update_latest", "")

    // ---------------------------------------------------------------- AI engine
    /** auto | CPU | XNNPACK | NNAPI */
    var accel by str("accel", "auto")

    /** CPU threads; 0 = automatic */
    var threads by int("threads", 0)

    /** Per-model settings found fastest by the speed test, e.g. {"tiny": "XNNPACK:4"}. */
    var tuned by str("tuned", "")

    /** Every setting, for diagnostics. */
    fun all(): Map<String, Any?> = sp.all.toSortedMap()
}

/** How sure the finder must be to show something, by the sensitivity setting. */
val SENS = mapOf("low" to 0.5, "medium" to 0.35, "high" to 0.22)
