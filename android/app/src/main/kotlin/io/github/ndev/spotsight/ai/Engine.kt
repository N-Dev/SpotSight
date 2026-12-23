package io.github.ndev.spotsight.ai

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.providers.NNAPIFlags
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import io.github.ndev.spotsight.App
import io.github.ndev.spotsight.core.Json
import io.github.ndev.spotsight.core.image.Frame
import io.github.ndev.spotsight.core.image.IntRect
import io.github.ndev.spotsight.core.net.OrtNet
import io.github.ndev.spotsight.core.plate.OcrConfig
import io.github.ndev.spotsight.core.plate.PlateBox
import io.github.ndev.spotsight.core.plate.PlatePipeline
import io.github.ndev.spotsight.core.plate.vote
import io.github.ndev.spotsight.core.things.Classifier
import io.github.ndev.spotsight.core.things.ClassifierConfig
import io.github.ndev.spotsight.core.things.Labels
import io.github.ndev.spotsight.core.things.ThingDetector
import io.github.ndev.spotsight.debug.DebugLog
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.withLock

/** The AI models in the app (assets/models, copied from the repository's models/ when it's built). */
enum class Model(val key: String, val asset: String, val label: String) {
    TINY("tiny", "models/things-tiny.onnx", "Finder (standard)"),
    NANO("nano", "models/things-nano.onnx", "Finder (light)"),
    PLATE_FIND("plateFind", "models/plate-detector-384.onnx", "Plate finder"),
    PLATE_FAST("plateFast", "models/plate-ocr-fast.onnx", "Plate reader (live)"),
    PLATE_ACC("plateAcc", "models/plate-ocr-accurate.onnx", "Plate reader (photos)"),
    GENERAL("general", "models/general.onnx", "Exact kinds and dog breeds"),
    NATURE("nature", "models/nature.onnx", "Plants, birds and wildlife"),
    ;

    /**
     * The plate readers take a batch of crops whose size changes from run to run, which XNNPACK and NNAPI
     * don't cope with, and the two namers have 8-bit weights that only ONNX Runtime's own CPU code runs
     * well, so those always use it.
     */
    val cpuOnly: Boolean get() = this != TINY && this != NANO && this != PLATE_FIND

    /** Runs beside the finder rather than in turn with it, so it keeps to half the cores and sleeps between runs. */
    val beside: Boolean get() = this != TINY && this != NANO
}

/** What a namer needs besides its model: how it wants its pictures, and what its answers mean. */
class Namer(val config: ClassifierConfig, val labels: Labels)

/** Where a model runs: ONNX Runtime's own CPU kernels, XNNPACK's (also CPU), or NNAPI (Android's route to the GPU and AI chip). */
enum class Accel(val label: String) {
    CPU("CPU"),
    XNNPACK("XNNPACK"),
    NNAPI("NNAPI"),
}

data class RunConfig(val accel: Accel, val threads: Int) {
    override fun toString() = "${accel.name}:$threads"
    val label: String get() = if (accel == Accel.NNAPI) "NNAPI" else "${accel.label}, $threads thread${if (threads == 1) "" else "s"}"

    companion object {
        fun parse(s: String?): RunConfig? {
            val p = s?.split(':') ?: return null
            if (p.size != 2) return null
            val a = runCatching { Accel.valueOf(p[0]) }.getOrNull() ?: return null
            val t = p[1].toIntOrNull() ?: return null
            return RunConfig(a, t)
        }
    }
}

/** Loads the models with ONNX Runtime, each with the setup that suits this phone. */
class Engine(private val app: App) {
    val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    val ocrConfig: OcrConfig by lazy { OcrConfig.parse(text("models/ocr.json")) }
    val general: Namer by lazy { namer("general") }
    val nature: Namer by lazy { namer("nature") }

    /** The loaded models. Each has its own lock, so loading a big one never holds up the finder. */
    private val nets = ConcurrentHashMap<Model, Pair<RunConfig, OrtNet>>()
    private val locks = Model.entries.associateWith { Any() }

    /** Held (shared) by whoever is looking at something, so models aren't freed under them. */
    private val inUse = ReentrantReadWriteLock()

