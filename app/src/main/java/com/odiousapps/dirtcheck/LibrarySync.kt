package com.odiousapps.dirtcheck

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Updates the built-in library between app versions. `tools/plants.sh sync` copies the repo's
 * library/plants.json to the phone; this compares it with the library packed into the app and
 * keeps only the differences (new, changed and removed plants) in library-sync.json.
 *
 * The differences are tied to a fingerprint of the packed library. When a new version of the
 * app with a different library is installed, they're dropped: that version was built from the
 * repo, so it already has them, and an old sync can never win over a newer fix.
 *
 * Plants you add one at a time over adb (see [CustomPlants]) are separate and stay as they are.
 */
object LibrarySync {

    /** Where plants.sh puts the incoming file (the app's external files folder). */
    const val INCOMING = "library-incoming.json"
    private const val FILE = "library-sync.json"
    private const val TAG = "DirtCheck"

    class Diff(
        val changed: List<Pair<JSONObject, PlantLibrary.Plant>>,
        val added: List<Pair<JSONObject, PlantLibrary.Plant>>,
        val removed: List<String>,
    ) {
        val isEmpty get() = changed.isEmpty() && added.isEmpty() && removed.isEmpty()
        val plants get() = changed + added

        fun describe(): String {
            fun part(label: String, names: List<String>) =
                if (names.isEmpty()) null
                else "$label ${names.size} (" + names.take(8).joinToString() + (if (names.size > 8) ", …" else "") + ")"
            return listOfNotNull(
                part("changed", changed.map { it.second.name }),
                part("new", added.map { it.second.name }),
                part("removed", removed),
            ).joinToString(", ")
        }
    }

    fun fingerprint(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    /** What differs between the packed library and an incoming copy of library/plants.json. */
    fun diff(bundled: List<PlantLibrary.Plant>, incoming: List<Pair<JSONObject, PlantLibrary.Plant>>): Diff {
        val dupes = incoming.groupBy { it.second.name.lowercase() }.filter { it.value.size > 1 }.keys
        if (dupes.isNotEmpty()) throw CustomPlants.InvalidPlant("Duplicate names: ${dupes.joinToString()}")
        val byName = bundled.associateBy { it.name.lowercase() }
        val changed = mutableListOf<Pair<JSONObject, PlantLibrary.Plant>>()
        val added = mutableListOf<Pair<JSONObject, PlantLibrary.Plant>>()
        for (entry in incoming) {
            val old = byName[entry.second.name.lowercase()]
            when {
                old == null -> added += entry
                old != entry.second.copy(custom = false) -> changed += entry
            }
        }
        val incomingNames = incoming.map { it.second.name.lowercase() }.toSet()
        val removed = bundled.filter { it.name.lowercase() !in incomingNames }.map { it.name }
        return Diff(changed, added, removed)
    }

    private fun file(context: Context) = File(context.filesDir, FILE)
    fun incomingFile(context: Context) = File(context.getExternalFilesDir(null) ?: context.filesDir, INCOMING)

    /** Applies saved differences at startup, or drops them if they were made against a
     *  different build's library. Call after [PlantLibrary.loadBuiltIn]. */
    fun load(context: Context) {
        val f = file(context)
        if (!f.exists()) return
        try {
            val o = JSONObject(f.readText())
            if (o.optString("base") != PlantLibrary.bundledFingerprint) {
                Log.i(TAG, "This version has a different built-in library; dropping the old library sync")
                f.delete()
                return
            }
            val plants = CustomPlants.parseAll(o.getJSONArray("plants").toString()).map { it.second }
            val removed = o.getJSONArray("removed").let { a -> List(a.length()) { a.getString(it) } }
            PlantLibrary.setSynced(plants, removed)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read the library sync; dropping it", e)
            f.delete()
        }
    }

    /** Takes the file plants.sh pushed, checks every entry, and keeps the differences.
     *  Returns a message for adb. */
    fun syncIncoming(context: Context): String {
        val incoming = incomingFile(context)
        if (!incoming.exists()) error("No library file was sent (expected ${incoming.path})")
        val text = try { incoming.readText() } finally { incoming.delete() }
        val entries = try {
            CustomPlants.parseAll(text)
        } catch (e: Exception) {
            throw IllegalStateException("Library not synced, nothing changed: ${e.message}")
        }
        if (entries.isEmpty()) error("The library file is empty; nothing changed")
        val diff = diff(PlantLibrary.bundled, entries)
        val f = file(context)
        if (diff.isEmpty) {
            f.delete()
            PlantLibrary.setSynced(emptyList(), emptyList())
            CustomPlants.load(context)
            return "OK: the phone already has this library as built in (${entries.size} plants)"
        }
        val o = JSONObject()
            .put("base", PlantLibrary.bundledFingerprint)
            .put("plants", JSONArray().apply { diff.plants.forEach { put(it.first) } })
            .put("removed", JSONArray(diff.removed))
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(o.toString(2))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        PlantLibrary.setSynced(diff.plants.map { it.second }, diff.removed)
        CustomPlants.load(context)   // your own plants that now match the library drop out
        return "OK: synced ${entries.size} plants: ${diff.describe()}"
    }

    /** Drops synced changes, back to the library this version was built with. */
    fun reset(context: Context): String {
        val had = file(context).delete()
        PlantLibrary.setSynced(emptyList(), emptyList())
        CustomPlants.load(context)
        return if (had) "OK: back to the built-in library (${PlantLibrary.bundled.size} plants)"
        else "OK: nothing synced; the built-in library is in use"
    }

    fun status(context: Context): String {
        val f = file(context)
        if (!f.exists()) return "library as built (${PlantLibrary.bundled.size} plants)"
        return runCatching {
            val o = JSONObject(f.readText())
            "library synced over adb: ${PlantLibrary.builtIn.size} plants, " +
                "${o.getJSONArray("plants").length()} new or changed, ${o.getJSONArray("removed").length()} removed"
        }.getOrDefault("library sync file unreadable")
    }
}
