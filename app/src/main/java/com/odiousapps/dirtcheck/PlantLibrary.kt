package com.odiousapps.dirtcheck

import kotlin.math.roundToLong

/**
 * The plant library. The built-in plants live in library/plants.json at the top of the repo,
 * which the build packs into the app as an asset (see app/build.gradle.kts), so the library
 * works offline. It uses the same format as your own plants (see [CustomPlants]).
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

    private fun Double.round1() = (this * 10).roundToLong() / 10.0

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

    /**
     * Forgiving search: matches name, other names and category, ignoring case,
     * doubled letters ("corriander") and one wrong, missing or extra letter.
     */
    fun matches(plant: Plant, query: String): Boolean {
        val q = squash(query)
        if (q.isEmpty()) return true
        val haystacks = listOf(plant.name, plant.category) + plant.aliases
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

    /** Category order in the library screen; any other category is listed after these. */
    val categories = listOf(
        "Vegetables", "Herbs", "Fruit and nuts", "Australian natives", "Ornamentals", "Lawns", "Indoor plants",
    )

    /** The plants from library/plants.json as packed into this build. */
    @Volatile
    var bundled: List<Plant> = emptyList()
        private set

    /** Fingerprint of the packed library/plants.json, so a sync made against an older build
     *  can be recognised and dropped (see [LibrarySync]). */
    @Volatile
    var bundledFingerprint: String = ""
        private set

    /** The built-in library: [bundled] with any changes synced over adb (see [LibrarySync]). */
    @Volatile
    var builtIn: List<Plant> = emptyList()
        private set

    @Volatile
    private var syncedPlants: List<Plant> = emptyList()
    @Volatile
    private var syncedRemoved: Set<String> = emptySet()

    /** Your own plants (from plants.json in the app's files), set by [CustomPlants]. */
    @Volatile
    private var customPlants: List<Plant> = emptyList()

    /** Built-in plants plus yours; yours replace a built-in plant with the same name. */
    @Volatile
    var plants: List<Plant> = emptyList()
        private set

    /** Loads the built-in library from its JSON text. Throws if any entry is invalid. */
    fun loadBuiltIn(json: String) {
        bundled = CustomPlants.parseAll(json).map { it.second.copy(custom = false) }
        bundledFingerprint = LibrarySync.fingerprint(json)
        syncedPlants = emptyList()
        syncedRemoved = emptySet()
        rebuildBuiltIn()
    }

    /** Applies changes synced over adb: [plants] are new or replace a bundled plant of the same
     *  name, and [removed] names are taken out. */
    fun setSynced(plants: List<Plant>, removed: Collection<String>) {
        syncedPlants = plants.map { it.copy(custom = false) }
        syncedRemoved = removed.map { it.lowercase() }.toSet()
        rebuildBuiltIn()
    }

    private fun rebuildBuiltIn() {
        val replaced = syncedPlants.map { it.name.lowercase() }.toSet()
        builtIn = bundled.filter { it.name.lowercase().let { n -> n !in syncedRemoved && n !in replaced } } + syncedPlants
        rebuild()
    }

    /** True if [plant] is exactly the built-in entry of the same name, so it adds nothing. */
    fun isSameAsBuiltIn(plant: Plant): Boolean {
        val mine = plant.copy(custom = false)
        return builtIn.any { it == mine }
    }

    fun setCustom(list: List<Plant>) {
        customPlants = list
        rebuild()
    }

    private fun rebuild() {
        val names = customPlants.map { it.name.lowercase() }.toSet()
        val cats = categories
        plants = (builtIn.filter { it.name.lowercase() !in names } + customPlants)
            .sortedWith(compareBy({ cats.indexOf(it.category).let { i -> if (i < 0) cats.size else i } }, { it.category }, { it.name.lowercase() }))
    }
}
