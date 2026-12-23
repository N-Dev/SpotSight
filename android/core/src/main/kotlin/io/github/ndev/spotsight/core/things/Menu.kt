package io.github.ndev.spotsight.core.things

/** Something the finder knows: its number in COCO (the pictures the finder learnt from) and what the app calls it. */
class Kind(val coco: Int, val name: String)

/**
 * Something that looks deeper than the finder can, on the things the finder found or on what the camera is
 * aimed at. Each runs its own AI model, and only while it's ticked.
 */
enum class Specialist(val key: String, val label: String, val about: String) {
    PLATES("plates", "Number plates", "Reads the plates of the vehicles ticked above. Plates are personal data, so this is always off until you tick it."),
    BREEDS("breeds", "Dog breeds", "Names the breed of each dog, with how sure it is."),
    BIRDS("birds", "Bird species", "Names the species of each bird. It needs to be fairly big in the picture."),
    NATURE("nature", "Plants and wildlife", "Species of flowers, trees, insects, fungi and wild animals: use Aim. Always check before you touch or eat anything."),
    FINER("finer", "Exact kinds", "A closer word for things: a rocking chair rather than a chair, a hatchback rather than a car."),
}

/** A line in the menu of what to spot: a group (with things or more groups in it), a thing, or a specialist. */
class Node(
    val id: String,
    val label: String,
    val kind: Kind? = null,
    val specialist: Specialist? = null,
    val children: List<Node> = emptyList(),
) {
    /** Every kind of thing in this group, however deep. */
    val kinds: List<Kind> by lazy { listOfNotNull(kind) + children.flatMap { it.kinds } }

    /** The specialists in this group, however deep. */
    val specialists: List<Specialist> by lazy { listOfNotNull(specialist) + children.flatMap { it.specialists } }
}

/** Everything the app can spot, as the sub-menus show it. */
object Menu {
    private fun group(id: String, label: String, vararg children: Node) = Node(id, label, children = children.toList())
    private fun thing(coco: Int, name: String) = Node("k$coco", name, kind = Kind(coco, name))
    private fun deep(s: Specialist) = Node(s.key, s.label, specialist = s)

    val root: Node = group(
        "all", "Everything",
        group("people", "People", thing(0, "Person")),
        group(
            "vehicles", "Vehicles",
            thing(2, "Car"), thing(7, "Van or truck"), thing(5, "Bus"), thing(3, "Motorbike"), thing(1, "Bicycle"),
            thing(6, "Train"), thing(8, "Boat"), thing(4, "Plane"),
            deep(Specialist.PLATES),
        ),
        group(
            "animals", "Animals",
            group("pets", "Pets", thing(16, "Dog"), thing(15, "Cat"), deep(Specialist.BREEDS)),
            group("farm", "Farm", thing(19, "Cow"), thing(18, "Sheep"), thing(17, "Horse")),
            group("wild", "Birds and wild animals", thing(14, "Bird"), thing(21, "Bear"), thing(20, "Elephant"), thing(22, "Zebra"), thing(23, "Giraffe"), deep(Specialist.BIRDS)),
        ),
        group(
            "home", "Around the house",
            group("furniture", "Furniture", thing(56, "Chair"), thing(57, "Sofa"), thing(59, "Bed"), thing(60, "Table"), thing(61, "Toilet"), thing(58, "Potted plant")),
            group(
                "kitchen", "Kitchen",
                thing(41, "Cup"), thing(40, "Wine glass"), thing(39, "Bottle"), thing(45, "Bowl"), thing(42, "Fork"), thing(43, "Knife"), thing(44, "Spoon"),
                thing(68, "Microwave"), thing(69, "Oven"), thing(70, "Toaster"), thing(71, "Sink"), thing(72, "Fridge"),
            ),
            group(
                "food", "Food",
                thing(46, "Banana"), thing(47, "Apple"), thing(49, "Orange"), thing(50, "Broccoli"), thing(51, "Carrot"), thing(48, "Sandwich"),
                thing(52, "Hot dog"), thing(53, "Pizza"), thing(54, "Doughnut"), thing(55, "Cake"),
            ),
            group("screens", "Screens and gadgets", thing(62, "TV or monitor"), thing(63, "Laptop"), thing(67, "Phone"), thing(66, "Keyboard"), thing(64, "Mouse"), thing(65, "Remote")),
            group("bits", "Bits and pieces", thing(73, "Book"), thing(74, "Clock"), thing(75, "Vase"), thing(76, "Scissors"), thing(77, "Teddy bear"), thing(78, "Hair dryer"), thing(79, "Toothbrush")),
        ),
        group(
            "out", "Out and about",
            group("carried", "Bags and things carried", thing(24, "Backpack"), thing(26, "Handbag"), thing(28, "Suitcase"), thing(25, "Umbrella"), thing(27, "Tie")),
            group(
                "sport", "Sport",
                thing(32, "Ball"), thing(29, "Frisbee"), thing(30, "Skis"), thing(31, "Snowboard"), thing(33, "Kite"), thing(34, "Baseball bat"),
                thing(35, "Baseball glove"), thing(36, "Skateboard"), thing(37, "Surfboard"), thing(38, "Tennis racket"),
            ),
            group("street", "On the street", thing(9, "Traffic light"), thing(11, "Stop sign"), thing(10, "Fire hydrant"), thing(12, "Parking meter"), thing(13, "Bench")),
        ),
        group("closer", "Look closer", deep(Specialist.FINER), deep(Specialist.NATURE)),
    )

