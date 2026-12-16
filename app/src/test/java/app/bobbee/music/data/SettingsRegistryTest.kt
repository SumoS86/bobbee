package app.bobbee.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class SettingsRegistryTest {
    private val properties = Settings::class.java.declaredFields
        .filter { !Modifier.isStatic(it.modifiers) && !it.isSynthetic }
        .map { it.name }
        .toSet()

    /** A new setting can't be forgotten: every Settings property has a home in the registry, or is listed as having none. */
    @Test fun everyPropertyHasAHome() {
        val covered = SettingsRegistry.entries.flatMap { it.keys }.toSet() + SettingsRegistry.notInSettings
        assertEquals("Settings properties missing from SettingsRegistry", emptySet<String>(), properties - covered)
    }

    @Test fun everyKeyIsARealProperty() {
        val keys = SettingsRegistry.entries.flatMap { it.keys }.toSet() + SettingsRegistry.notInSettings
        assertEquals("Registry keys that aren't Settings properties", emptySet<String>(), keys - properties)
    }

    /** One home per setting. */
    @Test fun eachPropertyHasOneHome() {
        val keys = SettingsRegistry.entries.flatMap { it.keys }
        assertEquals(keys.toSet().size, keys.size)
        val ids = SettingsRegistry.entries.map { it.id }
        assertEquals(ids.toSet().size, ids.size)
    }

    @Test fun fileWritingSettingsStayOutOfBackups() {
        assertTrue("vibesInFiles" in SettingsRegistry.notInBackup)
        assertTrue("lastBackupAt" in SettingsRegistry.notInBackup)
        assertFalse("themeMode" in SettingsRegistry.notInBackup)
    }

    @Test fun changedComparesWithTheDefaults() {
        val theme = SettingsRegistry.byId("theme")!!
        assertFalse(SettingsRegistry.changed(theme, Settings()))
        assertTrue(SettingsRegistry.changed(theme, Settings(themeMode = ThemeMode.Dark)))
        val names = SettingsRegistry.byId("names")!!
        assertTrue(SettingsRegistry.changed(names, Settings(genreExceptions = listOf("Drum & Bass"))))
        // Actions never count as changed.
        assertFalse(SettingsRegistry.changed(SettingsRegistry.byId("backup")!!, Settings(replayGain = ReplayGainMode.Track)))
    }

    @Test fun searchFindsBySynonym() {
        val volume = SettingsRegistry.search("volume").map { it.id }
        assertTrue("volume should find ReplayGain: $volume", "replaygain" in volume)
        assertEquals("crossfade", SettingsRegistry.search("crossfade").first().id)
        assertTrue(SettingsRegistry.search("crossfade").any { it.id == "between-songs" })
        assertTrue(SettingsRegistry.search("normalisation").any { it.id == "replaygain" })
        assertEquals("theme", SettingsRegistry.search("dark mode").first().id)
        assertTrue(SettingsRegistry.search("oled").any { it.id == "pure-black" })
        // Diacritics and case don't matter, as in track search.
        assertTrue(SettingsRegistry.search("RÉPLAYGAIN").any { it.id == "replaygain" })
        assertTrue(SettingsRegistry.search("zzzz").isEmpty())
    }

    @Test fun unavailableSettingsSayWhy() {
        val fileAccess = SettingsRegistry.byId("file-access")!!
        assertNotNull(fileAccess.unavailable(Availability(sdk = 29)))
        assertEquals(null, fileAccess.unavailable(Availability(sdk = 34)))
        val precise = SettingsRegistry.byId("precise-eq")!!
        assertEquals("Not supported on this phone", precise.unavailable(Availability(sdk = 34, preciseEq = false)))
    }

    @Test fun trailsNameEachLevel() {
        assertEquals("Library › Artist and genre names", SettingsPage.Names.trail(null))
        assertEquals("Playback › Transitions", SettingsPage.Playback.trail("Transitions"))
        assertEquals("Player › Sound", SettingsPage.Sound.trail(null))
    }
}
