package io.github.ndev.spotsight.core.things

import io.github.ndev.spotsight.core.image.Frame
import io.github.ndev.spotsight.core.net.Net
import io.github.ndev.spotsight.core.net.Tensor
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * What a classifier's answers mean: a line per answer in the order the model gives them, "name, tab, detail,
 * tab, groups, tab, parent". Groups are letters saying what sort of thing it is, so a specialist can keep to
 * its own. The parent is the line of the everyday word it's a kind of ("river otter": "otter"), if it has one.
 * An answer without a name is never shown.
 */
class Labels(val names: Array<String>, val details: Array<String?>, val groups: Array<String>, val parents: IntArray) {
    val size: Int get() = names.size

    /** The answers worth showing. */
    val named: BooleanArray = BooleanArray(size) { names[it].isNotEmpty() }
    private val masks = HashMap<String, BooleanArray>()

    /** The answers in any of these groups. */
    @Synchronized
    fun within(g: String): BooleanArray = masks.getOrPut(g) { BooleanArray(size) { i -> named[i] && groups[i].any { it in g } } }

    companion object {
        fun parse(text: String): Labels {
            val f = text.trimEnd('\n').split('\n').map { it.split('\t') }
            return Labels(
                Array(f.size) { f[it][0] },
                Array(f.size) { f[it].getOrNull(1)?.takeIf { s -> s.isNotEmpty() } },
                Array(f.size) { f[it].getOrElse(2) { "" } },
                IntArray(f.size) { f[it].getOrNull(3)?.toIntOrNull() ?: -1 },
            )
        }
    }
}

/** Every answer's likelihood from one look (they add up to 1). */
class Answer(val labels: Labels, val p: FloatArray) {
    /** How likely it is to be something in these groups at all. */
    fun mass(mask: BooleanArray): Double {
        var s = 0.0
        for (i in p.indices) if (mask[i]) s += p[i]
        return s
    }

    /**
     * The likeliest answers. With a mask, only those are considered, and their likelihoods are out of 1
     * again: "given that it's a dog, which breed?". Two answers with the same name count as one.
     */
    fun top(n: Int, mask: BooleanArray = labels.named, atLeast: Double = 0.01): List<Guess> {
        val total = mass(mask)
        if (total <= 1e-6) return emptyList()
        // Only answers with some support matter, and there are never many of those.
        val order = p.indices.filter { mask[it] && p[it] / total >= atLeast * 0.2 }.sortedByDescending { p[it] }
        val by = LinkedHashMap<String, Double>()
        val detail = HashMap<String, String?>()
        for (i in order) {
            by[labels.names[i]] = (by[labels.names[i]] ?: 0.0) + p[i] / total
            detail.putIfAbsent(labels.names[i], labels.details[i])
        }
        return by.entries.sortedByDescending { it.value }.take(n).filter { it.value >= atLeast }.map { Guess(it.key, it.value, detail[it.key]) }
    }

    /**
     * The likeliest answers for "what is this?", the everyday word for it first. A model with thousands of
     * answers splits its vote between near-identical ones (river otter 30%, Eurasian otter 23%, otter 20%):
     * unless one is likely by itself, the first answer is the word they have in common, with their votes
     * added up (otter 73%), and the particular kinds follow it.
     */
    fun everyday(n: Int): List<Guess> {
        val total = mass(labels.named)
        if (total <= 1e-6) return emptyList()
        val list = top(n)
        val first = list.firstOrNull() ?: return list
        // Some names ("Person") are many answers added up already.
        var at = p.indices.filter { labels.names[it] == first.name }.maxByOrNull { p[it] } ?: return list
        val with = HashMap<Int, Double>()
        for (i in p.indices) {
            if (!labels.named[i] || p[i] < 1e-4f) continue
            var up = i
            var steps = 0
            while (up >= 0 && steps++ < 12) {
                with[up] = (with[up] ?: 0.0) + p[i] / total
                up = labels.parents[up]
            }
        }
        var sure = maxOf(first.p, with[at] ?: 0.0)
        while (sure < SURE) {
            val up = labels.parents[at]
            val more = with[up] ?: break
            if (up < 0 || more < sure * WORTH) break
            at = up
            sure = more
        }
        val name = labels.names[at]
        return (listOf(Guess(name, minOf(1.0, sure), labels.details[at])) + list.filter { it.name != name }).take(n)
    }

