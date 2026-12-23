package io.github.ndev.spotsight

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ndev.spotsight.ai.Model
import io.github.ndev.spotsight.ai.SpeedTest
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Every model loads and gives right answers on a device, with each processor setup it can use. */
@RunWith(AndroidJUnit4::class)
class ModelsOnDeviceTest {
    @Test
    fun everyModelRuns() {
        val results = SpeedTest(App.instance).run(Model.entries) {}
        for (r in results) Shots.log("${r.model.key} ${r.cfg}: ${r.ms?.let { "%.0f ms".format(it) } ?: "-"} ${r.note ?: "ok"}")
        for (m in Model.entries) assertTrue("${m.key} works somewhere", results.any { it.model == m && it.ok })
    }
}
