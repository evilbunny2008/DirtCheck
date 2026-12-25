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
 */
class PlantAdbReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val result = runCatching {
            when (intent.action) {
                ACTION_ADD -> {
                    val json = intent.getStringExtra("json")
                        ?: intent.getStringExtra("json64")?.let { String(Base64.decode(it, Base64.DEFAULT), Charsets.UTF_8) }
                        ?: error("Give the plant as --es json '{...}' or --es json64 <base64>")
                    val names = CustomPlants.add(context, json)
                    val replaced = names.filter { n -> PlantLibrary.builtIn.any { it.name.equals(n, true) } }
                    "OK: saved ${names.joinToString()}" +
                        if (replaced.isEmpty()) "" else " (replaces the built-in ${replaced.joinToString()})"
                }
                ACTION_REMOVE -> {
                    val name = intent.getStringExtra("name") ?: error("Give --es name \"Plant name\"")
                    if (CustomPlants.remove(context, name)) "OK: removed $name"
                    else error("\"$name\" isn't one of your added plants (built-in plants can't be removed)")
                }
                ACTION_LIST -> {
                    val names = CustomPlants.list(context)
                    if (names.isEmpty()) "OK: no added plants yet" else "OK: ${names.size} added: ${names.joinToString()}"
                }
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
    }
}
