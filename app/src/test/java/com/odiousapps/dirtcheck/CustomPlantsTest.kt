package com.odiousapps.dirtcheck

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CustomPlantsTest {
    init { TestLibrary.load() }


    @After
    fun reset() = PlantLibrary.setCustom(emptyList())

    private val turmeric = """
        {"name":"Turmeric","category":"Herbs","ph":[5.5,6.5],"temp":[22,32],
         "water":"moist","feed":"HEAVY","salt":"SENSITIVE","stages":"ROOT","germ":[22,30],
         "dryOff":true,"aliases":["curcuma"],"targets":{"salinity":[null,300]}}
    """

    @Test
    fun parsesAFullEntry() {
        val (_, p) = CustomPlants.parseAll(turmeric).single()
        assertEquals("Turmeric", p.name)
        assertEquals(PlantLibrary.Water.MOIST, p.water)      // case-insensitive
        assertEquals(PlantLibrary.Stages.ROOT, p.stages)
        assertEquals(Target(null, 300.0), p.targets()["salinity"])   // override wins
        assertEquals(Target(5.5, 6.5), p.targets()["ph"])
        assertEquals(4, p.stageTargets().size)
        assertTrue(p.custom)
    }

    @Test
    fun addedPlantsAreSearchableAndReplaceBuiltIns() {
        val myTomato = """{"name":"tomato","category":"Vegetables","ph":[6.2,6.6],"temp":[18,30],"water":"MOIST","feed":"HEAVY","salt":"MODERATE"}"""
        val all = CustomPlants.parseAll("[$turmeric, $myTomato]").map { it.second }
        PlantLibrary.setCustom(all)
        assertTrue(PlantLibrary.plants.any { it.name == "Turmeric" && PlantLibrary.matches(it, "curcuma") })
        val tomatoes = PlantLibrary.plants.filter { it.name.equals("tomato", true) }
        assertEquals(1, tomatoes.size)
        assertEquals(Target(6.2, 6.6), tomatoes.single().targets()["ph"])
        assertEquals(PlantLibrary.builtIn.size + 1, PlantLibrary.plants.size)
    }

    @Test
    fun explainsMistakes() {
        fun err(json: String): String = try {
            CustomPlants.parseAll(json); fail("should reject $json"); ""
        } catch (e: Exception) { e.message ?: "" }

        assertTrue(err("""{"category":"Herbs"}""").contains("name"))
        assertTrue(err("""{"name":"X","category":"Herbs","ph":[7,6],"temp":[1,2],"water":"WET","feed":"LIGHT","salt":"MODERATE"}""").contains("min is above max"))
        assertTrue(err("""{"name":"X","category":"Herbs","ph":[6,7],"temp":[1,2],"water":"SOGGY","feed":"LIGHT","salt":"MODERATE"}""").contains("VERY_DRY"))
        assertTrue(err("""{"name":"X","category":"Herbs","ph":[6,7],"temp":[1,2],"water":"WET","feed":"LIGHT","salt":"MODERATE","targets":{"nitrate":[1,2]}}""").contains("unknown reading"))
        assertTrue(err("not json").isNotEmpty())
    }
}