    private fun text(asset: String): String = app.assets.open(asset).bufferedReader().use { it.readText() }

    private fun namer(name: String): Namer {
        val m = Json.obj(text("models/$name.json"))
        fun three(k: String) = (m[k] as List<*>).map { (it as Double).toFloat() }.toFloatArray()
        return Namer(ClassifierConfig((m["size"] as Double).toInt(), three("mean"), three("std")), Labels.parse(text("models/$name.tsv")))
    }

    /** Problems worth showing, e.g. "NNAPI isn't available, using the CPU". */
    val notice = MutableStateFlow<String?>(null)

    /** The speed test is running: spotting pauses so it doesn't slow the test down. */
    @Volatile
    var testing = false

    val cores: Int = Runtime.getRuntime().availableProcessors()
    val defaultThreads: Int = minOf(4, cores)

    /** Read for every frame, so what was last read is kept with the text it came from. */
    @Volatile
    private var tunedCache: Pair<String, Map<String, RunConfig>> = "" to emptyMap()

    private fun tunedConfigs(): Map<String, RunConfig> {
        val text = app.prefs.tuned
        if (tunedCache.first == text) return tunedCache.second
        val map = runCatching { Json.obj(text).mapNotNull { (k, v) -> RunConfig.parse(v as? String)?.let { k to it } }.toMap() }.getOrElse { emptyMap() }
        tunedCache = text to map
        return map
    }

    /**
     * The setup a model runs with: the one chosen in Settings, or the speed test's pick, or ONNX Runtime's
     * own CPU code (dependable everywhere; which accelerator is faster depends on the phone, which is what
     * the speed test finds out). Some models always use the CPU (see [Model.cpuOnly]).
     */
    fun configFor(m: Model): RunConfig {
        val p = app.prefs
        val all = if (p.threads > 0) p.threads else defaultThreads
        val threads = if (m.beside) maxOf(1, all / 2) else all
        val tuned = if (p.accel == "auto") tunedConfigs()[m.key] else null
        if (m.cpuOnly) return tuned?.takeIf { it.accel == Accel.CPU } ?: RunConfig(Accel.CPU, threads)
        if (p.accel != "auto") {
            val a = runCatching { Accel.valueOf(p.accel) }.getOrDefault(Accel.CPU)
            return RunConfig(a, threads)
        }
        return tuned ?: RunConfig(Accel.CPU, threads)
    }

    fun options(cfg: RunConfig, beside: Boolean = false): OrtSession.SessionOptions {
        val o = OrtSession.SessionOptions()
        o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        when (cfg.accel) {
            Accel.CPU -> {
                o.setIntraOpNumThreads(cfg.threads)
                // Threads that wait by spinning would take the finder's cores between looks.
                if (beside) o.addConfigEntry("session.intra_op.allow_spinning", "0")
            }
            Accel.XNNPACK -> {
                // XNNPACK has its own thread pool; ONNX Runtime's is kept to one thread that doesn't spin.
                o.addXnnpack(mapOf("intra_op_num_threads" to cfg.threads.toString()))
                o.setIntraOpNumThreads(1)
                o.addConfigEntry("session.intra_op.allow_spinning", "0")
            }
            Accel.NNAPI -> {
                o.addNnapi(EnumSet.of(NNAPIFlags.USE_FP16))
                o.setIntraOpNumThreads(cfg.threads)
            }
        }
        return o
    }

    fun modelBytes(m: Model): ByteArray = app.assets.open(m.asset).use { it.readBytes() }

    /** A new session for a model with a given setup (used by the speed test too). */
    fun create(m: Model, cfg: RunConfig, bytes: ByteArray = modelBytes(m)): OrtNet = OrtNet(env, env.createSession(bytes, options(cfg, m.beside)))

    /** The loaded model, loading it (a second or so) the first time or after the setup changed. */
    fun net(m: Model): OrtNet = synchronized(locks.getValue(m)) { load(m) }

