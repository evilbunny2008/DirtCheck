package com.odiousapps.dirtcheck

import android.app.Application
import android.util.Log

class DirtCheckApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Before any screen or the adb receiver runs. The file is checked by the unit tests at
        // build time, so a failure here means a broken build rather than bad user data.
        try {
            PlantLibrary.loadBuiltIn(assets.open("plants.json").use { it.readBytes().decodeToString() })
            LibrarySync.load(this)
        } catch (e: Exception) {
            Log.e("DirtCheck", "Couldn't load the built-in plant library", e)
        }
    }
}
