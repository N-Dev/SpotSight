package io.github.ndev.spotsight.core

import io.github.ndev.spotsight.core.plate.OcrConfig
import io.github.ndev.spotsight.core.plate.PlatePipeline
import io.github.ndev.spotsight.core.things.Menu
import io.github.ndev.spotsight.core.things.PlateLooker
import io.github.ndev.spotsight.core.things.PlateSeen
import io.github.ndev.spotsight.core.things.ThingDetector
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The real models on real pictures, through the code the app runs. */
class ModelsTest {
    private fun things(image: String, model: String, conf: Double = 0.35) =
        ThingDetector().detect(AwtFrame(Repo.image(image)), Nets.load("models/things-$model.onnx"), conf)

    @Test
    fun bothFindersFindCarsAndCattle() {
        for (m in listOf("tiny", "nano")) {
            val cars = things("two_cars.jpg", m)
            println("$m two_cars: " + cars.dets.joinToString { "${Menu.names[it.best]} ${"%.2f".format(it.score)}" } + " in %.0f ms".format(cars.msTotal))
            // Two at the front, and parts of four more behind them.
            assertTrue(cars.dets.count { it.best in Menu.PLATED } in 4..7, m)
            val cow = things("cow.jpg", m, 0.3)
            println("$m cow: " + cow.dets.joinToString { "${Menu.names[it.best]} ${"%.2f".format(it.score)}" })
            assertTrue(cow.dets.any { it.best == 19 }, m)
        }
        val yard = things("yard.jpg", "tiny")
        assertTrue(yard.dets.count { it.best == 19 } >= 4, "a yard of cattle: ${yard.dets.map { Menu.names[it.best] }}")
    }

    @Test
    fun eachCarsPlateIsReadFromTheCar() {
        val ocr = OcrConfig.parse(Repo.file("models/ocr.json").readText())
        val looker = PlateLooker(PlatePipeline(ocr))
        val frame = AwtFrame(Repo.image("two_cars.jpg"))
        val all = things("two_cars.jpg", "tiny").dets.filter { it.best in Menu.PLATED }.sortedByDescending { (it.box[2] - it.box[0]) * (it.box[3] - it.box[1]) }
        val cars = all.take(2)
        val texts = cars.map { c ->
            val seen = PlateSeen()
            repeat(2) {
                seen.add(looker.read(frame, c.box, Nets.load("models/plate-detector-384.onnx"), 384, Nets.load("models/plate-ocr-fast.onnx"), "ocrFast"))
            }
            assertTrue(seen.sure, "${seen.result}")
            seen.result!!.text
        }
        assertEquals(setOf("241-D-12345", "AB12 CDE"), texts.toSet())
    }
}