    private fun load(m: Model): OrtNet {
        val cfg = configFor(m)
        val cur = nets[m]
        if (cur != null) {
            if (cur.first == cfg) return cur.second
            nets.remove(m)
            cur.second.close()
        }
        val bytes = modelBytes(m)
        val t0 = System.nanoTime()
        val net = try {
            create(m, cfg, bytes)
        } catch (e: Throwable) {
            if (cfg.accel == Accel.CPU) {
                DebugLog.error("engine", "The ${m.label.lowercase()} couldn't load", e)
                throw e
            }
            DebugLog.error("engine", "${cfg.accel.label} couldn't run the ${m.label.lowercase()}, using the CPU", e)
            notice.value = "${cfg.accel.label} couldn’t run the ${m.label.lowercase()}, so it’s using the CPU"
            create(m, RunConfig(Accel.CPU, cfg.threads), bytes)
        }
        DebugLog.add("engine", "Loaded the ${m.label.lowercase()} (${m.key}) with ${cfg.label} in ${(System.nanoTime() - t0) / 1_000_000} ms")
        nets[m] = cfg to net
        return net
    }

    fun isLoaded(m: Model): Boolean = nets.containsKey(m)

    /** Runs `f`, which uses models, with them kept loaded until it's done. */
    fun <T> using(f: () -> T): T = inUse.readLock().withLock(f)

    /** Frees every model (they load again when they're needed), unless something is being looked at. */
    fun releaseAll() {
        if (!inUse.writeLock().tryLock()) return
        try {
            val drop = nets.keys.toList()
            for (m in drop) synchronized(locks.getValue(m)) { nets.remove(m)?.second?.close() }
            if (drop.isNotEmpty()) DebugLog.add("engine", "Freed ${drop.joinToString { it.key }}")
        } finally {
            inUse.writeLock().unlock()
        }
    }

}

/** An Android bitmap as a [Frame]: areas are cut and scaled with bilinear filtering on the CPU. */
class BitmapFrame(var bitmap: Bitmap) : Frame {
    override val width: Int get() = bitmap.width
    override val height: Int get() = bitmap.height
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private val scratch = HashMap<Long, Pair<Bitmap, Canvas>>()

    override fun pixels(x: Double, y: Double, w: Double, h: Double, outW: Int, outH: Int, out: IntArray): IntArray {
        val key = (outW.toLong() shl 32) or outH.toLong()
        val (bmp, canvas) = scratch.getOrPut(key) {
            if (scratch.size > 6) scratch.clear()
            val b = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            b to Canvas(b)
        }
        canvas.drawColor(Color.BLACK)
        matrix.setTranslate(-x.toFloat(), -y.toFloat())
        matrix.postScale((outW / w).toFloat(), (outH / h).toFloat())
        canvas.drawBitmap(bitmap, matrix, paint)
        bmp.getPixels(out, 0, outW, 0, 0, outW, outH)
        return out
    }
}

/** A result of the speed test: one model with one setup. */
class SpeedResult(val model: Model, val cfg: RunConfig, val ms: Double?, val ok: Boolean, val note: String?)

/**
 * Finds the fastest setup for each model on this phone: every setup is checked on a sample photo (its answers
 * must still be right) and timed.
 */
class SpeedTest(private val app: App) {
    private val engine = app.engine

    /** Set from another thread to stop after the current setup. */
    @Volatile
    var cancelled = false

    fun configs(m: Model): List<RunConfig> {
        val c = engine.cores
        val threads = (if (m.beside) listOf(1, 2, 3) else listOf(2, 4, 6, 8)).filter { it <= c }.ifEmpty { listOf(1) }
        val cpu = threads.map { RunConfig(Accel.CPU, it) }
        if (m.cpuOnly) return cpu
        return cpu + listOfNotNull(RunConfig(Accel.XNNPACK, minOf(4, c)), RunConfig(Accel.XNNPACK, minOf(6, c)).takeIf { c >= 6 }, RunConfig(Accel.NNAPI, minOf(4, c)))
    }

    fun run(models: List<Model>, progress: (String) -> Unit): List<SpeedResult> {
        engine.testing = true
        try {
            return runAll(models, progress)
        } finally {
            engine.testing = false
        }
    }

