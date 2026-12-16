package app.bobbee.music.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Records the baseline profile: ./gradlew :app:generateBaselineProfile, with a device that has some music. */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test fun generate() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        grantAccess()
        pressHome()
        startActivityAndWait()
        pastWelcome()
        mainJourneys()
    }
}
