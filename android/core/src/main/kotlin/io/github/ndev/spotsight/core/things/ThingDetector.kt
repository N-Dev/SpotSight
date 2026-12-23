package io.github.ndev.spotsight.core.things

import io.github.ndev.spotsight.core.image.Frame
import io.github.ndev.spotsight.core.image.jsRound
import io.github.ndev.spotsight.core.net.Net
import io.github.ndev.spotsight.core.net.Tensor
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Something found in one frame: its box as fractions of the frame (x1, y1, x2, y2), and how sure the finder
 * is of each of the 80 things it could be.
 */
class Det(val box: DoubleArray, val scores: FloatArray) {
    val best: Int
    val score: Double

    init {
        var bi = 0
        for (i in scores.indices) if (scores[i] > scores[bi]) bi = i
        best = bi
        score = scores[bi].toDouble()
    }
}

/** What was found in one frame, and how long each step took (ms). */
class DetFrame(val dets: List<Det>, val width: Int, val height: Int, val msPrep: Double, val msInfer: Double, val msPost: Double) {
    val msTotal: Double get() = msPrep + msInfer + msPost
}

fun iouOf(a: DoubleArray, b: DoubleArray): Double {
    val w = min(a[2], b[2]) - max(a[0], b[0])
    val h = min(a[3], b[3]) - max(a[1], b[1])
    if (w <= 0 || h <= 0) return 0.0
    val i = w * h
    return i / ((a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - i)
}

/** Finds the 80 everyday things COCO has, with YOLOX, keeping what else each could be. */
class ThingDetector(private val size: Int = 416) {
    private val input = FloatArray(3 * size * size)
    private var px = IntArray(0)
    private val grid: FloatArray

    init {
        // YOLOX's anchor grid for its three output scales (strides 8, 16, 32): x, y, stride per row.
        val rows = ArrayList<Float>()
        for (s in intArrayOf(8, 16, 32)) {
            val g = size / s
            for (y in 0 until g) for (x in 0 until g) {
                rows.add(x.toFloat())
                rows.add(y.toFloat())
                rows.add(s.toFloat())
            }
        }
        grid = rows.toFloatArray()
    }

    companion object {
        /** Boxes of different things this alike are one thing the finder can't make up its mind about. */
        private const val SAME_ANY = 0.75
        private const val SAME_KIND = 0.5

        /**
         * Keeps the best of overlapping boxes. The finder often puts a van down as both a car and a truck:
         * those become one box that could be either.
         */
        fun merge(dets: List<Det>): List<Det> {
            val keep = ArrayList<Det>()
            for (d in dets.sortedByDescending { it.score }) {
                val same = keep.firstOrNull { k ->
                    val o = iouOf(k.box, d.box)
                    o > SAME_ANY || (o > SAME_KIND && k.best == d.best)
                }
                if (same == null) {
                    keep.add(d)
                } else if (same.best != d.best) {
                    for (i in same.scores.indices) if (d.scores[i] > same.scores[i] && d.scores[i] < same.score) same.scores[i] = d.scores[i]
                }
            }
            return keep
        }
    }

    /** Everything in the frame scoring at least `conf`. */
    fun detect(frame: Frame, net: Net, conf: Double): DetFrame {
        val t0 = System.nanoTime()
        val fw = frame.width
        val fh = frame.height
        val scale = min(size.toDouble() / fw, size.toDouble() / fh)
        val nw = jsRound(fw * scale).toInt().coerceIn(1, size)
        val nh = jsRound(fh * scale).toInt().coerceIn(1, size)
        if (px.size < nw * nh) px = IntArray(nw * nh)
        frame.pixels(0.0, 0.0, fw.toDouble(), fh.toDouble(), nw, nh, px)
        // As YOLOX was trained: the picture in the top-left corner, grey (114) padding, BGR, 0-255.
        val n = size * size
        java.util.Arrays.fill(input, 114f)
        for (y in 0 until nh) {
            var i = y * size
            var p = y * nw
            repeat(nw) {
                val c = px[p++]
                input[i] = (c and 0xff).toFloat()
                input[i + n] = ((c shr 8) and 0xff).toFloat()
                input[i + 2 * n] = ((c shr 16) and 0xff).toFloat()
                i++
            }
        }
        val t1 = System.nanoTime()
        val out = net.run(mapOf(net.inputNames[0] to Tensor.floats(input, 1, 3, size.toLong(), size.toLong())))
        val o = out[net.outputNames[0]] ?: out.values.first()
        val t2 = System.nanoTime()
        val d = o.floats!!
        val rows = o.shape[1].toInt()
        val cols = o.shape[2].toInt()
        val classes = cols - 5
        val rx = nw.toDouble() / fw
        val ry = nh.toDouble() / fh
        val found = ArrayList<Det>()
        for (i in 0 until rows) {
            val b = i * cols
            val obj = d[b + 4]
            if (obj < conf) continue
            var best = 0f
            for (c in 0 until classes) if (d[b + 5 + c] > best) best = d[b + 5 + c]
            if (obj * best < conf) continue
            val stride = grid[i * 3 + 2]
            val cx = (d[b] + grid[i * 3]) * stride
            val cy = (d[b + 1] + grid[i * 3 + 1]) * stride
            val bw = exp(d[b + 2].toDouble()) * stride
            val bh = exp(d[b + 3].toDouble()) * stride
            val x1 = max(0.0, (cx - bw / 2) / rx / fw)
            val y1 = max(0.0, (cy - bh / 2) / ry / fh)
            val x2 = min(1.0, (cx + bw / 2) / rx / fw)
            val y2 = min(1.0, (cy + bh / 2) / ry / fh)
            if (x2 - x1 < 0.004 || y2 - y1 < 0.004) continue
            found.add(Det(doubleArrayOf(x1, y1, x2, y2), FloatArray(classes) { c -> obj * d[b + 5 + c] }))
        }
        val dets = merge(found)
        val t3 = System.nanoTime()
        return DetFrame(dets, fw, fh, (t1 - t0) / 1e6, (t2 - t1) / 1e6, (t3 - t2) / 1e6)
    }
}
