package com.odiousapps.dirtcheck

/**
 * Built-in plant library.
 *
 * pH and soil temperature are given for each plant. Moisture, EC, N/P/K, salinity and
 * TDS come from the plant's class (how much water it likes, how hungry it is, how well it
 * copes with salt, and whether it's phosphorus-sensitive), because published "ideal"
 * figures for those vary a lot between sources, soils and probes.
 *
 * Moisture is volumetric water content (%), which is what these probes report.
 * Nutrient figures are mg/kg as the probe reports them. Cheap probes estimate NPK
 * from conductivity, so treat them as a trend rather than a lab result.
 */
object PlantLibrary {

    /** How wet the plant likes its soil (volumetric water content, %). */
    enum class Water(val min: Double, val max: Double, val label: String) {
        VERY_DRY(5.0, 15.0, "Very dry"),
        DRY(10.0, 25.0, "Dry, free draining"),
        MODERATE(20.0, 40.0, "Evenly moist"),
        MOIST(30.0, 50.0, "Consistently moist"),
        WET(40.0, 60.0, "Wet"),
    }

    /** How hungry the plant is: sets EC, N, P and K. */
    enum class Feed(
        val label: String,
        val ec: Pair<Double, Double>,
        val n: Pair<Double, Double>,
        val p: Pair<Double?, Double>,
        val k: Pair<Double, Double>,
    ) {
        /** Proteaceae and similar: phosphorus can kill them. */
        LOW_P("Light feeder, phosphorus-sensitive", 50.0 to 500.0, 10.0 to 50.0, null to 10.0, 50.0 to 150.0),
        LIGHT("Light feeder", 100.0 to 700.0, 20.0 to 60.0, 10.0 to 40.0, 60.0 to 150.0),
        MEDIUM("Moderate feeder", 300.0 to 1200.0, 40.0 to 120.0, 20.0 to 60.0, 100.0 to 250.0),
        HEAVY("Heavy feeder", 500.0 to 1800.0, 80.0 to 200.0, 30.0 to 100.0, 150.0 to 350.0),
    }

    /** Upper limits for salinity and TDS (mg/L). */
    enum class Salt(val salinityMax: Double, val tdsMax: Double, val label: String) {
        SENSITIVE(400.0, 500.0, "Salt-sensitive"),
        MODERATE(800.0, 1000.0, "Moderately salt-tolerant"),
        TOLERANT(1600.0, 2000.0, "Salt-tolerant"),
    }

    /** How a stage shifts the plant's base targets. Multipliers apply to both ends of a range. */
    data class StageSpec(
        val name: String,
        val n: Double = 1.0,
        val p: Double = 1.0,
        val k: Double = 1.0,
        val ec: Double = 1.0,
        val seedling: Boolean = false,   // use germination temperature, keep surface moist
        val dryOff: Boolean = false,     // let the soil dry before harvest (if the plant needs it)
    )

    /** Kinds of crop whose needs change through the season. */
    enum class Stages(val specs: List<StageSpec>) {
        FRUITING(listOf(
            StageSpec("Seedling", n = 0.6, k = 0.8, ec = 0.5, seedling = true),
            StageSpec("Growing", n = 1.2),
            StageSpec("Flowering & fruiting", n = 0.7, p = 1.2, k = 1.3, ec = 1.15),
            StageSpec("Ripening", n = 0.5, p = 0.8, ec = 0.8, dryOff = true),
        )),
        BULB(listOf(
            StageSpec("Seedling", n = 0.6, k = 0.8, ec = 0.5, seedling = true),
            StageSpec("Leaf growth", n = 1.2),
            StageSpec("Bulbing", n = 0.6, k = 1.3),
            StageSpec("Maturing", n = 0.4, p = 0.8, ec = 0.8, dryOff = true),
        )),
        ROOT(listOf(
            StageSpec("Seedling", n = 0.6, k = 0.8, ec = 0.5, seedling = true),
            StageSpec("Leaf growth", n = 1.1),
            StageSpec("Root development", n = 0.6, p = 1.1, k = 1.3),
            StageSpec("Before harvest", n = 0.4, p = 0.8, ec = 0.8, dryOff = true),
        )),
    }

