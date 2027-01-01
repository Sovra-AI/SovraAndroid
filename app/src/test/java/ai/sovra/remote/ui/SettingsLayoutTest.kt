package ai.sovra.remote.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLayoutTest {
    @Test
    fun searchUnderstandsEverydayTermsAndComputerNames() {
        assertEquals(setOf(SettingsGroup.Appearance), matchingSettings("  dark   THEME  "))
        assertEquals(setOf(SettingsGroup.Computers), matchingSettings("Work Mac", listOf("Work Mac")))
        assertEquals(setOf(SettingsGroup.Notifications), matchingSettings("alerts"))
        assertEquals(setOf(SettingsGroup.Help), matchingSettings("tour"))
        assertTrue(matchingSettings("alerts", notifications = false).isEmpty())
        assertTrue(matchingSettings("does not exist").isEmpty())
    }

    @Test
    fun advancedMatchesDoNotDependOnDisclosureState() {
        for (term in listOf("Wi-Fi", "Wi‑Fi", "wifi", "wi fi", "local", "mobile data")) {
            assertEquals(setOf(SettingsGroup.WiFi), matchingSettings(term))
        }
        assertEquals(setOf(SettingsGroup.Developer), matchingSettings("developer"))
        assertEquals(setOf(SettingsGroup.Developer), matchingSettings("diagnostics log"))
        assertEquals(setOf(SettingsGroup.Relay), matchingSettings("encrypted relay"))
        assertEquals(setOf(SettingsGroup.WiFi, SettingsGroup.Relay), matchingSettings("network"))
        assertEquals(setOf(SettingsGroup.Keys), matchingSettings("phone key"))
        assertEquals(setOf(SettingsGroup.WiFi, SettingsGroup.Developer, SettingsGroup.Relay, SettingsGroup.Keys), matchingSettings("advanced"))
        assertEquals(SettingsGroup.entries.toSet(), matchingSettings("  "))
    }

    @Test
    fun searchScrollsInShortWindowsAndWithLargeText() {
        assertTrue(pinSettingsSearch(640.dp, 1f))
        assertFalse(pinSettingsSearch(256.dp, 1f))
        assertFalse(pinSettingsSearch(480.dp, 2f))
    }

    @Test
    fun disconnectingSaysWhichUnsavedWordsItDeletes() {
        fun says(knowledge: Boolean, meeting: Boolean) = disconnectWarning("Studio", knowledge, meeting)
        assertFalse("not saved" in disconnectWarning("Studio"))
        assertTrue("You wrote words for Knowledge here that are not saved yet. They are deleted from this phone." in says(knowledge = true, meeting = false))
        assertTrue("You wrote meeting notes here" in says(knowledge = false, meeting = true))
        assertTrue("You wrote words for Knowledge and meeting notes here" in says(knowledge = true, meeting = true))
        // What is on the computer stays, whatever this phone still had.
        assertTrue("Nothing on the computer is deleted" in says(knowledge = true, meeting = true))
    }

    @Test
    fun settingsFitOnTheLargerSideOfAnOffCentreFold() {
        assertEquals(0.dp to 312.dp, settingsInsets(744.dp, 432.dp, 456.dp))
        assertEquals(336.dp to 0.dp, settingsInsets(744.dp, 312.dp, 336.dp))
        assertEquals(0.dp to 512.dp, settingsInsets(1024.dp, 512.dp, 512.dp))
        assertEquals(0.dp to 0.dp, settingsInsets(320.dp, null, null))
    }
}
