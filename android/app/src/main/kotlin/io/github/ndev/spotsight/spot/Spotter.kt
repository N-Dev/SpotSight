package io.github.ndev.spotsight.spot

import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import io.github.ndev.spotsight.App
import io.github.ndev.spotsight.SENS
import io.github.ndev.spotsight.ai.BitmapFrame
import io.github.ndev.spotsight.ai.Model
import io.github.ndev.spotsight.camera.FrameSink
import io.github.ndev.spotsight.core.things.Answer
import io.github.ndev.spotsight.core.things.Classifier
import io.github.ndev.spotsight.core.things.Guess
import io.github.ndev.spotsight.core.things.Looks
import io.github.ndev.spotsight.core.things.Menu
import io.github.ndev.spotsight.core.things.Picks
import io.github.ndev.spotsight.core.things.PlateLooker
import io.github.ndev.spotsight.core.things.PlateSeen
import io.github.ndev.spotsight.core.things.Specialist
import io.github.ndev.spotsight.core.things.Thing
import io.github.ndev.spotsight.core.things.ThingDetector
import io.github.ndev.spotsight.core.things.ThingTracker
import io.github.ndev.spotsight.debug.DebugLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

/** Something boxed on the live picture. Boxes are fractions of the frame. */
class Shown(
    val id: Int,
    val box: DoubleArray,
    val kind: Int,
    val group: String,
    val title: String,
    val p: Double,
    /** Its number plate, if that's being read. */
    val plate: String? = null,
    /** Debug mode: what the finder calls it and how often each specialist has looked. */
    val debug: String = "",
)

/** What Aim makes of the middle of the picture. */
class Aimed(val guesses: List<Guess>, val living: Boolean, val group: String)

data class SpotUi(
    val ready: Boolean = false,
    val status: String = "Starting the AI…",
    val frameW: Int = 0,
    val frameH: Int = 0,
    val things: List<Shown> = emptyList(),
    val aimed: Aimed? = null,
    val fps: Double = 0.0,
    val msFind: Double = 0.0,
    val msLook: Double = 0.0,
    val lookedAt: String = "",
    val finder: String = "",
    val resting: Boolean = false,
    val frames: Long = 0,
    val times: List<Float> = emptyList(),
)

/** The picture as it was when it was tapped, and what was boxed in it. */
class Frozen(val picture: Bitmap, val things: List<Shown>, val pick: Shown?, val spot: DoubleArray?)

/** The menu group each kind of thing is in ("vehicles", "animals"...), for its colour. */
val GROUP_OF: Array<String> = Array(80) { "" }.also { a -> for (g in Menu.root.children) for (k in g.kinds) a[k.coco] = g.id }

/**
 * Live spotting. The finder looks at every frame (or as many as the phone manages) and things are followed
 * from frame to frame. The specialists that are ticked look at one thing at a time on another thread, new
 * things first and the biggest of those, so they never hold up the picture.
 *
 * In Aim the finder rests, and the namers look at the middle of the picture instead.
 */
class Spotter(private val app: App) : FrameSink {
    val ui = MutableStateFlow(SpotUi())
    private val lock = Any()

    /**
     * What the screen wants: a new one of these each time spotting starts, null when it's stopped. The camera's
     * thread picks it up with the next frame, so starting and stopping never make the screen wait for a frame
     * (or a model that's still loading).
     */
    private class Session(val aim: Boolean)

    @Volatile
    private var want: Session? = null

    /** The one being worked on (the camera's thread). */
    private var now: Session? = null
    private val detector = ThingDetector()
    private val tracker = ThingTracker()
    private var frame: BitmapFrame? = null
    private var last: Bitmap? = null
    private var lastT = 0.0
    private var fps = 0.0
    private var nextAt = 0.0
    private var emptySince = 0.0
    private val times = ArrayDeque<Float>()

    // ---- which finder: Auto moves to the light one if this phone can't keep up with the standard one
    private var slow = false
    private val recent = ArrayDeque<Double>()