    data class Plant(
        val name: String,
        val category: String,
        val ph: Pair<Double, Double>,
        val temp: Pair<Double, Double>,
        val water: Water,
        val feed: Feed,
        val salt: Salt,
        val note: String = "",
        val stages: Stages? = null,
        val germ: Pair<Double, Double>? = null,   // germination soil temperature, if different
        val dryOff: Boolean = false,              // soil should dry off before harvest
        val aliases: List<String> = emptyList(),  // other names to search by
        /** Exact ranges that replace the class-derived ones (your own plants can set these). */
        val overrides: Map<String, Target> = emptyMap(),
        val custom: Boolean = false,              // added by you, not built in
    ) {
        fun targets(): MutableMap<String, Target> = baseTargets().apply { putAll(overrides) }

        private fun baseTargets(): MutableMap<String, Target> = mutableMapOf(
            "moisture" to Target(water.min, water.max),
            "temperature" to Target(temp.first, temp.second),
            "ec" to Target(feed.ec.first, feed.ec.second),
            "ph" to Target(ph.first, ph.second),
            "n" to Target(feed.n.first, feed.n.second),
            "p" to Target(feed.p.first, feed.p.second),
            "k" to Target(feed.k.first, feed.k.second),
            "salinity" to Target(null, salt.salinityMax),
            "tds" to Target(null, salt.tdsMax),
        )

        fun summary() = "${water.label} · ${feed.label} · ${salt.label}"

        /** Targets for each growth stage, or empty if this plant uses one set all season. */
        fun stageTargets(): List<Stage> = stages?.specs?.map { spec ->
            val t = targets()
            fun scale(key: String, m: Double) {
                val x = t.getValue(key)
                t[key] = Target(x.min?.let { it * m }, x.max?.let { it * m })
            }
            scale("n", spec.n); scale("p", spec.p); scale("k", spec.k); scale("ec", spec.ec)
            if (spec.seedling) {
                germ?.let { t["temperature"] = Target(it.first, it.second) }
                // Seedlings have tiny roots: keep the top of the range so they never dry out.
                val m = t.getValue("moisture")
                t["moisture"] = Target(((m.min ?: 0.0) + (m.max ?: 0.0)) / 2, m.max)
            }
            if (spec.dryOff && dryOff) {
                val m = t.getValue("moisture")
                t["moisture"] = Target(maxOf(5.0, (m.min ?: 10.0) - 10), maxOf(15.0, (m.max ?: 30.0) - 10))
            }
            Stage(spec.name, t.mapValues { (_, v) -> Target(v.min?.round1(), v.max?.round1()) }.toMutableMap())
        } ?: emptyList()

        fun toProfile() = Profile(
            name, targets(),
            listOf(summary(), note).filter { it.isNotBlank() }.joinToString(". ") +
                ". From the DirtCheck plant library: adjust to suit your own soil.",
            stageTargets().toMutableList(),
        )
    }

    private const val VEG = "Vegetables"
    private const val HERB = "Herbs"
    private const val FRUIT = "Fruit and nuts"
    private const val NATIVE = "Australian natives"
    private const val ORN = "Ornamentals"
    private const val LAWN = "Lawns"
    private const val INDOOR = "Indoor plants"

    private fun Double.round1() = Math.round(this * 10) / 10.0

    private fun p(
        name: String, cat: String, phLo: Double, phHi: Double, tLo: Double, tHi: Double,
        water: Water, feed: Feed, salt: Salt, note: String = "",
        stages: Stages? = null, germ: Pair<Double, Double>? = null, dryOff: Boolean = false,
    ) = Plant(name, cat, phLo to phHi, tLo to tHi, water, feed, salt, note, stages, germ, dryOff)

