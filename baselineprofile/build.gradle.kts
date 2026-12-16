// Records Bobbee's baseline profile and measures its startup, on a connected device or emulator. Test-only: none of
// this ships in the app.
//   ./gradlew :app:generateBaselineProfile                 (writes app/src/release/generated/baselineProfiles/)
//   ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.bobbee.music.baselineprofile.StartupBenchmark
plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "app.bobbee.music.baselineprofile"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Emulators give rough numbers, but they're fine for recording the profile and comparing runs.
        testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"] = "EMULATOR"
    }

    targetProjectPath = ":app"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

baselineProfile {
    useConnectedDevices = true
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.uiautomator)
    implementation(libs.benchmark.macro.junit4)
}

// Connected tests install over the app and uninstall it afterwards, which would erase a real phone's listens. They, and
// uninstall tasks, only ever run on one emulator, picked by name: ANDROID_SERIAL=emulator-5554 ./gradlew …
tasks.matching { it.name.startsWith("connected") || it.name.startsWith("uninstall") }.configureEach {
    doFirst {
        check(System.getenv("ANDROID_SERIAL").orEmpty().matches(Regex("emulator-\\d+"))) { "Set ANDROID_SERIAL to one emulator first: this can uninstall Bobbee." }
    }
}
