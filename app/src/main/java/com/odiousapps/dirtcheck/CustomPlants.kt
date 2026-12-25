package com.odiousapps.dirtcheck

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Your own additions to the plant library, kept in plants.json in the app's external files
 * folder so they can be managed over adb without reinstalling:
 *
 *   /sdcard/Android/data/com.odiousapps.dirtcheck/files/plants.json
 *
 * Each entry looks like this (only name, category, ph, temp, water, feed and salt are required):
 *
 * {
 *   "name": "Turmeric",
 *   "category": "Herbs",
 *   "ph": [5.5, 6.5],
 *   "temp": [22, 32],
 *   "water": "MOIST",          VERY_DRY, DRY, MODERATE, MOIST, WET
 *   "feed": "HEAVY",           LOW_P, LIGHT, MEDIUM, HEAVY
 *   "salt": "SENSITIVE",       SENSITIVE, MODERATE, TOLERANT
 *   "note": "Care tip shown in the preview",
 *   "stages": "ROOT",          FRUITING, BULB, ROOT (leave out for one set all season)
 *   "germ": [22, 30],          germination soil temperature, if different
 *   "dryOff": true,            soil should dry off before harvest
 *   "aliases": ["curcuma"],    other names to search by
 *   "targets": { "ec": [400, 1500], "salinity": [null, 300] }   exact ranges that override the class
 * }
 *
 * Built-in plants in library/plants.json give every range in "targets" (all but ph and
 * temperature, which have their own fields), so their classes only label them.
 */
object CustomPlants {

    class InvalidPlant(message: String) : Exception(message)

    private val READINGS = setOf("moisture", "temperature", "ec", "ph", "n", "p", "k", "salinity", "tds")

    fun file(context: Context): File = File(context.getExternalFilesDir(null) ?: context.filesDir, "plants.json")

    /** Loads plants.json into the library. A broken file is reported, never fatal. */
    fun load(context: Context): String? {
        val f = file(context)
        if (!f.exists()) {
            PlantLibrary.setCustom(emptyList())
            return null
        }
        return try {
            // An entry identical to a built-in plant (say, one later added to library/plants.json)
            // just shows as the built-in plant.
            PlantLibrary.setCustom(withoutBuiltIn(parseAll(f.readText())).map { it.second })
            null
        } catch (e: Exception) {
            PlantLibrary.setCustom(emptyList())
            "Couldn't read your plants.json: ${e.message}"
        }
    }

    /** Adds or replaces plants (an object or an array of objects). Returns the names saved. */
    fun add(context: Context, json: String): List<String> {
        val incoming = parseAll(json)   // throws with a clear message if anything is wrong
        val f = file(context)
        val existing = if (f.exists()) parseAll(f.readText()).associate { it.second.name.lowercase() to it.first }.toMutableMap()
        else mutableMapOf()
        for ((raw, plant) in incoming) {
            // Identical to the built-in entry: nothing to keep, and it drops an older copy.
            if (PlantLibrary.isSameAsBuiltIn(plant)) existing.remove(plant.name.lowercase())
            else existing[plant.name.lowercase()] = raw
        }
        write(f, existing.values)
        load(context)
        AutoBackup.changed(context)
        return incoming.map { it.second.name }
    }

    /** Removes one of your plants by name. Returns false if there was no such plant. */
    fun remove(context: Context, name: String): Boolean {
        val f = file(context)
        if (!f.exists()) return false
        val all = parseAll(f.readText())
        val kept = all.filter { !it.second.name.equals(name.trim(), ignoreCase = true) }
        if (kept.size == all.size) return false
        write(f, kept.map { it.first })
        load(context)
        AutoBackup.changed(context)
        return true
    }

    fun list(context: Context): List<String> {
        val f = file(context)
        return if (f.exists()) parseAll(f.readText()).map { it.second.name } else emptyList()
    }

    /** Drops entries that are exactly the same as a built-in plant. */
    fun withoutBuiltIn(entries: List<Pair<JSONObject, PlantLibrary.Plant>>) =
        entries.filter { !PlantLibrary.isSameAsBuiltIn(it.second) }

    /** Your plants for a backup: only those that aren't already in the built-in library.
     *  A broken plants.json throws rather than being backed up as empty. */
    fun forBackup(context: Context): JSONArray {
        val f = file(context)
        return JSONArray().apply { if (f.exists()) withoutBuiltIn(parseAll(f.readText())).forEach { put(it.first) } }
    }

