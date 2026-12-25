package com.odiousapps.dirtcheck

import java.io.File

/** Loads the real library/plants.json for unit tests (they run in the app module folder). */
object TestLibrary {
    val file = File("../library/plants.json")
    init {
        PlantLibrary.loadBuiltIn(file.readText())
    }
    fun load() = Unit
}
