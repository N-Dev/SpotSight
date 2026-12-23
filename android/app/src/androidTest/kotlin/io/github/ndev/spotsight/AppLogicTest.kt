package io.github.ndev.spotsight

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ndev.spotsight.core.things.Guess
import io.github.ndev.spotsight.core.things.Menu
import io.github.ndev.spotsight.core.things.Picks
import io.github.ndev.spotsight.core.things.Specialist
import io.github.ndev.spotsight.data.Updates
import io.github.ndev.spotsight.spot.Spotter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Small pieces of the app that need Android: update checks, what's ticked, what's kept. */
@RunWith(AndroidJUnit4::class)
class AppLogicTest {
    private val app: App get() = ApplicationProvider.getApplicationContext()

    @Test
    fun releasesFromGitHub() {
        assertEquals(15, Updates.buildOf("v1.0.15"))
        assertNull(Updates.buildOf("latest"))
        val r = Updates.parse(
            """{"tag_name":"v1.0.15","html_url":"https://github.com/N-Dev/SpotSight/releases/tag/v1.0.15","body":"",""" +
                """"assets":[{"name":"SpotSight.apk","browser_download_url":"https://github.com/N-Dev/SpotSight/releases/download/v1.0.15/SpotSight.apk"}]}""",
        )!!
        assertEquals("1.0.15", r.version)
        assertTrue(r.apk.endsWith("/v1.0.15/SpotSight.apk"))
        assertNull(Updates.parse("""{"message":"Not Found"}"""))
    }

    @Test
    fun ticksAreRemembered() {
        val keep = app.prefs.picks
        try {
            app.prefs.picks = Picks.DEFAULT.with(Specialist.PLATES)
            assertTrue(Prefs(app).picks.has(Specialist.PLATES))
        } finally {
            app.prefs.picks = keep
        }
    }

    @Test
    fun peopleAreNeverLookedAtCloser() {
        var all = Picks.DEFAULT
        for (s in Specialist.entries) all = all.with(s)
        assertEquals(emptyList<Specialist>(), Spotter.specialistsFor(0, all))
        assertEquals(listOf(Specialist.BREEDS), Spotter.specialistsFor(Menu.DOG, all))
        assertEquals(listOf(Specialist.BIRDS), Spotter.specialistsFor(Menu.BIRD, all))
        assertEquals(listOf(Specialist.PLATES, Specialist.FINER), Spotter.specialistsFor(2, all))
        // Nothing deeper unless it's ticked: plates above all.
        assertEquals(emptyList<Specialist>(), Spotter.specialistsFor(2, Picks.DEFAULT))
    }

    @Test
    fun keptThingsComeBack() {
        val before = app.db.kept().size
        app.db.keep("Cocker spaniel", "", "animals", listOf(Guess("Cocker spaniel", 0.7), Guess("Springer spaniel", 0.2, "x")), byteArrayOf(1, 2, 3))
        val r = app.db.kept().first()
        assertEquals("Cocker spaniel", r.name)
        assertEquals(2, r.guesses.size)
        assertEquals("x", r.guesses[1].detail)
        assertArrayEquals(byteArrayOf(1, 2, 3), app.db.picture(r.id))
        app.db.delete(r.id)
        assertEquals(before, app.db.kept().size)
    }
}
