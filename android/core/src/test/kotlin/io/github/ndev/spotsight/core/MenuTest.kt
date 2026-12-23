package io.github.ndev.spotsight.core

import io.github.ndev.spotsight.core.things.Menu
import io.github.ndev.spotsight.core.things.Node
import io.github.ndev.spotsight.core.things.Picks
import io.github.ndev.spotsight.core.things.Specialist
import io.github.ndev.spotsight.core.things.Tick
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MenuTest {
    private fun node(id: String, n: Node = Menu.root): Node? = if (n.id == id) n else n.children.firstNotNullOfOrNull { node(id, it) }
    private fun at(id: String) = node(id) ?: error("no $id in the menu")

    @Test
    fun everythingTheFinderKnowsIsInTheMenuOnce() {
        assertEquals((0..79).toList(), Menu.root.kinds.map { it.coco }.sorted())
        assertEquals(80, Menu.root.kinds.map { it.name }.toSet().size, "names are different")
        assertEquals(Specialist.entries.toSet(), Menu.root.specialists.toSet())
        assertEquals(Specialist.entries.size, Menu.root.specialists.size)
        val ids = ArrayList<String>()
        fun walk(n: Node) { ids.add(n.id); n.children.forEach { walk(it) } }
        walk(Menu.root)
        assertEquals(ids.size, ids.toSet().size, "ids are different")
    }

    @Test
    fun firstLaunchTicksThingsButNoSpecialists() {
        val p = Picks.DEFAULT
        assertEquals(80, p.count)
        assertTrue(p.active.isEmpty())
        assertEquals(Tick.ON, p.tick(Menu.root))
        assertEquals("Everything", p.summary())
        assertEquals(p, Picks.parse(""))
    }

    @Test
    fun aGroupTicksItsThingsAndNeverPlates() {
        val none = Picks.DEFAULT.toggle(Menu.root)
        assertEquals(0, none.count)
        assertEquals("Nothing ticked", none.summary())
        val v = none.toggle(at("vehicles"))
        assertEquals(8, v.count)
        assertEquals(Tick.ON, v.tick(at("vehicles")))
        assertEquals(Tick.SOME, v.tick(Menu.root))
        assertFalse(v.has(Specialist.PLATES))
        assertEquals("Vehicles", v.summary())
        // Partly ticked becomes ticked, and ticked becomes unticked.
        val some = v.toggle(at("k2"))
        assertEquals(Tick.SOME, some.tick(at("vehicles")))
        assertEquals(Tick.ON, some.toggle(at("vehicles")).tick(at("vehicles")))
        assertEquals("7 things", some.summary())
    }

    @Test
    fun aSpecialistIsTickedByItselfAndGoesWithItsGroup() {
        val p = Picks.DEFAULT.toggle(at("plates"))
        assertTrue(p.has(Specialist.PLATES))
        assertEquals(80, p.count)
        assertTrue(p.useful(Specialist.PLATES))
        val off = p.set(at("vehicles"), false)
        assertFalse(off.has(Specialist.PLATES))
        assertFalse(p.set(Menu.root, false).has(Specialist.PLATES))
        assertFalse(off.set(at("plates"), true).useful(Specialist.PLATES), "no vehicles are ticked")
    }

    @Test
    fun onlyThisGroup() {
        val p = Picks.DEFAULT.toggle(at("plates")).toggle(at("breeds"))
        val o = p.only(at("animals"))
        assertEquals(setOf(Specialist.BREEDS), o.active)
        assertEquals("Animals", o.summary())
    }

    @Test
    fun savedAndReadBack() {
        val p = Picks.DEFAULT.toggle(at("food")).toggle(at("plates")).toggle(at("nature"))
        assertEquals(p, Picks.parse(p.write()))
        val none = Picks.DEFAULT.toggle(Menu.root)
        assertEquals(none, Picks.parse(none.write()))
        assertEquals(1, Picks.parse("2,99,x|nonsense").count)
    }

    @Test
    fun aGroupOfSpecialistsOnlyGoesByThem() {
        val g = at("closer")
        assertEquals(Tick.OFF, Picks.DEFAULT.tick(g))
        val p = Picks.DEFAULT.toggle(at("finer"))
        assertEquals(Tick.SOME, p.tick(g))
        assertEquals(Tick.ON, p.toggle(g).tick(g))
        assertEquals(Tick.ON, p.toggle(g).tick(Menu.root))
    }
}