    companion object {
        /** Likely enough to be named by itself. */
        private const val SURE = 0.5

        /** How many times likelier the wider word has to be to be worth being less exact. */
        private const val WORTH = 1.3
    }
}

/** How a classifier wants its pictures. */
class ClassifierConfig(val size: Int, val mean: FloatArray, val std: FloatArray)

/** Names what's in a square of the picture, with a model that sorts pictures into thousands of kinds. */
class Classifier(private val cfg: ClassifierConfig, val labels: Labels) {
    private val n = cfg.size * cfg.size
    private val input = FloatArray(3 * n)
    private val px = IntArray(n)

    /** One table per colour: turning a byte into what the model wants is then just a look-up. */
    private val table = Array(3) { c -> FloatArray(256) { v -> (v / 255f - cfg.mean[c]) / cfg.std[c] } }

    /** `sq`: the area to look at, in pixels (x, y, w, h). */
    fun look(frame: Frame, sq: DoubleArray, net: Net): Answer {
        val s = cfg.size
        frame.pixels(sq[0], sq[1], sq[2], sq[3], s, s, px)
        val (r, g, b) = table
        for (i in 0 until n) {
            val c = px[i]
            input[i] = r[(c shr 16) and 0xff]
            input[i + n] = g[(c shr 8) and 0xff]
            input[i + 2 * n] = b[c and 0xff]
        }
        val out = net.run(mapOf(net.inputNames[0] to Tensor.floats(input, 1, 3, s.toLong(), s.toLong())))
        val o = (out[net.outputNames[0]] ?: out.values.first()).floats!!
        return Answer(labels, softmax(o, labels.size))
    }

    companion object {
        fun softmax(o: FloatArray, n: Int): FloatArray {
            var m = Float.NEGATIVE_INFINITY
            for (i in 0 until n) if (o[i] > m) m = o[i]
            var sum = 0.0
            val p = FloatArray(n) { i -> exp((o[i] - m).toDouble()).also { sum += it }.toFloat() }
            for (i in 0 until n) p[i] = (p[i] / sum).toFloat()
            return p
        }

        /**
         * The square round a box that a classifier should look at: the whole thing with a little of what's
         * round it, kept inside the frame.
         */
        fun square(box: DoubleArray, fw: Int, fh: Int, pad: Double = 0.08): DoubleArray {
            val w = (box[2] - box[0]) * fw
            val h = (box[3] - box[1]) * fh
            val side = max(w, h) * (1 + 2 * pad)
            val sw = min(side, fw.toDouble())
            val sh = min(side, fh.toDouble())
            val cx = (box[0] + box[2]) / 2 * fw
            val cy = (box[1] + box[3]) / 2 * fh
            return doubleArrayOf((cx - sw / 2).coerceIn(0.0, fw - sw), (cy - sh / 2).coerceIn(0.0, fh - sh), sw, sh)
        }

        /**
         * The square that Aim looks at: in the middle, or a bit above it in a tall picture, where the answers
         * below don't cover it.
         */
        fun centre(fw: Int, fh: Int, part: Double = AIM): DoubleArray {
            val s = min(fw, fh) * part
            return doubleArrayOf((fw - s) / 2, (fh - s) * (if (fh > fw) 0.32 else 0.5), s, s)
        }

        /** How much of the picture's shorter side Aim's square takes. */
        const val AIM = 0.7
    }
}
