package com.odiousapps.dirtcheck

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64

/**
 * Manage your own library plants over adb, no reinstall needed. The manifest requires the
 * sender to hold android.permission.DUMP, which adb's shell has and ordinary apps don't.
 * See tools/plants.sh. The outcome comes back in the broadcast result, which adb prints:
 *
 *   adb shell am broadcast -n com.odiousapps.dirtcheck/.PlantAdbReceiver \
 *       -a com.odiousapps.dirtcheck.PLANT_ADD --es json64 <base64 of the JSON>
 *   ... -a com.odiousapps.dirtcheck.PLANT_REMOVE --es name "Turmeric"
 *   ... -a com.odiousapps.dirtcheck.PLANT_LIST
 *   ... -a com.odiousapps.dirtcheck.LIBRARY_SYNC     (after pushing library-incoming.json)
 *   ... -a com.odiousapps.dirtcheck.LIBRARY_SYNC --ez reset true
 */
class PlantAdbReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val result = runCatching {
            when (intent.action) {
                ACTION_ADD -> {
                    val json = intent.getStringExtra("json")
                        ?: intent.getStringExtra("json64")?.let { String(Base64.decode(it, Base64.DEFAULT), Charsets.UTF_8) }
                        ?: error("Give the plant as --es json '{...}' or --es json64 <base64>")
                    val plants = CustomPlants.parseAll(json).map { it.second }
                    CustomPlants.add(context, json)
                    val same = plants.filter { PlantLibrary.isSameAsBuiltIn(it) }.map { it.name }
                    val saved = plants.map { it.name } - same.toSet()
                    val replaced = saved.filter { n -> PlantLibrary.builtIn.any { it.name.equals(n, true) } }
                    listOfNotNull(
                        saved.takeIf { it.isNotEmpty() }?.let { "saved ${it.joinToString()}" },
                        replaced.takeIf { it.isNotEmpty() }?.let { "replaces the built-in ${it.joinToString()}" },
                        same.takeIf { it.isNotEmpty() }?.let { "${it.joinToString()} already built in exactly like that, nothing to save" },
                    ).joinToString("; ", prefix = "OK: ")
                }
                ACTION_REMOVE -> {
                    val name = intent.getStringExtra("name") ?: error("Give --es name \"Plant name\"")
                    if (CustomPlants.remove(context, name)) "OK: removed $name"
                    else error("\"$name\" isn't one of your added plants (built-in plants can't be removed)")
                }
                ACTION_LIST -> {
                    val names = CustomPlants.list(context)
                    (if (names.isEmpty()) "OK: no added plants yet" else "OK: ${names.size} added: ${names.joinToString()}") +
                        "; " + LibrarySync.status(context)
                }
                ACTION_SYNC ->
                    if (intent.getBooleanExtra("reset", false)) LibrarySync.reset(context)
                    else LibrarySync.syncIncoming(context)
                else -> error("Unknown action ${intent.action}")
            }
        }
        if (isOrderedBroadcast) {
            result.onSuccess { setResult(0, it, null) }
                .onFailure { setResult(1, "ERROR: ${it.message}", null) }
        }
    }

    companion object {
        const val ACTION_ADD = "com.odiousapps.dirtcheck.PLANT_ADD"
        const val ACTION_REMOVE = "com.odiousapps.dirtcheck.PLANT_REMOVE"
        const val ACTION_LIST = "com.odiousapps.dirtcheck.PLANT_LIST"
        const val ACTION_SYNC = "com.odiousapps.dirtcheck.LIBRARY_SYNC"
    }
}
