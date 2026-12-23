package io.github.ndev.spotsight.core

import io.github.ndev.spotsight.core.things.Answer
import io.github.ndev.spotsight.core.things.Classifier
import io.github.ndev.spotsight.core.things.Det
import io.github.ndev.spotsight.core.things.Guess
import io.github.ndev.spotsight.core.things.Labels
import io.github.ndev.spotsight.core.things.Looks
import io.github.ndev.spotsight.core.things.Specialist
import io.github.ndev.spotsight.core.things.ThingDetector
import io.github.ndev.spotsight.core.things.ThingTracker
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TrackingTest {
    private fun det(x: Double, y: Double, vararg s: kotlin.Pair<Int, Double>, w: Double = 0.2, h: Double = 0.2) =
        Det(doubleArrayOf(x, y, x + w, y + h), FloatArray(80).also { a -> for ((k, v) in s) a[k] = v.toFloat() })

    @Test
    fun aVanThatIsBothACarAndATruckIsOneThing() {
        val m = ThingDetector.merge(listOf(det(0.1, 0.1, 2 to 0.6), det(0.105, 0.1, 7 to 0.5), det(0.6, 0.1, 0 to 0.8)))
        assertEquals(2, m.size)
        val van = m.first { it.best == 2 }
        assertEquals(0.5f, van.scores[7], "it could be a truck too")
    }

    @Test
    fun aRiderAndTheirHorseAreTwoThings() {
        val m = ThingDetector.merge(listOf(det(0.1, 0.1, 0 to 0.8, w = 0.1, h = 0.25), det(0.05, 0.2, 17 to 0.7, w = 0.3, h = 0.3)))
        assertEquals(2, m.size)
    }

    @Test
    fun aThingKeepsItsNumberAsItMoves() {
        val t = ThingTracker()
        for (i in 0 until 20) t.update(listOf(det(0.1 + i * 0.03, 0.3, 2 to 0.8)), i * 100.0, 0.35)
        assertEquals(1, t.things.size)
        assertEquals(1, t.things[0].id)
        assertTrue(abs(t.things[0].box[0] - 0.67) < 0.03, "the box keeps up: ${t.things[0].box[0]}")
    }

    @Test
    fun theNameDoesNotFlickerBetweenTwoThatAreClose() {
        val t = ThingTracker()
        val names = ArrayList<Int>()
        for (i in 0 until 40) {
            val (a, b) = if (i % 2 == 0) 0.5 to 0.45 else 0.45 to 0.5
            t.update(listOf(det(0.1, 0.3, 2 to a, 7 to b)), i * 80.0, 0.35)
            names.add(t.things[0].kind)
        }
        assertEquals(setOf(2), names.toSet())
        val g = t.things[0].guesses()
        assertEquals(listOf("Car", "Van or truck"), g.map { it.name }.sorted())
        // But it does change its mind when the other really is better.
        for (i in 40 until 60) t.update(listOf(det(0.1, 0.3, 2 to 0.1, 7 to 0.8)), i * 80.0, 0.35)
        assertEquals(7, t.things[0].kind)
        assertEquals(1, t.things[0].id)
    }

    @Test
    fun weakBoxesKeepAThingGoingButNeverStartOne() {
        val t = ThingTracker()
        t.update(listOf(det(0.1, 0.1, 16 to 0.2)), 0.0, 0.35)
        assertEquals(0, t.things.size)
        t.update(listOf(det(0.1, 0.1, 16 to 0.6)), 100.0, 0.35)
        for (i in 2..20) t.update(listOf(det(0.1, 0.1, 16 to 0.2)), i * 100.0, 0.35)
        assertEquals(1, t.things.size)
        assertEquals(1, t.shown().size)
    }

    @Test
    fun aThingGoesWhenItHasGone() {
        val t = ThingTracker()
        for (i in 0..5) t.update(listOf(det(0.1, 0.1, 16 to 0.6)), i * 100.0, 0.35)
        t.update(emptyList(), 800.0, 0.35)
        assertEquals(1, t.things.size, "missed for a moment")
        t.update(emptyList(), 1100.0, 0.35)
        assertEquals(0, t.things.size)
    }

    @Test
    fun aFlashIsNotShown() {
        val t = ThingTracker()
        t.update(listOf(det(0.1, 0.1, 16 to 0.4)), 0.0, 0.35)
        assertEquals(0, t.shown().size)
        t.update(listOf(det(0.6, 0.1, 16 to 0.8)), 100.0, 0.35)
        assertEquals(1, t.shown().size, "a very clear one shows at once")
    }

    @Test
    fun looksAreAveragedAndSettle() {
        val l = Looks()
        assertTrue(l.due(0.0))
        l.add(listOf(Guess("Spaniel", 0.8), Guess("Setter", 0.2)), 0.0)
        assertFalse(l.due(100.0))
        assertTrue(l.due(200.0))
        l.add(listOf(Guess("Setter", 0.6), Guess("Spaniel", 0.4)), 200.0)
        assertEquals("Spaniel", l.top()[0].name)
        assertEquals(0.6, l.top()[0].p, 1e-9)
        for (i in 0 until 6) l.add(listOf(Guess("Spaniel", 0.9)), 1000.0 + i)
        assertFalse(l.due(4000.0), "settled: left alone for a while")
        assertTrue(l.due(5100.0))
    }

    @Test
    fun answersKeepToTheirGroup() {
        val labels = Labels.parse("Cocker spaniel\tCocker\tD\nMug\t\t\nBeagle\t\tD\nMug\t\t\n")
        val a = Answer(labels, floatArrayOf(0.3f, 0.3f, 0.1f, 0.3f))
        assertEquals(listOf("Mug", "Cocker spaniel", "Beagle"), a.top(5).map { it.name })
        assertEquals(0.6, a.top(1)[0].p, 1e-6)
        val dogs = a.top(5, labels.within("D"))
        assertEquals(listOf("Cocker spaniel", "Beagle"), dogs.map { it.name })
        assertEquals(0.75, dogs[0].p, 1e-6)
        assertEquals("Cocker", dogs[0].detail)
        assertEquals(0.4, a.mass(labels.within("D")), 1e-6)
    }

    @Test
    fun softmaxAndSquares() {
        val p = Classifier.softmax(floatArrayOf(1000f, 1000f, 0f), 3)
        assertEquals(0.5f, p[0])
        val s = Classifier.square(doubleArrayOf(0.0, 0.4, 0.2, 0.5), 1000, 500, pad = 0.0)
        assertEquals(listOf(0.0, 125.0, 200.0, 200.0), s.toList())
        // Wider than the frame is high: as much as there is.
        val wide = Classifier.square(doubleArrayOf(0.1, 0.4, 0.9, 0.6), 1000, 500, pad = 0.0)
        assertEquals(listOf(100.0, 0.0, 800.0, 500.0), wide.toList())
        assertNotNull(Specialist.entries.firstOrNull { it.key == "nature" })
    }
}