    private fun runAll(models: List<Model>, progress: (String) -> Unit): List<SpeedResult> {
        DebugLog.add("engine", "Speed test started")
        val sample = app.assets.open("samples/car_ie.jpg").use { BitmapFactory.decodeStream(it) }
        val frame = BitmapFrame(sample)
        val full = IntRect(0, 0, sample.width, sample.height)
        val pipe = PlatePipeline(engine.ocrConfig)
        // Where the plate is, found once on the CPU, for checking the plate readers.
        val cpu = RunConfig(Accel.CPU, engine.defaultThreads)
        val plateBox: PlateBox? = engine.create(Model.PLATE_FIND, cpu).use { n -> pipe.detect(frame, n, 384, 0.35, full).maxByOrNull { it.score } }
        val out = ArrayList<SpeedResult>()
        val total = models.sumOf { configs(it).size }
        var done = 0
        for (m in models) {
            if (cancelled) break
            val bytes = engine.modelBytes(m)
            for (cfg in configs(m)) {
                if (cancelled) break
                progress("${m.label} · ${cfg.label} (${++done} of $total)")
                out.add(runOne(m, cfg, bytes, frame, pipe, plateBox))
            }
        }
        sample.recycle()
        DebugLog.add("engine", "Speed test ${if (cancelled) "stopped" else "finished"}: " + out.joinToString { "${it.model.key} ${it.cfg} ${it.ms?.let { ms -> "%.0f ms".format(ms) } ?: "-"}${if (it.ok) "" else " (${it.note})"}" })
        return out
    }

    private fun runOne(m: Model, cfg: RunConfig, bytes: ByteArray, frame: BitmapFrame, pipe: PlatePipeline, plateBox: PlateBox?): SpeedResult {
        val net = try {
            engine.create(m, cfg, bytes)
        } catch (e: Throwable) {
            return SpeedResult(m, cfg, null, false, "not available")
        }
        net.use { n ->
            try {
                val full = IntRect(0, 0, frame.width, frame.height)
                val once: () -> Boolean = when (m) {
                    Model.TINY, Model.NANO -> {
                        val d = ThingDetector();
                        { d.detect(frame, n, 0.3).dets.any { it.best == 2 || it.best == 7 } }
                    }
                    Model.PLATE_FIND -> { { pipe.detect(frame, n, 384, 0.35, full).any { it.score > 0.5 } } }
                    Model.PLATE_FAST, Model.PLATE_ACC -> {
                        { plateBox != null && vote(pipe.read(frame, n, listOf(plateBox), PlatePipeline.TTA)[0])?.key == "241D12345" }
                    }
                    Model.GENERAL, Model.NATURE -> {
                        val namer = if (m == Model.GENERAL) engine.general else engine.nature
                        val c = Classifier(namer.config, namer.labels)
                        val sq = Classifier.square(doubleArrayOf(0.1, 0.1, 0.9, 0.9), frame.width, frame.height)
                        val vehicles = namer.labels.within("V");
                        // Only the general namer knows cars; the other has nothing right to say about one.
                        { c.look(frame, sq, n).let { m == Model.NATURE || it.mass(vehicles) > 0.4 } }
                    }
                }
                val ok = once() && once() // the first run also warms up
                val times = ArrayList<Double>()
                repeat(8) {
                    val t0 = System.nanoTime()
                    once()
                    times.add((System.nanoTime() - t0) / 1e6)
                }
                times.sort()
                return SpeedResult(m, cfg, times[times.size / 2], ok, if (ok) null else "wrong results")
            } catch (e: Throwable) {
                return SpeedResult(m, cfg, null, false, e.message?.take(60) ?: "failed")
            }
        }
    }

    /** Saves the fastest correct setup per model (used when the accelerator setting is Auto). */
    fun useFastest(results: List<SpeedResult>) {
        val best = results.filter { it.ok && it.ms != null }.groupBy { it.model }.mapValues { (_, v) -> v.minBy { it.ms!! }.cfg }
        DebugLog.add("engine", "Speed test: using ${best.entries.joinToString { "${it.key.key} ${it.value}" }}")
        app.prefs.tuned = Json.write(best.map { (m, c) -> m.key to c.toString() }.toMap())
        app.prefs.accel = "auto"
        app.prefs.threads = 0
    }
}
