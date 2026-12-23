package io.github.ndev.spotsight

import android.Manifest
import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import io.github.ndev.spotsight.core.things.Picks
import io.github.ndev.spotsight.core.things.Specialist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.io.File

/** The app's screens on a device: spotting, the menus, a photo through to being kept. */
@RunWith(AndroidJUnit4::class)
class ScreensTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    /** Before the app opens: no speed test offer or update check in the way, first-launch ticks. */
    private val quiet = object : ExternalResource() {
        override fun before() {
            val p = App.instance.prefs
            p.speedTestOffered = true
            p.updateCheck = false
            p.debug = false
            p.picks = Picks.DEFAULT
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(GrantPermissionRule.grant(Manifest.permission.CAMERA)).around(quiet).around(compose)

    private val app: App get() = App.instance

    private fun waitForText(text: String, timeoutMs: Long = 60_000, substring: Boolean = false) =
        compose.waitUntil(timeoutMs) { compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForTag(tag: String, timeoutMs: Long = 60_000) =
        compose.waitUntil(timeoutMs) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun settle(ms: Long = 1200) {
        Thread.sleep(ms)
        compose.waitForIdle()
    }

    /** Opens one of the sample photos the way sharing one to SpotSight does. */
    private fun share(sample: String) {
        val f = File(app.cacheDir, sample)
        app.assets.open("samples/$sample").use { i -> f.outputStream().use { i.copyTo(it) } }
        app.sharedPhoto.value = Uri.fromFile(f)
    }

    @Test
    fun liveAndAim() {
        // The emulator's camera is a test pattern, so this only shows that frames are looked at.
        compose.waitUntil(90_000) { app.spotter.ui.value.frames > 3 }
        settle()
        val (screen, seen) = app.camera.sizes!!
        Shots.log("camera: $screen on the screen, frames $seen")
        assertEquals("boxes land on things: the picture and the frames are one shape", screen.width.toDouble() / screen.height, seen.width.toDouble() / seen.height, 0.05)
        Shots.take("01-spot")
        compose.onNodeWithTag("mode-aim").performClick()
        compose.waitUntil(90_000) { app.spotter.ui.value.aimed != null }
        settle()
        Shots.take("02-aim")
        Shots.log("aim: ${app.spotter.ui.value.aimed!!.guesses.joinToString { "${it.name} ${"%.2f".format(it.p)}" }}, ${app.spotter.ui.value.msLook.toInt()} ms")
    }

    @Test
    fun menusTickAndGoDeeper() {
        compose.onNodeWithTag("tab-choose").performClick()
        waitForText("What to spot")
        settle()
        Shots.take("03-choose")
        compose.onNodeWithTag("open-animals").performClick()
        waitForText("Only these")
        compose.onNodeWithText("Only these").performClick()
        settle()
        assertFalse(app.prefs.picks.has(2))
        assertTrue(app.prefs.picks.has(16))
        Shots.take("04-choose-animals")
        // Breeds are a menu further down, with the pets.
        compose.onNodeWithTag("open-pets").performScrollTo().performClick()
        waitForText("LOOK CLOSER")
        compose.onNodeWithTag("pick-breeds").performScrollTo().performClick()
        settle()
        assertEquals(setOf(Specialist.BREEDS), app.prefs.picks.active.toSet())
        Shots.take("04-choose-pets")
    }

    @Test
    fun aPhotoIsLookedAtAndKept() {
        app.prefs.picks = Picks.DEFAULT.with(Specialist.PLATES)
        share("car_ie.jpg")
        waitForTag("answer", 120_000)
        settle()
        Shots.take("05-photo-car")
        waitForText("241-D-12345")
        val before = app.db.kept().size
        compose.onNodeWithText("Keep").performScrollTo().performClick()
        compose.waitUntil(20_000) { app.db.kept().size == before + 1 }
        compose.onNodeWithTag("tab-kept").performClick()
        waitForTag("kept-tile")
        settle()
        Shots.take("06-kept")
        compose.onAllNodesWithTag("kept-tile")[0].performClick()
        waitForText("Delete")
        settle()
        Shots.take("07-kept-one")
    }

    @Test
    fun platesAreNotReadUnlessTicked() {
        share("car_ie.jpg")
        waitForTag("answer", 120_000)
        settle()
        assertTrue("no plate is shown", compose.onAllNodesWithText("241-D-12345").fetchSemanticsNodes().isEmpty())
        waitForText("Tick Number plates", substring = true)
    }

    @Test
    fun aCowIsACow() {
        share("cow.jpg")
        waitForTag("answer", 120_000)
        settle()
        Shots.take("08-photo-cow")
    }

    @Test
    fun aBirdIsNamedAndAFoxgloveComesWithAWarning() {
        share("chaffinch.jpg")
        waitForText("Chaffinch", 120_000)
        settle()
        Shots.take("11-photo-chaffinch")
        share("foxglove.jpg")
        waitForText("Purple foxglove", 120_000)
        waitForText("Never eat", substring = true)
        settle()
        Shots.take("12-photo-foxglove")
    }

    @Test
    fun sideways() {
        val a = compose.activity
        a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        try {
            settle(3000)
            compose.waitUntil(90_000) { app.spotter.ui.value.ready }
            settle()
            val u = app.spotter.ui.value
            Shots.log("sideways: frame ${u.frameW}x${u.frameH}, screen turned ${a.display?.rotation}")
            assertTrue("the picture is wide when the phone is: ${u.frameW}x${u.frameH}", u.frameW > u.frameH)
            Shots.take("13-sideways")
            share("coffee.jpg")
            waitForTag("answer", 120_000)
            settle()
            Shots.take("14-photo-sideways")
        } finally {
            compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    @Test
    fun settings() {
        compose.onNodeWithTag("tab-settings").performClick()
        waitForText("SPOTTING")
        settle()
        Shots.take("09-settings")
        compose.onNodeWithText("Debug log").performScrollTo().performClick()
        waitForText("Debug log")
        settle()
        Shots.take("10-log")
    }
}
