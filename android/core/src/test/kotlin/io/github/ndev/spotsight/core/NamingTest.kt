package io.github.ndev.spotsight.core

import io.github.ndev.spotsight.core.things.Answer
import io.github.ndev.spotsight.core.things.Classifier
import io.github.ndev.spotsight.core.things.ClassifierConfig
import io.github.ndev.spotsight.core.things.Labels
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Turning a namer's thousands of answers into a few words. */
class NamingTest {
    //                                 0            1                     2                        3      4         5         6    7
    private val labels = Labels.parse("Otter\t\tA\t\nRiver otter\tLutra\tA\t0\nEurasian otter\t\tA\t0\nMug\t\t\t\nPerson\t\t\t\nPerson\t\t\t\n\t\t\t\nBeagle\t\tAD\t\n")

    private fun answer(vararg p: Double) = Answer(labels, FloatArray(p.size) { p[it].toFloat() })

    @Test
    fun splitVotesAreAddedUpInTheEverydayWord() {
        val a = answer(0.20, 0.30, 0.23, 0.10, 0.0, 0.0, 0.0, 0.17).everyday(3)
        assertEquals(listOf("Otter", "River otter", "Eurasian otter"), a.map { it.name })
        assertEquals(0.73, a[0].p, 0.001)
        assertEquals("Lutra", a[1].detail)
    }

    @Test
    fun aLikelyExactKindKeepsItsName() {
        assertEquals("River otter", answer(0.1, 0.7, 0.05, 0.05, 0.0, 0.0, 0.0, 0.1).everyday(3)[0].name)
        // Nor is it made vaguer for a few votes more.
        assertEquals("River otter", answer(0.05, 0.4, 0.02, 0.33, 0.0, 0.0, 0.0, 0.2).everyday(3)[0].name)
    }

    @Test
    fun manyWordsForPeopleAreOnePerson() {
        val a = answer(0.0, 0.0, 0.0, 0.3, 0.25, 0.25, 0.0, 0.2).everyday(3)
        assertEquals("Person", a[0].name)
        assertEquals(0.5, a[0].p, 0.001)
    }

    @Test
    fun namelessAnswersNeverShow() {
        // Four fifths of the vote is for something that isn't a thing: the rest is out of what's left.
        val a = answer(0.0, 0.0, 0.0, 0.2, 0.0, 0.0, 0.8, 0.0)
        assertEquals(listOf("Mug"), a.top(5).map { it.name })
        assertEquals(1.0, a.everyday(3)[0].p, 0.001)
        assertTrue(answer(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0).everyday(3).isEmpty())
    }

    @Test
    fun breedsAreOutOfDogsOnly() {
        assertEquals(1.0, answer(0.5, 0.2, 0.0, 0.0, 0.0, 0.0, 0.0, 0.3).top(5, labels.within("D"))[0].p, 0.001)
    }

    private fun namer(name: String): Pair<Classifier, String> {
        val m = Json.obj(Repo.file("models/$name.json").readText())
        fun three(k: String) = (m[k] as List<*>).map { (it as Double).toFloat() }.toFloatArray()
        val l = Labels.parse(Repo.file("models/$name.tsv").readText())
        return Classifier(ClassifierConfig((m["size"] as Double).toInt(), three("mean"), three("std")), l) to "models/$name.onnx"
    }

    private fun ask(namer: Pair<Classifier, String>, image: String): Answer {
        val f = AwtFrame(Repo.image(image))
        return namer.first.look(f, Classifier.square(doubleArrayOf(0.0, 0.0, 1.0, 1.0), f.width, f.height), Nets.load(namer.second)).also { a ->
            println("${namer.second} $image: " + a.everyday(5).joinToString { "${it.name} ${"%.2f".format(it.p)}" })
        }
    }

    @Test
    fun theLabelsFitTheModels() {
        assertEquals(11821, namer("general").first.labels.size)
        assertEquals(10000, namer("nature").first.labels.size)
        val g = namer("general").first.labels
        assertTrue(g.parents.all { it < g.size })
        // People are never called anything but a person.
        assertTrue(g.names.count { it == "Person" } > 900)
        // Breeds include the ones people have, and no "hunting dog".
        val breeds = g.names.filterIndexed { i, _ -> g.within("D")[i] }
        for (b in listOf("Labrador retriever", "Border collie", "Irish wolfhound", "Cocker spaniel", "Pug")) assertTrue(b in breeds, b)
        assertTrue("Hunting dog" !in breeds)
    }

    @Test
    fun everydayThingsAndLivingThings() {
        val g = namer("general")
        val n = namer("nature")
        val living = g.first.labels.within("PFIBA")
        val coffee = ask(g, "coffee.jpg")
        assertTrue(coffee.top(3).any { "cup" in it.name.lowercase() || "coffee" in it.name.lowercase() || "espresso" in it.name.lowercase() }, "${coffee.top(3)}")
        assertTrue(coffee.mass(living) < 0.2)
        assertTrue(ask(g, "cat.jpg").mass(living) > 0.6)
        assertTrue(ask(g, "car_ie.jpg").mass(g.first.labels.within("V")) > 0.4)
        for ((image, species) in listOf("chaffinch.jpg" to "Fringilla coelebs", "foxglove.jpg" to "Digitalis purpurea", "bracket_fungus.jpg" to "Laetiporus sulphureus")) {
            assertTrue(ask(g, image).mass(living) > 0.35, "$image is alive")
            assertEquals(species, ask(n, image).top(1)[0].detail, image)
        }
    }
}
