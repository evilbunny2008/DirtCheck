package com.odiousapps.dirtcheck

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a device: checks the installed APK, which the unit tests can't see. */
@RunWith(AndroidJUnit4::class)
class PackedLibraryTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun packageNameIsRight() {
        assertEquals("com.odiousapps.dirtcheck", context.packageName)
    }

    /** library/plants.json was packed into the APK and every entry parses. Read-only. */
    @Test
    fun packedLibraryParses() {
        val json = context.assets.open("plants.json").use { it.readBytes().decodeToString() }
        assertTrue(CustomPlants.parseAll(json).isNotEmpty())
    }
}
