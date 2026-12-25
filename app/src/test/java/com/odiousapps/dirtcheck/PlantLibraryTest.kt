package com.odiousapps.dirtcheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlantLibraryTest {
    init { TestLibrary.load() }

    private val allKeys = Presets.generic8in1().map { it.key }.toSet()

    @Test
    fun everyPlantHasSaneTargetsForEveryReading() {
        for (plant in PlantLibrary.plants) {
            val t = plant.targets()
            assertEquals("${plant.name} covers every reading", allKeys, t.keys)
            for ((key, target) in t) {
                if (target.min != null && target.max != null) {
                    assertTrue("${plant.name} $key min <= max", target.min!! <= target.max!!)
                }
            }
            assertTrue("${plant.name} pH plausible", plant.ph.first >= 4.0 && plant.ph.second <= 8.5)
            assertTrue("${plant.name} category known", plant.category in PlantLibrary.categories)
        }
    }

    @Test
    fun namesAreUnique() {
        val names = PlantLibrary.builtIn.map { it.name.lowercase().trim() }
        assertEquals(names.groupBy { it }.filter { it.value.size > 1 }.keys.toString(), names.size, names.toSet().size)
    }

    /** library/plants.json is packed into the app: every entry must load, none silently dropped. */
    /** pH and temperature have their own fields; every other range is written out in
     *  "targets", so the file shows each plant's real numbers rather than relying on its class. */
    @Test
    fun everyPlantSpellsOutItsRanges() {
        val ranges = allKeys - setOf("ph", "temperature")
        for (plant in PlantLibrary.builtIn) {
            assertEquals("${plant.name} targets in library/plants.json", ranges, plant.overrides.keys)
        }
    }

    /** Kept in natural order by name, so a plant is easy to find (and add) in the file. */
    @Test
    fun libraryFileIsSortedByName() {
        val a = org.json.JSONArray(TestLibrary.file.readText())
        val names = List(a.length()) { a.getJSONObject(it).getString("name") }
        assertEquals(names.sortedWith(::naturalCompare), names)
    }

    @Test
    fun libraryFileLoadsWhole() {
        val entries = org.json.JSONArray(TestLibrary.file.readText()).length()
        assertTrue("library has plants", entries >= 90)
        assertEquals(entries, PlantLibrary.builtIn.size)
        assertTrue(PlantLibrary.builtIn.none { it.custom })
    }
}

class GrowthStageTest {
    init { TestLibrary.load() }

    private fun plant(name: String) = PlantLibrary.plants.first { it.name == name }

    @Test
    fun stagedPlantsHaveFourSaneStages() {
        val staged = PlantLibrary.plants.filter { it.stages != null }
        assertTrue(staged.size >= 15)
        for (plant in staged) {
            val stages = plant.stageTargets()
            assertEquals(plant.name, 4, stages.size)
            for ((stageName, targets) in stages) for ((key, t) in targets) {
                if (t.min != null && t.max != null) assertTrue("${plant.name} $stageName $key", t.min!! <= t.max!!)
            }
        }
    }

    @Test
    fun tomatoStagesShiftTheRightWay() {
        val s = plant("Tomato").stageTargets().associateBy { it.name }
        assertEquals(Target(20.0, 30.0), s.getValue("Seedling").targets["temperature"])
        val growN = s.getValue("Growing").targets.getValue("n").max!!
        val fruitN = s.getValue("Flowering & fruiting").targets.getValue("n").max!!
        assertTrue("less N when fruiting", fruitN < growN)
        val growK = s.getValue("Growing").targets.getValue("k").max!!
        val fruitK = s.getValue("Flowering & fruiting").targets.getValue("k").max!!
        assertTrue("more K when fruiting", fruitK > growK)
        assertTrue("seedlings want lower EC",
            s.getValue("Seedling").targets.getValue("ec").max!! < s.getValue("Growing").targets.getValue("ec").max!!)
    }

    @Test
    fun onionsDryOffButTomatoesDoNot() {
        val onion = plant("Onion").stageTargets().associateBy { it.name }
        assertTrue(onion.getValue("Maturing").targets.getValue("moisture").max!! <
            onion.getValue("Leaf growth").targets.getValue("moisture").max!!)
        val tomato = plant("Tomato").stageTargets().associateBy { it.name }
        assertEquals(tomato.getValue("Growing").targets["moisture"]!!.max, tomato.getValue("Ripening").targets["moisture"]!!.max)
    }

    @Test
    fun profilesWithoutStagesStillLoad() {
        val old = org.json.JSONObject("""{"name":"Old","notes":"","targets":{"ph":{"min":6,"max":7}}}""")
        val p = Profile.fromJson(old)
        assertTrue(!p.hasStages)
        assertEquals(Target(6.0, 7.0), p.currentTargets()["ph"])
    }
}

class LibrarySearchTest {
    init { TestLibrary.load() }

    private fun search(q: String) = PlantLibrary.plants.filter { PlantLibrary.matches(it, q) }.map { it.name }

    @Test
    fun findsMisspellingsAndOtherNames() {
        assertTrue(search("Corriander").contains("Coriander"))
        assertTrue(search("coriandr").contains("Coriander"))
        assertTrue(search("cilantro").contains("Coriander"))
        assertTrue(search("brocoli").contains("Broccoli"))
        assertTrue(search("capsicun").contains("Capsicum"))
        assertTrue(search("shallots").contains("Spring onion (scallion)"))
        assertTrue(search("chard").contains("Silverbeet"))
        assertTrue(search("natives").contains("Grevillea"))
        assertTrue(search("garlic chives").contains("Garlic chives"))
        assertTrue(search("mulberries").contains("Mulberry"))
        assertTrue(search("bay").contains("Bay tree"))
        assertTrue(search("ginger").contains("Ginger"))
        assertTrue(search("bay laurel").contains("Bay tree"))
        assertTrue(search("mullberry").contains("Mulberry"))
        assertTrue(search("chinese chives").contains("Garlic chives"))
        assertTrue(search("chives").containsAll(listOf("Chives", "Garlic chives")))
    }

    @Test
    fun doesNotMatchEverything() {
        val r = search("tomato")
        assertTrue(r.contains("Tomato"))
        assertTrue("tomato search stays focused: $r", r.size <= 3)
        assertEquals(PlantLibrary.plants.size, search("").size)
    }
}