    /**
     * Profiles added from the library before growth stages existed get their stages,
     * but only if their targets are still the library's (so your own edits are never lost).
     * Returns the names of the profiles upgraded.
     */
    fun addStagesToExisting(store: Store): List<String> {
        val profiles = store.profiles
        val upgraded = mutableListOf<String>()
        for (profile in profiles) {
            if (profile.hasStages) continue
            val plant = plants.firstOrNull { it.name == profile.name && it.stages != null } ?: continue
            if (!sameTargets(profile.targets, plant.targets())) continue
            profile.stages += plant.stageTargets()
            profile.activeStage = 1   // "Growing": the safest guess for a plant already in the ground
            upgraded += profile.name
        }
        if (upgraded.isNotEmpty()) store.profiles = profiles
        return upgraded
    }

    private fun sameTargets(a: Map<String, Target>, b: Map<String, Target>): Boolean {
        fun close(x: Double?, y: Double?) = (x == null && y == null) || (x != null && y != null && kotlin.math.abs(x - y) < 1e-6)
        val keys = a.keys + b.keys
        return keys.all { k ->
            val x = a[k]; val y = b[k]
            close(x?.min, y?.min) && close(x?.max, y?.max)
        }
    }

    /** Other names people search by. */
    private val aliases = mapOf(
        "Coriander" to listOf("cilantro", "chinese parsley"),
        "Capsicum" to listOf("bell pepper", "pepper", "sweet pepper"),
        "Chilli" to listOf("chili", "chile", "hot pepper", "jalapeno"),
        "Eggplant" to listOf("aubergine", "brinjal"),
        "Zucchini and squash" to listOf("courgette", "marrow", "squash"),
        "Silverbeet" to listOf("chard", "swiss chard", "spinach beet"),
        "Beetroot" to listOf("beet", "beets"),
        "Spring onion (scallion)" to listOf("shallot", "shallots", "green onion", "scallion"),
        "Sweet corn" to listOf("corn", "maize"),
        "Sweet potato" to listOf("kumara", "yam"),
        "Beans" to listOf("green beans", "bush beans", "climbing beans"),
        "Peas" to listOf("snow peas", "sugar snap"),
        "Pumpkin" to listOf("butternut", "squash"),
        "Kale" to listOf("cavolo nero"),
        "Garlic chives" to listOf("chinese chives", "nira", "gow choy", "allium tuberosum"),
        "Citrus (lemon, orange, lime)" to listOf("mandarin", "grapefruit", "cumquat", "kumquat"),
        "Stone fruit (peach, plum)" to listOf("nectarine", "apricot", "cherry"),
        "Grapevine" to listOf("grape", "grapes"),
        "Bay tree" to listOf("bay", "bay leaf", "bay laurel", "sweet bay", "laurel", "laurus nobilis"),
        "Ginger" to listOf("ginger root", "zingiber"),
        "Mulberry" to listOf("mulberries", "morus", "black mulberry", "white mulberry", "dwarf mulberry"),
        "Bottlebrush (Callistemon)" to listOf("callistemon", "melaleuca"),
        "Wattle (Acacia)" to listOf("acacia"),
        "Eucalyptus" to listOf("gum tree", "gum"),
        "Succulents and cacti" to listOf("cactus", "aloe", "jade"),
        "Snake plant" to listOf("sansevieria", "mother in law's tongue"),
        "Pothos" to listOf("devil's ivy", "money plant"),
        "Peace lily" to listOf("spathiphyllum"),
        "Couch" to listOf("bermuda grass"),
        "Buffalo" to listOf("sir walter"),
    )

