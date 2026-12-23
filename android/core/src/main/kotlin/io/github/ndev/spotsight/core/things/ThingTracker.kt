package io.github.ndev.spotsight.core.things

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** One of the things something might be, and how sure the app is (0 to 1). */
class Guess(val name: String, val p: Double, val detail: String? = null)

/**
 * One thing followed from frame to frame. What it's called is a vote over the last second or so, so the
 * name doesn't flicker between two that are close.
 */
class Thing internal constructor(val id: Int, det: Det, now: Double) {
    var box: DoubleArray = det.box.copyOf()
        private set
    private val vel = DoubleArray(4)
    private val votes = det.scores.copyOf()
    val since = now
    var last = now
        private set
    var hits = 1
        private set

    /** The finder's number for what it is. */
    var kind = det.best
        private set

    /** How sure the finder has been of that lately. */
    val score: Double get() = votes[kind].toDouble()

    /** What the specialists have made of it. Kept here so it goes when the thing does. */
    val looks = HashMap<Specialist, Looks>()

    fun predict(now: Double): DoubleArray {
        val dt = min(max(0.0, now - last), 300.0) / 1000
        return DoubleArray(4) { box[it] + vel[it] * dt }
    }

    internal fun observe(det: Det, now: Double) {
        val dt = max(16.0, now - last) / 1000
        for (k in 0..3) vel[k] = vel[k] * 0.6 + ((det.box[k] - box[k]) / dt) * 0.4
        // The box follows quickly when it moves and settles when it doesn't.
        val moved = (0..3).maxOf { kotlin.math.abs(det.box[it] - box[it]) } / max(1e-6, min(box[2] - box[0], box[3] - box[1]))
        val follow = if (moved > 0.12) 1.0 else 0.55
        box = DoubleArray(4) { box[it] + (det.box[it] - box[it]) * follow }
        // Votes fade with time rather than with frames, so a fast phone and a slow one behave alike.
        val keep = Math.pow(0.5, (now - last) / 350.0).coerceIn(0.4, 0.92)
        for (i in votes.indices) votes[i] = (votes[i] * keep + det.scores[i] * (1 - keep)).toFloat()
        last = now
        hits++
        var top = 0
        for (i in votes.indices) if (votes[i] > votes[top]) top = i
        // Another name has to be clearly better before it takes over.
        if (top != kind && votes[top] > votes[kind] * 1.15) {
            kind = top
            looks.clear()
        }
    }

    /** The most likely things it is, best first. */
    fun guesses(n: Int = 3): List<Guess> = votes.indices.sortedByDescending { votes[it] }.take(n)
        .filter { votes[it] >= 0.03 }.map { Guess(Menu.names[it], votes[it].toDouble()) }
}

/** Follows everything in view from frame to frame. */
class ThingTracker {
    val things = ArrayList<Thing>()
    private var nextId = 1

    companion object {
        /** Below the bar for something new, the finder is still believed about something already there. */
        const val WEAK = 0.45

        /** How long something stays after the finder last saw it (ms). */
        const val LINGER = 450.0
    }

    /** `conf`: how sure the finder must be to start following something. Weaker ones only keep what's there going. */
    fun update(dets: List<Det>, now: Double, conf: Double) {
        val preds = things.map { it.predict(now) }
        class Pair3(val s: Double, val d: Int, val t: Int)
        val pairs = ArrayList<Pair3>()
        for ((i, d) in dets.withIndex()) for ((j, p) in preds.withIndex()) {
            val o = iouOf(d.box, p)
            val size = max(max(p[2] - p[0], p[3] - p[1]), 1e-4)
            val dist = hypot((d.box[0] + d.box[2] - p[0] - p[2]) / 2, (d.box[1] + d.box[3] - p[1] - p[3]) / 2) / size
            var s = if (o > 0.2) o else if (dist < 0.5) (0.5 - dist) * 0.3 else continue
            if (d.best == things[j].kind) s += 0.25 else if (o < 0.45) continue
            pairs.add(Pair3(s, i, j))
        }
        pairs.sortByDescending { it.s }
        val usedD = BooleanArray(dets.size)
        val usedT = BooleanArray(things.size)
        for (p in pairs) {
            if (usedD[p.d] || usedT[p.t]) continue
            usedD[p.d] = true
            usedT[p.t] = true
            things[p.t].observe(dets[p.d], now)
        }
        for ((i, d) in dets.withIndex()) {
            if (usedD[i] || d.score < conf) continue
            things.add(Thing(nextId++, d, now))
        }
        // Something seen only once or twice goes sooner than something that's been there a while.
        things.removeAll { now - it.last > if (it.hits < 3) LINGER / 2 else LINGER }
    }

    /** Worth showing: seen twice, or very clear straight away. */
    fun shown(): List<Thing> = things.filter { it.hits >= 2 || it.score >= 0.7 }

    fun clear() = things.clear()
}
