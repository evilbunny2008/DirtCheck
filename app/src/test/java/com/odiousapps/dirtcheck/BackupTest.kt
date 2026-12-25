package com.odiousapps.dirtcheck

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    init { TestLibrary.load() }


    private val plant = JSONObject("""{"name":"Ivy","category":"Ornamentals","ph":[6.0,7.5],"temp":[10,28],
        "water":"MODERATE","feed":"LIGHT","salt":"MODERATE","aliases":["hedera"]}""")

    private fun sample(): Backup.Contents {
        val profiles = Presets.defaultProfiles()
        profiles += PlantLibrary.plants.first { it.name == "Tomato" }.toProfile().apply { activeStage = 2 }
        return Backup.Contents(
            created = "2026-12-25T22:15:00+11:00",
            config = ProbeConfig().apply { baudRate = 9600; slaveAddress = 1 },
            profiles = profiles,
            activeProfile = profiles.size - 1,
            autoRefreshSeconds = 5,
            plants = JSONArray().put(plant),
        )
    }

    @Test
    fun roundTripKeepsEverything() {
        val original = sample()
        val back = Backup.parse(Backup.toJson(original).toString(2))
        assertEquals(9600, back.config.baudRate)
        assertEquals(original.config.channels.size, back.config.channels.size)
        assertEquals(original.profiles.map { it.toJson().toString() }, back.profiles.map { it.toJson().toString() })
        assertEquals(original.activeProfile, back.activeProfile)
        assertEquals(5, back.autoRefreshSeconds)
        assertEquals(1, back.plantCount)
        assertEquals("Ivy", back.plants.getJSONObject(0).getString("name"))
        val tomato = back.profiles.last()
        assertTrue(tomato.hasStages)
        assertEquals(2, tomato.activeStage)
    }

    @Test
    fun rejectsOtherFiles() {
        assertThrows(Backup.InvalidBackup::class.java) { Backup.parse("not json") }
        assertThrows(Backup.InvalidBackup::class.java) { Backup.parse("""{"name":"Ivy"}""") }
        val newer = Backup.toJson(sample()).put("format", Backup.FORMAT + 1)
        assertThrows(Backup.InvalidBackup::class.java) { Backup.parse(newer.toString()) }
    }

    @Test
    fun rejectsDamagedBackupBeforeChangingAnything() {
        val noProfiles = Backup.toJson(sample()).put("profiles", JSONArray())
        assertThrows(Backup.InvalidBackup::class.java) { Backup.parse(noProfiles.toString()) }
        val badPlant = Backup.toJson(sample()).put("plants", JSONArray().put(JSONObject(plant.toString()).put("ph", JSONArray("[9,4]"))))
        val e = assertThrows(Backup.InvalidBackup::class.java) { Backup.parse(badPlant.toString()) }
        assertTrue(e.message!!.contains("Ivy"))
    }

    @Test
    fun activeProfileIsClamped() {
        val o = Backup.toJson(sample()).put("activeProfile", 99)
        val back = Backup.parse(o.toString())
        assertEquals(back.profiles.size - 1, back.activeProfile)
    }

    @Test
    fun plantsAlreadyInTheLibraryAreLeftOut() {
        val lib = org.json.JSONArray(TestLibrary.file.readText())
        val builtInIvy = (0 until lib.length()).map { lib.getJSONObject(it) }.first { it.getString("name") == "Ivy" }
        val changedIvy = JSONObject(builtInIvy.toString()).put("ph", JSONArray("[6.5, 7.0]"))
        val turmeric = JSONObject(plant.toString()).put("name", "Turmeric")
        val kept = CustomPlants.withoutBuiltIn(CustomPlants.parseAll(JSONArray().put(builtInIvy).put(changedIvy).put(turmeric).toString()))
        assertEquals(listOf("Ivy" to 6.5, "Turmeric" to 6.0), kept.map { it.second.name to it.second.ph.first })
    }
}
