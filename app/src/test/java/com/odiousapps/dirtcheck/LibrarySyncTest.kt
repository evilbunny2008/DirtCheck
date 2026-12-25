package com.odiousapps.dirtcheck

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySyncTest {
    init { TestLibrary.load() }

    @After
    fun reset() {
        PlantLibrary.setSynced(emptyList(), emptyList())
        PlantLibrary.setCustom(emptyList())
    }

    private fun library(): MutableList<JSONObject> {
        val a = JSONArray(TestLibrary.file.readText())
        return MutableList(a.length()) { a.getJSONObject(it) }
    }

    private fun parse(list: List<JSONObject>) = CustomPlants.parseAll(JSONArray(list).toString())

    @Test
    fun unchangedLibraryHasNoDifferences() {
        val diff = LibrarySync.diff(PlantLibrary.bundled, parse(library()))
        assertTrue(diff.isEmpty)
    }

    @Test
    fun findsChangedNewAndRemovedPlants() {
        val lib = library()
        lib.first { it.getString("name") == "Tomato" }.put("ph", JSONArray("[6.2, 6.8]"))
        lib.removeAll { it.getString("name") == "Ivy" }
        lib += JSONObject("""{"name":"Turmeric","category":"Herbs","ph":[5.5,6.5],"temp":[22,32],
            "water":"MOIST","feed":"HEAVY","salt":"SENSITIVE","stages":"ROOT"}""")

        val diff = LibrarySync.diff(PlantLibrary.bundled, parse(lib))
        assertEquals(listOf("Tomato"), diff.changed.map { it.second.name })
        assertEquals(listOf("Turmeric"), diff.added.map { it.second.name })
        assertEquals(listOf("Ivy"), diff.removed)

        // Applied, the built-in library is exactly the synced file.
        PlantLibrary.setSynced(diff.plants.map { it.second }, diff.removed)
        assertEquals(lib.map { it.getString("name") }.sorted(), PlantLibrary.builtIn.map { it.name }.sorted())
        assertEquals(6.2, PlantLibrary.builtIn.first { it.name == "Tomato" }.ph.first, 1e-9)
        assertFalse(PlantLibrary.plants.any { it.name == "Ivy" })
        assertTrue(PlantLibrary.plants.first { it.name == "Turmeric" }.let { !it.custom && it.stages != null })
        // Synced plants count as built in, so an identical plant of your own adds nothing.
        assertTrue(PlantLibrary.isSameAsBuiltIn(diff.added.first().second))
        // The packed library itself is untouched.
        assertEquals(6.0, PlantLibrary.bundled.first { it.name == "Tomato" }.ph.first, 1e-9)
    }

    @Test
    fun rejectsDuplicateNames() {
        val lib = library()
        lib += JSONObject(lib.first().toString())
        assertThrows(CustomPlants.InvalidPlant::class.java) { LibrarySync.diff(PlantLibrary.bundled, parse(lib)) }
    }

    @Test
    fun fingerprintFollowsTheFile() {
        val text = TestLibrary.file.readText()
        assertEquals(PlantLibrary.bundledFingerprint, LibrarySync.fingerprint(text))
        assertTrue(LibrarySync.fingerprint(text) != LibrarySync.fingerprint(text + " "))
    }
}