    // ---- the specialists' thread
    private val lookThread = Executors.newSingleThreadExecutor { r -> Thread(r, "spot-look").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val looker by lazy { Looker(app) }
    private val aimer by lazy { Looker(app) }

    @Volatile
    private var looking = false
    private var msLook = 0.0
    private var lookedAt = ""

    // ---- Aim
    private var general: FloatArray? = null
    private val species = Looks(5)

    fun finder(): Model = when (app.prefs.finder) {
        "tiny" -> Model.TINY
        "nano" -> Model.NANO
        else -> if (slow) Model.NANO else Model.TINY
    }

    fun start(aim: Boolean) {
        want = Session(aim)
        ui.update { it.copy(ready = false, status = if (aim) "Loading the namers…" else "Starting the AI…", things = emptyList(), aimed = null) }
    }

    fun stop() {
        want = null
        ui.update { it.copy(things = emptyList(), aimed = null) }
    }

    private fun reset() {
        tracker.clear()
        general = null
        species.clear()
        lastT = 0.0
        fps = 0.0
        nextAt = 0.0
        emptySince = 0.0
    }

    /** Runs `f` while no model is in use here (to free them), unless spotting is going on. */
    fun whenIdle(f: () -> Unit) {
        synchronized(lock) { if (want == null && !looking) f() }
    }

    override fun wants(timeMs: Double): Boolean {
        val w = want ?: return false
        return (w !== now || timeMs >= nextAt) && !app.engine.testing
    }

    override fun onFrame(bitmap: Bitmap, timeMs: Double) {
        synchronized(lock) {
            val w = want ?: return
            if (w !== now) {
                now = w
                reset()
            }
            last = bitmap
            try {
                if (w.aim) aimAt(bitmap, timeMs) else spot(bitmap, timeMs)
            } catch (e: Throwable) {
                // A model that won't load, say: try again in a while rather than with every frame.
                nextAt = timeMs + 2000
                show { it.copy(ready = false, status = "The AI couldn’t start", things = emptyList(), aimed = null) }
                throw e
            }
        }
    }

    /** Changes what's on the screen, unless spotting was stopped or restarted during this frame. */
    private fun show(f: (SpotUi) -> SpotUi) {
        if (want === now) ui.update(f)
    }

    private fun clock(t: Double) {
        if (lastT > 0) {
            val inst = 1000 / maxOf(1.0, t - lastT)
            fps = if (fps == 0.0) inst else fps * 0.85 + inst * 0.15
        }
        lastT = t
    }

    // ---------------------------------------------------------------- live
    private fun spot(bitmap: Bitmap, t: Double) {
        val model = finder()
        val net = app.engine.net(model)
        val f = frame?.also { it.bitmap = bitmap } ?: BitmapFrame(bitmap).also { frame = it }
        val conf = SENS[app.prefs.sensitivity] ?: 0.35
        val res = detector.detect(f, net, conf * ThingTracker.WEAK)
        tracker.update(res.dets, t, conf)
        val picks = app.prefs.picks
        val seen = tracker.shown().filter { picks.has(it.kind) }
        look(bitmap, seen, picks, t)
        if (model == Model.TINY && app.prefs.finder == "auto") keepUp(res.msTotal)
        clock(t)
        // Nothing about for a few seconds: look less often. Hot: look less often still.
        if (tracker.things.isNotEmpty() || emptySince == 0.0) emptySince = t
        val resting = t - emptySince > 3000
        val gap = maxOf(if (resting) 220.0 else 0.0, cooling(t))
        // Every other camera frame is plenty to follow things with, and half the heat.
        nextAt = t + maxOf(gap, 55.0)
        publish(seen, res.width, res.height, res.msTotal, model, resting)
    }

    private fun publish(seen: List<Thing>, w: Int, h: Int, ms: Double, model: Model, resting: Boolean) {
        val debug = app.prefs.debug
        if (debug) {
            times.addLast(ms.toFloat())
            while (times.size > 90) times.removeFirst()
        } else {
            times.clear()
        }
        val things = seen.map { shown(it, debug) }
        val recentTimes = if (debug) times.toList() else emptyList()
        show {
            it.copy(
                ready = true, status = "", frameW = w, frameH = h, things = things, aimed = null,
                fps = fps, msFind = ms, msLook = msLook, lookedAt = lookedAt, finder = model.key, resting = resting,
                frames = it.frames + 1, times = recentTimes,
            )
        }
    }

    private fun shown(t: Thing, debug: Boolean): Shown {
        // The most exact name there is: what a specialist said, or else what the finder did.
        // An exact kind has to be fairly likely to be worth more than the finder's word for it.
        val named = NAMERS.firstNotNullOfOrNull { s -> t.looks[s]?.top(1)?.firstOrNull()?.takeIf { s != Specialist.FINER || it.p >= 0.25 } }
        val plate = t.looks[Specialist.PLATES]?.plate
        val d = if (debug) "#${t.id} ${Menu.names[t.kind]} %.2f ${t.looks.entries.joinToString(" ") { "${it.key.key}×${it.value.count}" }}".format(t.score) else ""
        return Shown(
            t.id, t.box, t.kind, GROUP_OF[t.kind], named?.name ?: Menu.names[t.kind], named?.p ?: t.score,
            plate?.result?.text?.takeIf { plate.sure }, d,
        )
    }

    /** Gives the specialists' thread its next look, if it's free and something is due one. */
    private fun look(bitmap: Bitmap, seen: List<Thing>, picks: Picks, t: Double) {
        // What was unticked is forgotten straight away.
        for (s in seen) s.looks.keys.retainAll { it in picks.active }
        if (looking || picks.active.isEmpty()) return
        var best: Pair<Thing, Specialist>? = null
        var rank = Double.NEGATIVE_INFINITY
        for (s in seen) {
            val size = (s.box[2] - s.box[0]) * (s.box[3] - s.box[1])
            for (sp in specialistsFor(s.kind, picks)) {
                val l = s.looks[sp]
                if (l != null && !l.due(t)) continue
                val r = -(l?.count ?: 0) + size
                if (r > rank) {
                    rank = r
                    best = s to sp
                }
            }
        }
        val (thing, sp) = best ?: return
        val looks = thing.looks.getOrPut(sp) { Looks() }
        val w = bitmap.width
        val h = bitmap.height
        val crop = if (sp == Specialist.PLATES) {
            val r = PlateLooker.region(thing.box, w, h)
            Looker.shrink(bitmap, doubleArrayOf(r.x.toDouble(), r.y.toDouble(), r.w.toDouble(), r.h.toDouble()), Looker.VEHICLE_SIDE)
        } else {
            looker.crop(bitmap, Classifier.square(thing.box, w, h))
        }
        looking = true
        val kind = thing.kind
        lookThread.execute {
            val t0 = System.nanoTime()
            try {
                val (reads, names) = app.engine.using {
                    when (sp) {
                        Specialist.PLATES -> looker.plate(crop) to null
                        Specialist.BREEDS -> null to looker.breed(crop)
                        Specialist.BIRDS -> null to looker.bird(crop)
                        else -> null to looker.finer(crop)
                    }
                }
                synchronized(lock) {
                    // It may have gone, or turned out to be something else, meanwhile.
                    if (thing.kind == kind && thing.looks[sp] === looks) {
                        if (reads != null) {
                            val p = looks.plate ?: PlateSeen().also { looks.plate = it }
                            val before = p.sure
                            p.add(reads)
                            looks.add(p.result?.takeIf { p.sure }?.let { listOf(Guess(it.text, it.score)) } ?: emptyList(), t)
                            if (p.sure && !before) app.haptic()
                        } else {
                            looks.add(names!!, t)
                        }
                    }
                    val ms = (System.nanoTime() - t0) / 1e6
                    msLook = if (msLook == 0.0) ms else msLook * 0.7 + ms * 0.3
                    lookedAt = sp.key
                }
            } catch (e: Throwable) {
                synchronized(lock) { looks.looked(t) }
                DebugLog.error("look", "A closer look failed (${sp.key})", e)
            } finally {
                crop.recycle()
                looking = false
            }
        }
    }

    // ---------------------------------------------------------------- Aim
    private fun aimAt(bitmap: Bitmap, t: Double) {
        val t0 = System.nanoTime()
        val crop = aimer.crop(bitmap, Classifier.centre(bitmap.width, bitmap.height))
        val nature = Specialist.NATURE in app.prefs.picks.active
        try {
            val now = aimer.askGeneral(crop)
            // Fades quickly enough to follow the phone from one thing to the next.
            val g = general
            val a = if (g == null) now else Answer(now.labels, FloatArray(g.size) { g[it] * 0.55f + now.p[it] * 0.45f })
            general = a.p
            val living = aimer.alive(a)
            val aimed = if (nature && living) {
                species.add(aimer.species(crop).top(5), t)
                Aimed(species.top(3), true, "nature")
            } else {
                species.clear()
                Aimed(a.everyday(3), living, "")
            }
            clock(t)
            val ms = (System.nanoTime() - t0) / 1e6
            nextAt = t + maxOf(120.0, cooling(t))
            show {
                it.copy(
                    ready = true, status = "", frameW = bitmap.width, frameH = bitmap.height, things = emptyList(), aimed = aimed, fps = fps, msFind = 0.0,
                    msLook = ms, lookedAt = if (aimed.group == "nature") "general, nature" else "general", finder = "aim", resting = false,
                    frames = it.frames + 1, times = emptyList(),
                )
            }
        } finally {
            crop.recycle()
        }
    }

    // ---------------------------------------------------------------- keeping up and keeping cool
    private fun keepUp(ms: Double) {
        recent.addLast(ms)
        if (recent.size > 24) recent.removeFirst()
        // The first few frames are slow on any phone.
        if (recent.size == 24 && recent.sorted()[12] > 130) {
            slow = true
            recent.clear()
            DebugLog.add("spot", "The standard finder is too slow here: using the light one")
        }
    }

    private var heatAt = 0.0
    private var heatGap = 0.0

    /** The gap to leave between frames (ms) when the phone is getting hot. Checked every few seconds. */
    private fun cooling(t: Double): Double {
        if (t - heatAt < 4000) return heatGap
        heatAt = t
        if (Build.VERSION.SDK_INT >= 29) {
            val now = when (app.getSystemService(PowerManager::class.java)?.currentThermalStatus ?: 0) {
                0, 1 -> 0.0
                2 -> 120.0
                3 -> 300.0
                else -> 700.0
            }
            if (now != heatGap) DebugLog.add("spot", if (now > 0) "Warm: leaving ${now.toInt()} ms between frames" else "Cool again: full speed")
            heatGap = now
        }
        return heatGap
    }

    // ---------------------------------------------------------------- tapping
    /**
     * Freezes the last frame. `x`, `y`: where it was tapped, in fractions of the frame (null: the middle, as
     * Aim sees it). Waits for the frame being analysed, so not on the main thread.
     */
    fun freeze(x: Double?, y: Double?): Frozen? = synchronized(lock) {
        // No frame yet since spotting (re)started: `last` is from before.
        val b = last?.takeIf { want != null && want === now } ?: return null
        val picture = b.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        val things = ui.value.things
        if (x == null || y == null) return Frozen(picture, things, null, Classifier.centre(b.width, b.height).fractions(b.width, b.height))
        val pick = things.filter { x >= it.box[0] && x <= it.box[2] && y >= it.box[1] && y <= it.box[3] }
            .minByOrNull { (it.box[2] - it.box[0]) * (it.box[3] - it.box[1]) }
        Frozen(picture, things, pick, if (pick == null) around(x, y, b.width, b.height) else null)
    }

    companion object {
        /** In the order they're believed. */
        private val NAMERS = listOf(Specialist.BREEDS, Specialist.BIRDS, Specialist.FINER)

        /** Which of the ticked specialists have something to say about this kind of thing. People are never looked at closer. */
        fun specialistsFor(kind: Int, picks: Picks): List<Specialist> = buildList {
            if (kind == 0) return@buildList
            if (kind in Menu.PLATED && picks.has(Specialist.PLATES)) add(Specialist.PLATES)
            when {
                kind == Menu.DOG && picks.has(Specialist.BREEDS) -> add(Specialist.BREEDS)
                kind == Menu.BIRD && picks.has(Specialist.BIRDS) -> add(Specialist.BIRDS)
                picks.has(Specialist.FINER) -> add(Specialist.FINER)
            }
        }

        fun DoubleArray.fractions(w: Int, h: Int) = doubleArrayOf(this[0] / w, this[1] / h, (this[0] + this[2]) / w, (this[1] + this[3]) / h)

        /** A square round a spot that was tapped where nothing is boxed. */
        fun around(x: Double, y: Double, w: Int, h: Int, part: Double = 0.42): DoubleArray {
            val s = minOf(w, h) * part
            val l = (x * w - s / 2).coerceIn(0.0, w - s)
            val t = (y * h - s / 2).coerceIn(0.0, h - s)
            return doubleArrayOf(l, t, s, s).fractions(w, h)
        }
    }
}