    /**
     * Forgiving search: matches name, other names and category, ignoring case,
     * doubled letters ("corriander") and one wrong, missing or extra letter.
     */
    fun matches(plant: Plant, query: String): Boolean {
        val q = squash(query)
        if (q.isEmpty()) return true
        val haystacks = listOf(plant.name, plant.category) + aliases[plant.name].orEmpty() + plant.aliases
        return haystacks.any { h ->
            val s = squash(h)
            if (s.contains(q)) return@any true
            // Typo tolerance for queries long enough to be meaningful.
            if (q.length < 4) return@any false
            val allowed = if (q.length >= 7) 2 else 1
            s.split(' ').any { word ->
                editDistance(word.take(q.length + 1), q) <= allowed ||
                    editDistance(word.take(q.length), q) <= allowed ||
                    editDistance(word, q) <= allowed
            }
        }
    }

    /** Lower case, letters and spaces only, doubled letters collapsed. */
    private fun squash(s: String): String {
        val clean = s.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")
            .split(' ').filter { it.isNotEmpty() }.joinToString(" ")
        val out = StringBuilder()
        for (c in clean) if (out.isEmpty() || out.last() != c || c == ' ') out.append(c)
        return out.toString()
    }

    private fun editDistance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return prev[b.length]
    }

    val categories = listOf(VEG, HERB, FRUIT, NATIVE, ORN, LAWN, INDOOR)

    /** Your own plants (from plants.json), set by [CustomPlants]. */
    @Volatile
    private var customPlants: List<Plant> = emptyList()

    /** Built-in plants plus yours; yours replace a built-in plant with the same name. */
    @Volatile
    var plants: List<Plant> = emptyList()
        private set

    fun setCustom(list: List<Plant>) {
        customPlants = list
        val names = list.map { it.name.lowercase() }.toSet()
        val cats = categories
        plants = (builtIn.filter { it.name.lowercase() !in names } + list)
            .sortedWith(compareBy({ cats.indexOf(it.category).let { i -> if (i < 0) cats.size else i } }, { it.category }, { it.name.lowercase() }))
    }

    val builtIn: List<Plant> = listOf(
        // ---- Vegetables ----
        p("Tomato", VEG, 6.0, 6.8, 18.0, 30.0, Water.MOIST, Feed.HEAVY, Salt.MODERATE, "Keep moisture even to avoid blossom end rot", stages = Stages.FRUITING, germ = 20.0 to 30.0),
        p("Capsicum", VEG, 6.0, 6.8, 20.0, 30.0, Water.MOIST, Feed.HEAVY, Salt.SENSITIVE, stages = Stages.FRUITING, germ = 21.0 to 30.0),
        p("Chilli", VEG, 6.0, 6.8, 20.0, 32.0, Water.MODERATE, Feed.HEAVY, Salt.SENSITIVE, stages = Stages.FRUITING, germ = 21.0 to 32.0),
        p("Eggplant", VEG, 5.5, 6.8, 21.0, 32.0, Water.MOIST, Feed.HEAVY, Salt.MODERATE, stages = Stages.FRUITING, germ = 24.0 to 32.0),
        p("Cucumber", VEG, 6.0, 7.0, 20.0, 32.0, Water.MOIST, Feed.HEAVY, Salt.MODERATE, stages = Stages.FRUITING, germ = 20.0 to 32.0),
        p("Zucchini and squash", VEG, 6.0, 7.0, 18.0, 30.0, Water.MOIST, Feed.HEAVY, Salt.MODERATE, stages = Stages.FRUITING, germ = 21.0 to 32.0),
        p("Pumpkin", VEG, 6.0, 7.0, 18.0, 30.0, Water.MODERATE, Feed.HEAVY, Salt.MODERATE, stages = Stages.FRUITING, germ = 21.0 to 32.0, dryOff = true),
        p("Sweet corn", VEG, 5.8, 6.8, 16.0, 30.0, Water.MOIST, Feed.HEAVY, Salt.MODERATE, stages = Stages.FRUITING, germ = 16.0 to 32.0),
        p("Beans", VEG, 6.0, 7.0, 16.0, 28.0, Water.MODERATE, Feed.LIGHT, Salt.SENSITIVE, "Fixes its own nitrogen, so go easy on N", stages = Stages.FRUITING, germ = 16.0 to 30.0),
        p("Peas", VEG, 6.0, 7.5, 10.0, 22.0, Water.MODERATE, Feed.LIGHT, Salt.SENSITIVE, "Fixes its own nitrogen, so go easy on N", stages = Stages.FRUITING, germ = 10.0 to 24.0),
        p("Lettuce", VEG, 6.0, 7.0, 10.0, 22.0, Water.MOIST, Feed.MEDIUM, Salt.SENSITIVE, "Bolts in hot soil"),
        p("Spinach", VEG, 6.5, 7.5, 8.0, 22.0, Water.MOIST, Feed.MEDIUM, Salt.MODERATE),
        p("Silverbeet", VEG, 6.0, 7.5, 10.0, 25.0, Water.MOIST, Feed.MEDIUM, Salt.TOLERANT),
        p("Cabbage", VEG, 6.0, 7.5, 10.0, 22.0, Water.MOIST, Feed.HEAVY, Salt.MODERATE),
        p("Broccoli", VEG, 6.0, 7.0, 10.0, 22.0, Water.MOIST, Feed.HEAVY, Salt.MODERATE),
        p("Cauliflower", VEG, 6.0, 7.0, 10.0, 22.0, Water.MOIST, Feed.HEAVY, Salt.MODERATE),
        p("Kale", VEG, 6.0, 7.5, 8.0, 24.0, Water.MOIST, Feed.MEDIUM, Salt.MODERATE),
        p("Carrot", VEG, 6.0, 7.0, 10.0, 24.0, Water.MODERATE, Feed.LIGHT, Salt.SENSITIVE, "Too much nitrogen gives hairy, forked roots", stages = Stages.ROOT),
        p("Beetroot", VEG, 6.0, 7.5, 10.0, 24.0, Water.MODERATE, Feed.MEDIUM, Salt.TOLERANT, stages = Stages.ROOT),
        p("Radish", VEG, 6.0, 7.0, 8.0, 22.0, Water.MODERATE, Feed.LIGHT, Salt.SENSITIVE),
        p("Onion", VEG, 6.0, 7.0, 10.0, 25.0, Water.MODERATE, Feed.MEDIUM, Salt.SENSITIVE, stages = Stages.BULB, dryOff = true),
        p("Spring onion (scallion)", VEG, 6.0, 7.0, 10.0, 25.0, Water.MOIST, Feed.MEDIUM, Salt.SENSITIVE, "Shallow roots: keep the top few cm moist"),
        p("Garlic", VEG, 6.0, 7.0, 8.0, 22.0, Water.MODERATE, Feed.MEDIUM, Salt.SENSITIVE, "Let the soil dry off as bulbs mature", stages = Stages.BULB, dryOff = true),
        p("Leek", VEG, 6.0, 7.5, 10.0, 24.0, Water.MOIST, Feed.MEDIUM, Salt.MODERATE),
        p("Potato", VEG, 5.0, 6.5, 12.0, 24.0, Water.MOIST, Feed.HEAVY, Salt.MODERATE, "Lower pH helps prevent common scab", stages = Stages.ROOT, dryOff = true),
        p("Sweet potato", VEG, 5.5, 6.5, 21.0, 32.0, Water.MODERATE, Feed.LIGHT, Salt.MODERATE, "Too much nitrogen gives leaves, not tubers", stages = Stages.ROOT, dryOff = true),
        p("Asparagus", VEG, 6.5, 7.5, 12.0, 28.0, Water.MODERATE, Feed.MEDIUM, Salt.TOLERANT),
        p("Celery", VEG, 6.0, 7.0, 12.0, 24.0, Water.WET, Feed.HEAVY, Salt.MODERATE),
        p("Rhubarb", VEG, 5.5, 7.0, 8.0, 24.0, Water.MOIST, Feed.HEAVY, Salt.MODERATE),

        // ---- Herbs ----
        p("Basil", HERB, 6.0, 7.0, 20.0, 30.0, Water.MOIST, Feed.MEDIUM, Salt.SENSITIVE),
        p("Parsley", HERB, 6.0, 7.0, 10.0, 25.0, Water.MOIST, Feed.MEDIUM, Salt.MODERATE),
        p("Coriander", HERB, 6.2, 6.8, 10.0, 24.0, Water.MODERATE, Feed.MEDIUM, Salt.SENSITIVE, "Bolts in hot soil"),
        p("Mint", HERB, 6.0, 7.0, 12.0, 26.0, Water.WET, Feed.MEDIUM, Salt.MODERATE),
        p("Chives", HERB, 6.0, 7.0, 10.0, 25.0, Water.MODERATE, Feed.MEDIUM, Salt.MODERATE),
        p("Garlic chives", HERB, 6.0, 7.0, 10.0, 28.0, Water.MODERATE, Feed.MEDIUM, Salt.MODERATE, "Flat leaves with a mild garlic flavour; cut off flower heads to stop self-seeding"),
        p("Bay tree", HERB, 6.0, 7.5, 10.0, 28.0, Water.MODERATE, Feed.LIGHT, Salt.MODERATE, "Needs free-draining soil: let the top few cm dry between waterings, and never let it sit wet"),
        p("Rosemary", HERB, 6.0, 7.5, 15.0, 30.0, Water.DRY, Feed.LIGHT, Salt.MODERATE),
        p("Thyme", HERB, 6.0, 8.0, 15.0, 30.0, Water.DRY, Feed.LIGHT, Salt.MODERATE),
        p("Oregano", HERB, 6.0, 8.0, 15.0, 30.0, Water.DRY, Feed.LIGHT, Salt.MODERATE),
        p("Sage", HERB, 6.0, 7.5, 15.0, 28.0, Water.DRY, Feed.LIGHT, Salt.MODERATE),
        p("Ginger", HERB, 5.5, 6.5, 22.0, 32.0, Water.MOIST, Feed.HEAVY, Salt.SENSITIVE, "Plant rhizome pieces in warm soil; ease off watering as the leaves yellow before harvest", stages = Stages.ROOT, germ = 22.0 to 30.0, dryOff = true),
        p("Lemongrass", HERB, 5.5, 7.0, 20.0, 32.0, Water.MOIST, Feed.MEDIUM, Salt.MODERATE),

        // ---- Fruit and nuts ----
        p("Strawberry", FRUIT, 5.5, 6.5, 12.0, 24.0, Water.MOIST, Feed.MEDIUM, Salt.SENSITIVE, stages = Stages.FRUITING),
        p("Blueberry", FRUIT, 4.5, 5.5, 12.0, 26.0, Water.MOIST, Feed.LIGHT, Salt.SENSITIVE, "Needs acid soil; use an azalea-type fertiliser"),
        p("Raspberry", FRUIT, 5.5, 6.5, 10.0, 24.0, Water.MOIST, Feed.MEDIUM, Salt.SENSITIVE),
        p("Citrus (lemon, orange, lime)", FRUIT, 6.0, 7.0, 18.0, 30.0, Water.MODERATE, Feed.HEAVY, Salt.SENSITIVE, "Hates wet feet"),
        p("Avocado", FRUIT, 5.5, 6.5, 18.0, 28.0, Water.MODERATE, Feed.MEDIUM, Salt.SENSITIVE, "Prone to root rot in soggy soil"),
        p("Mango", FRUIT, 5.5, 7.0, 22.0, 32.0, Water.MODERATE, Feed.MEDIUM, Salt.MODERATE),
        p("Banana", FRUIT, 5.5, 7.0, 22.0, 32.0, Water.MOIST, Feed.HEAVY, Salt.MODERATE),
        p("Passionfruit", FRUIT, 6.0, 7.0, 18.0, 30.0, Water.MODERATE, Feed.MEDIUM, Salt.SENSITIVE),
        p("Fig", FRUIT, 6.0, 7.5, 16.0, 30.0, Water.MODERATE, Feed.LIGHT, Salt.MODERATE),
        p("Apple", FRUIT, 6.0, 7.0, 10.0, 24.0, Water.MODERATE, Feed.MEDIUM, Salt.SENSITIVE),
        p("Stone fruit (peach, plum)", FRUIT, 6.0, 7.0, 12.0, 26.0, Water.MODERATE, Feed.MEDIUM, Salt.SENSITIVE),
        p("Mulberry", FRUIT, 6.0, 7.5, 12.0, 30.0, Water.MODERATE, Feed.MEDIUM, Salt.MODERATE, "Drought-hardy once established, but water steadily while fruit is forming to stop it dropping"),
        p("Grapevine", FRUIT, 5.5, 7.0, 16.0, 30.0, Water.DRY, Feed.LIGHT, Salt.MODERATE),
        p("Olive", FRUIT, 6.5, 8.0, 15.0, 30.0, Water.DRY, Feed.LIGHT, Salt.TOLERANT),
        p("Macadamia", FRUIT, 5.0, 6.5, 18.0, 28.0, Water.MODERATE, Feed.LOW_P, Salt.SENSITIVE, "Proteaceae: avoid high-phosphorus fertiliser"),

        // ---- Australian natives ----
        p("Grevillea", NATIVE, 5.0, 6.5, 12.0, 30.0, Water.DRY, Feed.LOW_P, Salt.MODERATE, "Use native (low-P) fertiliser only"),
        p("Banksia", NATIVE, 5.0, 6.5, 12.0, 30.0, Water.DRY, Feed.LOW_P, Salt.MODERATE, "Use native (low-P) fertiliser only"),
        p("Waratah", NATIVE, 5.0, 6.0, 10.0, 25.0, Water.MODERATE, Feed.LOW_P, Salt.SENSITIVE, "Needs excellent drainage; low-P fertiliser only"),
        p("Boronia", NATIVE, 5.0, 6.5, 10.0, 24.0, Water.MOIST, Feed.LOW_P, Salt.SENSITIVE, "Cool, moist roots; low-P fertiliser only"),
        p("Kangaroo paw", NATIVE, 5.5, 6.5, 12.0, 30.0, Water.DRY, Feed.LOW_P, Salt.MODERATE),
        p("Bottlebrush (Callistemon)", NATIVE, 5.5, 7.0, 12.0, 30.0, Water.MODERATE, Feed.LIGHT, Salt.MODERATE, "Copes with wet soil better than most natives"),
        p("Lilly pilly", NATIVE, 5.5, 7.0, 14.0, 30.0, Water.MODERATE, Feed.MEDIUM, Salt.MODERATE),
        p("Eucalyptus", NATIVE, 5.5, 7.5, 12.0, 32.0, Water.DRY, Feed.LIGHT, Salt.MODERATE),
        p("Wattle (Acacia)", NATIVE, 5.5, 7.5, 12.0, 32.0, Water.DRY, Feed.LIGHT, Salt.MODERATE, "Fixes its own nitrogen"),
        p("Lomandra", NATIVE, 5.5, 8.0, 10.0, 32.0, Water.DRY, Feed.LIGHT, Salt.TOLERANT),
        p("Westringia", NATIVE, 6.0, 8.0, 10.0, 32.0, Water.DRY, Feed.LIGHT, Salt.TOLERANT, "Good in coastal gardens"),
        p("Native violet", NATIVE, 5.5, 7.0, 10.0, 26.0, Water.MOIST, Feed.LIGHT, Salt.SENSITIVE),

        // ---- Ornamentals ----
        p("Rose", ORN, 6.0, 7.0, 15.0, 28.0, Water.MOIST, Feed.HEAVY, Salt.MODERATE),
        p("Hydrangea", ORN, 5.5, 7.0, 12.0, 26.0, Water.MOIST, Feed.MEDIUM, Salt.SENSITIVE, "Acid soil gives blue flowers, alkaline gives pink"),
        p("Azalea", ORN, 4.5, 5.5, 12.0, 24.0, Water.MOIST, Feed.LIGHT, Salt.SENSITIVE, "Shallow roots: don't let them dry out"),
        p("Camellia", ORN, 5.0, 6.5, 12.0, 24.0, Water.MOIST, Feed.LIGHT, Salt.SENSITIVE),
        p("Gardenia", ORN, 5.0, 6.0, 16.0, 28.0, Water.MOIST, Feed.MEDIUM, Salt.SENSITIVE, "Yellow leaves often mean the pH is too high"),
        p("Hibiscus", ORN, 6.0, 7.0, 18.0, 30.0, Water.MOIST, Feed.HEAVY, Salt.MODERATE),
        p("Frangipani", ORN, 6.0, 7.0, 18.0, 32.0, Water.DRY, Feed.LIGHT, Salt.MODERATE, "Keep dry over winter"),
        p("Lavender", ORN, 6.5, 8.0, 12.0, 30.0, Water.DRY, Feed.LIGHT, Salt.MODERATE),
        p("Agapanthus", ORN, 6.0, 7.5, 10.0, 30.0, Water.DRY, Feed.LIGHT, Salt.TOLERANT),
        p("Succulents and cacti", ORN, 6.0, 7.5, 15.0, 32.0, Water.VERY_DRY, Feed.LIGHT, Salt.TOLERANT, "Let the soil dry right out between waterings"),

        // ---- Lawns ----
        p("Couch", LAWN, 5.5, 7.0, 18.0, 32.0, Water.MODERATE, Feed.MEDIUM, Salt.TOLERANT),
        p("Kikuyu", LAWN, 5.5, 7.5, 18.0, 32.0, Water.MODERATE, Feed.MEDIUM, Salt.MODERATE),
        p("Buffalo", LAWN, 6.0, 7.5, 16.0, 32.0, Water.MODERATE, Feed.MEDIUM, Salt.TOLERANT),
        p("Zoysia", LAWN, 6.0, 7.5, 18.0, 32.0, Water.MODERATE, Feed.LIGHT, Salt.TOLERANT),
        p("Tall fescue", LAWN, 5.5, 7.0, 10.0, 24.0, Water.MODERATE, Feed.MEDIUM, Salt.MODERATE, "Cool-season grass"),

        // ---- Indoor plants ----
        p("Monstera", INDOOR, 5.5, 7.0, 18.0, 30.0, Water.MODERATE, Feed.MEDIUM, Salt.SENSITIVE),
        p("Peace lily", INDOOR, 5.8, 6.5, 18.0, 28.0, Water.MOIST, Feed.LIGHT, Salt.SENSITIVE, "Droops when dry, recovers after watering"),
        p("Fiddle leaf fig", INDOOR, 6.0, 7.0, 18.0, 28.0, Water.MODERATE, Feed.MEDIUM, Salt.SENSITIVE, "Dislikes soggy soil"),
        p("Pothos", INDOOR, 6.0, 7.0, 18.0, 30.0, Water.MODERATE, Feed.LIGHT, Salt.SENSITIVE),
        p("Snake plant", INDOOR, 5.5, 7.5, 16.0, 30.0, Water.VERY_DRY, Feed.LIGHT, Salt.MODERATE, "Overwatering is the usual killer"),
        p("Boston fern", INDOOR, 5.0, 6.5, 16.0, 26.0, Water.MOIST, Feed.LIGHT, Salt.SENSITIVE),
    )

    init {
        setCustom(emptyList())
    }
}
