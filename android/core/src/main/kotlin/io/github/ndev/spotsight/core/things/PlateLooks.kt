package io.github.ndev.spotsight.core.things

import io.github.ndev.spotsight.core.image.Frame
import io.github.ndev.spotsight.core.image.IntRect
import io.github.ndev.spotsight.core.image.area
import io.github.ndev.spotsight.core.net.Net
import io.github.ndev.spotsight.core.plate.PlateBox
import io.github.ndev.spotsight.core.plate.PlatePipeline
import io.github.ndev.spotsight.core.plate.PlateResult
import io.github.ndev.spotsight.core.plate.Read
import io.github.ndev.spotsight.core.plate.Variant
import io.github.ndev.spotsight.core.plate.vote
import kotlin.math.max
import kotlin.math.min

/** A vehicle's number plate: every reading of it, and what they add up to. */
class PlateSeen {
    private val reads = ArrayList<Read>()
    var result: PlateResult? = null
        private set

    /** Enough readings agree. */
    val sure: Boolean
        get() {
            val r = result ?: return false
            return r.n >= 2 && r.conf >= 0.6 && (r.valid || (r.n >= 4 && r.conf >= 0.8 && r.prob >= 0.85))
        }

    fun add(more: List<Read>) {
        reads.addAll(more.filter { it.text.isNotEmpty() })
        while (reads.size > 24) reads.removeAt(0)
        result = vote(reads)
    }
}

/**
 * Reads the plate of one vehicle: the plate finder looks only at that vehicle, so its plate shows several
 * times bigger than it would in the whole picture, and a vehicle whose plate is known isn't looked at again
 * for a while.
 */
class PlateLooker(private val pipe: PlatePipeline) {
    /** `box`: the vehicle, in fractions of the frame. Returns the readings (none if no plate was found). */
    fun read(frame: Frame, box: DoubleArray, finder: Net, finderSize: Int, reader: Net, readerKey: String, variants: List<Variant> = listOf(PlatePipeline.V0)): List<Read> {
        val r = region(box, frame.width, frame.height)
        if (r.w < 40 || r.h < 30) return emptyList()
        val found: PlateBox = pipe.detect(frame, finder, finderSize, 0.35, r)
            .filter { it.box[2] - it.box[0] >= 28 }
            .maxByOrNull { it.score * area(it.box) } ?: return emptyList()
        // At the edge of the vehicle's box it's likely another vehicle's, or cut off.
        return pipe.read(frame, reader, listOf(found), variants)[0].map {
            it.copy(partial = found.edge, model = readerKey, weight = if (readerKey == "ocrAcc") 1.25 else 1.0)
        }
    }

    companion object {
        /** The vehicle and a little round it, in pixels. */
        fun region(box: DoubleArray, fw: Int, fh: Int): IntRect {
            val mx = (box[2] - box[0]) * 0.05
            val my = (box[3] - box[1]) * 0.05
            val x1 = max(0.0, box[0] - mx) * fw
            val y1 = max(0.0, box[1] - my) * fh
            val x2 = min(1.0, box[2] + mx) * fw
            val y2 = min(1.0, box[3] + my) * fh
            return IntRect(x1.toInt(), y1.toInt(), max(1, (x2 - x1).toInt()), max(1, (y2 - y1).toInt()))
        }
    }
}
