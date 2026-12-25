plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.odiousapps.dirtcheck"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.odiousapps.dirtcheck"
        minSdk = 29
        targetSdk = 37
        versionCode = 3
        versionName = "0.0.3"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                // Optimise the whole app as one unit. Limiting R8 to androidx/kotlin/kotlinx with
                // packageScope moved part of Kotlin's CollectionsKt facade to another package while
                // its package-private parent stayed behind, so 0.0.2 crashed on every start
                // (IllegalAccessError in ProcessLifecycleInitializer).
                enable = true
            }
        }
    }
    // The plant library is kept as a plain JSON file at the top of the repo (library/plants.json)
    // and packed into the app as an asset, so it works offline.
    sourceSets {
        getByName("main") {
            assets.directories.add(rootProject.file("library").path)
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.usb.serial)
    implementation(libs.androidx.documentfile)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)  // real org.json for JVM unit tests
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}

// The unit tests read ../library/plants.json directly, so tell Gradle: otherwise a change to the
// library alone leaves the tests "up to date" and they don't run again.
tasks.withType<Test>().configureEach {
    inputs.dir(rootProject.file("library")).withPathSensitivity(PathSensitivity.RELATIVE)
}