    /** COCO number to the app's name for it. */
    val names: Array<String> = Array(80) { "" }.also { a -> for (k in root.kinds) a[k.coco] = k.name }

    /** The vehicles that have number plates (and that the plate reader looks at). */
    val PLATED = setOf(2, 3, 5, 7)
    const val DOG = 16
    const val BIRD = 14
}

/** Whether a menu line is ticked: all of it, none of it, or some. */
enum class Tick { ON, OFF, SOME }

/**
 * What's ticked. Ticking a group ticks every ordinary thing in it; specialists are only ever ticked by
 * themselves (they cost battery, and plates are personal), and are unticked with their group.
 */
class Picks private constructor(private val kinds: Set<Int>, private val specialists: Set<Specialist>) {
    companion object {
        /** At first launch: every ordinary thing, no specialists. */
        val DEFAULT = Picks(Menu.root.kinds.map { it.coco }.toSet(), emptySet())

        fun parse(s: String): Picks {
            if (s.isBlank()) return DEFAULT
            val parts = s.split('|')
            val k = parts[0].split(',').mapNotNull { it.toIntOrNull() }.filter { it in 0..79 }.toSet()
            val sp = parts.getOrElse(1) { "" }.split(',').mapNotNull { key -> Specialist.entries.firstOrNull { it.key == key } }.toSet()
            return Picks(k, sp)
        }
    }

    fun write(): String = kinds.sorted().joinToString(",") + "|" + specialists.joinToString(",") { it.key }

    fun has(coco: Int) = coco in kinds
    fun has(s: Specialist) = s in specialists
    val count: Int get() = kinds.size
    val active: Set<Specialist> get() = specialists

    fun tick(n: Node): Tick {
        n.specialist?.let { return if (it in specialists) Tick.ON else Tick.OFF }
        val k = n.kinds
        // A group of nothing but specialists goes by them.
        if (k.isEmpty()) {
            val on = n.specialists.count { it in specialists }
            return if (on == 0) Tick.OFF else if (on == n.specialists.size) Tick.ON else Tick.SOME
        }
        val on = k.count { it.coco in kinds }
        return if (on == 0) Tick.OFF else if (on == k.size) Tick.ON else Tick.SOME
    }

    /** Ticks or unticks a line and what's in it. A group that's partly ticked becomes ticked. */
    fun toggle(n: Node): Picks = set(n, tick(n) != Tick.ON)

    fun set(n: Node, on: Boolean): Picks {
        n.specialist?.let { return Picks(kinds, if (on) specialists + it else specialists - it) }
        val k = n.kinds.map { it.coco }.toSet()
        if (k.isEmpty()) return Picks(kinds, if (on) specialists + n.specialists else specialists - n.specialists.toSet())
        return if (on) Picks(kinds + k, specialists) else Picks(kinds - k, specialists - n.specialists.toSet())
    }

    /** With this specialist on or off, and everything else as it was. */
    fun with(s: Specialist, on: Boolean = true): Picks = Picks(kinds, if (on) specialists + s else specialists - s)

    /** Only this group, and nothing else (its specialists stay as they are). */
    fun only(n: Node): Picks = Picks(n.kinds.map { it.coco }.toSet(), specialists intersect n.specialists.toSet())

    /** "All 80 things", "Vehicles", "12 things": for the button on the camera. */
    fun summary(): String {
        if (kinds.size == Menu.root.kinds.size) return "Everything"
        if (kinds.isEmpty()) return "Nothing ticked"
        fun find(n: Node): String? {
            val k = n.kinds.map { it.coco }.toSet()
            if (k == kinds) return n.label
            return n.children.firstNotNullOfOrNull { find(it) }
        }
        return find(Menu.root) ?: "${kinds.size} things"
    }

    /** Whether a specialist has anything to look at with what's ticked. */
    fun useful(s: Specialist): Boolean = when (s) {
        Specialist.PLATES -> Menu.PLATED.any { it in kinds }
        Specialist.BREEDS -> Menu.DOG in kinds
        Specialist.BIRDS -> Menu.BIRD in kinds
        else -> true
    }

    override fun equals(other: Any?) = other is Picks && other.kinds == kinds && other.specialists == specialists
    override fun hashCode() = kinds.hashCode() * 31 + specialists.hashCode()
}