    /** Replaces all your plants, for a restore. Checks every entry first. */
    fun replaceAll(context: Context, plants: JSONArray) {
        val parsed = withoutBuiltIn(parseAll(plants.toString()))
        val f = file(context)
        if (parsed.isEmpty()) f.delete() else write(f, parsed.map { it.first })
        load(context)
        AutoBackup.changed(context)
    }

    private fun write(f: File, entries: Collection<JSONObject>) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(JSONArray().apply { entries.forEach { put(it) } }.toString(2))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    /** Parses an object or array; returns each entry's JSON with its plant. */
    fun parseAll(json: String): List<Pair<JSONObject, PlantLibrary.Plant>> {
        val text = json.trim()
        if (text.isEmpty()) return emptyList()
        val objects = when {
            text.startsWith("[") -> JSONArray(text).let { a -> List(a.length()) { a.getJSONObject(it) } }
            text.startsWith("{") -> listOf(JSONObject(text))
            else -> throw InvalidPlant("Expected a JSON object { } or array [ ]")
        }
        return objects.map { it to parse(it) }
    }

    fun parse(o: JSONObject): PlantLibrary.Plant {
        val name = o.optString("name").trim().ifEmpty { throw InvalidPlant("Missing \"name\"") }
        fun bad(msg: String): Nothing = throw InvalidPlant("$name: $msg")

        fun range(key: String, required: Boolean): Pair<Double, Double>? {
            if (!o.has(key) || o.isNull(key)) return if (required) bad("missing \"$key\" (e.g. [6.0, 7.0])") else null
            val a = o.optJSONArray(key) ?: bad("\"$key\" must be [min, max]")
            if (a.length() != 2) bad("\"$key\" must be [min, max]")
            val lo = a.optDouble(0, Double.NaN); val hi = a.optDouble(1, Double.NaN)
            if (lo.isNaN() || hi.isNaN()) bad("\"$key\" must be two numbers")
            if (lo > hi) bad("\"$key\" min is above max")
            return lo to hi
        }
        fun <E : Enum<E>> choice(key: String, values: List<E>, required: Boolean): E? {
            val v = o.optString(key).trim()
            if (v.isEmpty()) return if (required) bad("missing \"$key\" (one of ${values.joinToString { it.name }})") else null
            return values.firstOrNull { it.name.equals(v, ignoreCase = true) }
                ?: bad("\"$key\" must be one of ${values.joinToString { it.name }}")
        }

        val category = o.optString("category").trim().ifEmpty { bad("missing \"category\" (e.g. ${PlantLibrary.categories.joinToString()})") }
        val ph = range("ph", true)!!
        if (ph.first < 3 || ph.second > 10) bad("\"ph\" looks wrong (expected roughly 3–10)")
        val temp = range("temp", true)!!

        val overrides = mutableMapOf<String, Target>()
        o.optJSONObject("targets")?.let { t ->
            t.keys().forEach { k ->
                if (k !in READINGS) bad("unknown reading \"$k\" in targets (use ${READINGS.joinToString()})")
                val a = t.optJSONArray(k) ?: bad("targets.$k must be [min, max]; use null for no limit")
                if (a.length() != 2) bad("targets.$k must be [min, max]")
                val lo = if (a.isNull(0)) null else a.optDouble(0, Double.NaN).also { if (it.isNaN()) bad("targets.$k min isn't a number") }
                val hi = if (a.isNull(1)) null else a.optDouble(1, Double.NaN).also { if (it.isNaN()) bad("targets.$k max isn't a number") }
                if (lo != null && hi != null && lo > hi) bad("targets.$k min is above max")
                overrides[k] = Target(lo, hi)
            }
        }

        val aliases = o.optJSONArray("aliases")?.let { a -> List(a.length()) { a.optString(it).trim() }.filter { it.isNotEmpty() } } ?: emptyList()

        return PlantLibrary.Plant(
            name = name,
            category = category,
            ph = ph,
            temp = temp,
            water = choice("water", PlantLibrary.Water.entries, true)!!,
            feed = choice("feed", PlantLibrary.Feed.entries, true)!!,
            salt = choice("salt", PlantLibrary.Salt.entries, true)!!,
            note = o.optString("note").trim(),
            stages = choice("stages", PlantLibrary.Stages.entries, false),
            germ = range("germ", false),
            dryOff = o.optBoolean("dryOff", false),
            aliases = aliases,
            overrides = overrides,
            custom = true,
        )
    }
}
