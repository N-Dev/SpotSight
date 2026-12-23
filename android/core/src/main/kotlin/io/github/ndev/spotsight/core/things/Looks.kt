package io.github.ndev.spotsight.core.things

/**
 * What a specialist has made of one thing over several looks: the guesses are averaged, so one blurred
 * frame doesn't decide it. It's looked at often at first and rarely once it has settled, which is most of
 * what keeps the phone cool.
 */
class Looks(private val max: Int = 6) {
    private val each = ArrayDeque<List<Guess>>()
    var count = 0
        private set
    var lastAt = Double.NEGATIVE_INFINITY
        private set

    /** The number plate, for the plate reader. */
    var plate: PlateSeen? = null

    fun add(guesses: List<Guess>, now: Double) {
        each.addLast(guesses)
        while (each.size > max) each.removeFirst()
        count++
        lastAt = now
    }

    fun looked(now: Double) {
        count++
        lastAt = now
    }

    /** The guesses averaged over the looks, best first. */
    fun top(n: Int = 5): List<Guess> {
        if (each.isEmpty()) return emptyList()
        val sum = LinkedHashMap<String, Double>()
        val detail = HashMap<String, String?>()
        for (l in each) for (g in l) {
            sum[g.name] = (sum[g.name] ?: 0.0) + g.p
            detail[g.name] = g.detail
        }
        return sum.entries.sortedByDescending { it.value }.take(n).map { Guess(it.key, it.value / each.size, detail[it.key]) }
    }

    /** Whether it's time for another look. */
    fun due(now: Double): Boolean {
        val settled = count >= max && (top(1).firstOrNull()?.p ?: 0.0) >= 0.6
        val wait = when {
            count == 0 -> 0.0
            count < 3 -> 150.0
            settled -> 4000.0
            count < max -> 500.0
            else -> 1500.0
        }
        return now - lastAt >= wait
    }

    fun clear() {
        each.clear()
        count = 0
        lastAt = Double.NEGATIVE_INFINITY
        plate = null
    }
}
