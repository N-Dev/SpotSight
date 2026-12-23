package io.github.ndev.spotsight.spot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import io.github.ndev.spotsight.App
import io.github.ndev.spotsight.SENS
import io.github.ndev.spotsight.ai.BitmapFrame
import io.github.ndev.spotsight.ai.Model
import io.github.ndev.spotsight.core.plate.PlateResult
import io.github.ndev.spotsight.core.things.Classifier
import io.github.ndev.spotsight.core.things.Guess
import io.github.ndev.spotsight.core.things.Menu
import io.github.ndev.spotsight.core.things.PlateLooker
import io.github.ndev.spotsight.core.things.PlateSeen
import io.github.ndev.spotsight.core.things.Specialist
import io.github.ndev.spotsight.core.things.ThingDetector
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** A heading and the likeliest answers under it: "Breed": Cocker spaniel 62%, ... */
class Finding(val heading: String, val guesses: List<Guess>)

/** Everything a tap finds out about one thing. */
class Exam(
    /** The best name there is for it. */
    val name: String,
    val group: String,
    val findings: List<Finding>,
    val plate: PlateResult?,
    /** It's a plant or a fungus, so the warning about eating it shows. */
    val edibleRisk: Boolean,
    val note: String?,
    /** A picture of just this thing, for keeping. */
    val picture: Bitmap,
)

/**
 * "What is this?": a tap on something in a frozen picture or a photo. One thing at a time and nothing else
 * running, so it uses everything that could help, whether or not it's ticked, except number plates, which are
 * only ever read when they're ticked.
 */
class Examiner(private val app: App) {
    private val looker = Looker(app)
    private val detector = ThingDetector()

    /** What's in a photo, with the standard finder. Only what's ticked. */
    fun find(photo: Bitmap): List<Shown> = app.engine.using { findIn(photo) }

    private fun findIn(photo: Bitmap): List<Shown> {
        val conf = SENS[app.prefs.sensitivity] ?: 0.35
        val res = detector.detect(BitmapFrame(Looker.shrink(photo, doubleArrayOf(0.0, 0.0, photo.width.toDouble(), photo.height.toDouble()), 1280)), app.engine.net(Model.TINY), conf)
        val picks = app.prefs.picks
        return res.dets.filter { picks.has(it.best) }.mapIndexed { i, d -> Shown(i + 1, d.box, d.best, GROUP_OF[d.best], Menu.names[d.best], d.score) }
    }

    /** `kind`: what the finder says it is, or null for a spot where nothing was boxed. */
    @Synchronized
    fun examine(photo: Bitmap, box: DoubleArray, kind: Int?, sure: Double): Exam = app.engine.using { look(photo, box, kind, sure) }

    private fun look(photo: Bitmap, box: DoubleArray, kind: Int?, sure: Double): Exam {
        val w = photo.width
        val h = photo.height
        val picture = Looker.shrink(photo, PlateLooker.region(box, w, h).let { doubleArrayOf(it.x.toDouble(), it.y.toDouble(), it.w.toDouble(), it.h.toDouble()) }, 900)
        val finder = kind?.let { Finding("Finder", listOf(Guess(Menu.names[it], sure))) }
        val group = kind?.let { GROUP_OF[it] } ?: ""
        if (kind == 0) return Exam("Person", group, listOfNotNull(finder), null, false, "SpotSight doesn’t look any closer at people.", picture)

        // A spot is already the square to look at; a box gets a little of what's round it.
        val crop = looker.crop(photo, Classifier.square(box, w, h, pad = if (kind == null) 0.0 else 0.08))
        try {
            if (kind == Menu.DOG) {
                val g = looker.breed(crop)
                return Exam(g.firstOrNull()?.name ?: "Dog", group, listOf(Finding("Breed", g), finder!!), null, false, "For a cross-breed, these are the breeds it looks most like.", picture)
            }
            if (kind == Menu.BIRD) {
                val g = looker.bird(crop)
                return Exam(g.firstOrNull()?.name ?: "Bird", group, listOf(Finding("Species", g), finder!!), null, false, null, picture)
            }
            val answer = looker.askGeneral(crop)
            val general = answer.everyday(5)
            // Things the finder is sure of are never sent to the namer of living things, except a plant in a pot.
            if ((kind == null || kind == POTTED) && looker.alive(answer)) {
                val species = looker.species(crop)
                val sp = species.top(5)
                return Exam(
                    sp.firstOrNull()?.name ?: general.first().name, "nature", listOfNotNull(Finding("Species", sp), Finding("Looks like", general.take(3)), finder), null,
                    species.mass(species.labels.within("PF")) + answer.mass(answer.labels.within("PF")) > 0.2, null, picture,
                )
            }
            val plate = if (kind in Menu.PLATED && app.prefs.picks.has(Specialist.PLATES)) plate(photo, box) else null
            val name = if (kind == null) general.firstOrNull()?.name ?: "Not sure" else general.firstOrNull()?.takeIf { it.p >= 0.3 }?.name ?: Menu.names[kind]
            val note = if (kind in Menu.PLATED && plate == null) {
                if (app.prefs.picks.has(Specialist.PLATES)) "No readable number plate in this picture." else "Tick Number plates in Choose → Vehicles to have its plate read."
            } else {
                null
            }
            return Exam(name, group, listOfNotNull(Finding("Exact kind", general), finder), plate, false, note, picture)
        } finally {
            crop.recycle()
        }
    }

    private fun plate(photo: Bitmap, box: DoubleArray): PlateResult? {
        val r = PlateLooker.region(box, photo.width, photo.height)
        val v = Looker.shrink(photo, doubleArrayOf(r.x.toDouble(), r.y.toDouble(), r.w.toDouble(), r.h.toDouble()), Looker.VEHICLE_SIDE)
        val seen = PlateSeen()
        seen.add(looker.plate(v, careful = true))
        v.recycle()
        return seen.result?.takeIf { it.key.length >= 3 && it.prob >= 0.5 }
    }

    companion object {
        private const val POTTED = 58

        /** The most pixels kept from a photo along its long side. */
        private const val MAX_SIDE = 3200

        fun jpeg(b: Bitmap, quality: Int = 85): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

        /** A photo, upright, in memory the CPU can read. */
        fun open(context: Context, uri: Uri): Bitmap {
            val cr = context.contentResolver
            if (Build.VERSION.SDK_INT >= 28) {
                return ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val s = MAX_SIDE.toDouble() / max(info.size.width, info.size.height)
                    if (s < 1) decoder.setTargetSize(max(1, (info.size.width * s).roundToInt()), max(1, (info.size.height * s).roundToInt()))
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: error("This file isn’t a picture SpotSight can open")
            val deg = runCatching {
                cr.openInputStream(uri)?.use {
                    when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270
                        else -> 0
                    }
                } ?: 0
            }.getOrDefault(0)
            if (deg == 0) return bmp
            return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
        }
    }
}
