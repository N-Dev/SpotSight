package io.github.ndev.spotsight.spot

import android.graphics.Bitmap
import io.github.ndev.spotsight.App
import io.github.ndev.spotsight.ai.BitmapFrame
import io.github.ndev.spotsight.ai.Model
import io.github.ndev.spotsight.core.plate.PlatePipeline
import io.github.ndev.spotsight.core.plate.Read
import io.github.ndev.spotsight.core.things.Answer
import io.github.ndev.spotsight.core.things.Classifier
import io.github.ndev.spotsight.core.things.Guess
import io.github.ndev.spotsight.core.things.PlateLooker
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The specialists: what a closer look at one thing makes of it. The models are shared (the engine's); the
 * buffers are this object's own, so each thread that looks has its own Looker.
 */
class Looker(private val app: App) {
    private val engine = app.engine
    private val general by lazy { Classifier(engine.general.config, engine.general.labels) }
    private val nature by lazy { Classifier(engine.nature.config, engine.nature.labels) }
    private val plates by lazy { PlateLooker(PlatePipeline(engine.ocrConfig)) }
    private val whole = doubleArrayOf(0.0, 0.0, 1.0, 1.0)

    /** The square of a picture round a box, already small enough for the namers. */
    fun crop(picture: Bitmap, sq: DoubleArray): Bitmap = shrink(picture, sq, NAMER_SIDE)

    fun askGeneral(crop: Bitmap): Answer = general.look(BitmapFrame(crop), full(crop), engine.net(Model.GENERAL))

    fun askNature(crop: Bitmap): Answer = nature.look(BitmapFrame(crop), full(crop), engine.net(Model.NATURE))

    private fun full(b: Bitmap) = doubleArrayOf(0.0, 0.0, b.width.toDouble(), b.height.toDouble())

    /** Given that it's a dog: which breed? */
    fun breed(crop: Bitmap): List<Guess> = askGeneral(crop).let { it.top(5, it.labels.within("D")) }

    /** Given that it's a bird: which species? */
    fun bird(crop: Bitmap): List<Guess> = askNature(crop).let { it.top(5, it.labels.within("B")) }

    /** A closer word for a thing. */
    fun finer(crop: Bitmap): List<Guess> = askGeneral(crop).everyday(5)

    /**
     * Whether the general namer thinks this is a living thing. The nature namer only knows living things:
     * without this it would call a mug a mushroom.
     */
    fun alive(a: Answer): Boolean = a.mass(a.labels.within(LIVING)) >= 0.35

    /** The likeliest species. */
    fun species(crop: Bitmap): Answer = askNature(crop)

    /** The number plate of the vehicle in this picture of it. */
    fun plate(vehicle: Bitmap, careful: Boolean = false): List<Read> {
        val reader = if (careful) Model.PLATE_ACC else Model.PLATE_FAST
        return plates.read(
            BitmapFrame(vehicle), whole, engine.net(Model.PLATE_FIND), 384, engine.net(reader), if (careful) "ocrAcc" else "ocrFast",
            if (careful) PlatePipeline.TTA else ONE,
        )
    }

    companion object {
        const val LIVING = "PFIBA"
        private const val NAMER_SIDE = 448
        private val ONE = listOf(PlatePipeline.V0)

        /** Vehicles keep this much detail: enough for the plate to be read. */
        const val VEHICLE_SIDE = 1600

        /**
         * An area of a picture on its own, at most `side` pixels along its longer side. It's halved until it's
         * nearly there, so fine detail is averaged rather than skipped over.
         */
        fun shrink(picture: Bitmap, area: DoubleArray, side: Int): Bitmap {
            val x = area[0].toInt().coerceIn(0, picture.width - 1)
            val y = area[1].toInt().coerceIn(0, picture.height - 1)
            val w = max(1, min(picture.width - x, area[2].roundToInt()))
            val h = max(1, min(picture.height - y, area[3].roundToInt()))
            var b = Bitmap.createBitmap(picture, x, y, w, h)
            // The whole of a picture comes back as itself; a copy is safe to keep.
            if (b === picture) b = picture.copy(Bitmap.Config.ARGB_8888, false)
            while (max(b.width, b.height) > side) {
                val s = max(0.5, side.toDouble() / max(b.width, b.height))
                val n = Bitmap.createScaledBitmap(b, max(1, (b.width * s).roundToInt()), max(1, (b.height * s).roundToInt()), true)
                if (n !== b) b.recycle()
                b = n
            }
            return b
        }
    }
}
