package ai.sovra.remote.data

import ai.sovra.remote.protocol.SavedDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Words for Knowledge that are not saved, as they lie on the phone. */
class KeptKnowledgeTest {
    private val tea = SavedDetail("tea", "Drinks tea without milk", 5, from = "From the chat “Dinner”")
    private val words: Writing = mapOf(
        NEW to UnsavedWords(text = "Likes jazz 🎷"),
        "tea" to UnsavedWords(tea, "Drinks tea\nwith lemon", Sent.Unsure, Standing.Changed),
    )

    @Test fun theyLieClosedUnderTheirComputer() {
        val prefs = MemoryPreferences()
        storage(prefs).saveKnowledge("aa", words)
        assertFalse(prefs.all.values.any { "jazz" in it.toString() })
        assertEquals(words, storage(prefs).loadKnowledge("aa"))
        assertTrue(storage(prefs).loadKnowledge("bb").isEmpty())
        storage(prefs).saveKnowledge("aa", emptyMap())
        assertTrue(prefs.all.isEmpty())
    }

    @Test fun aPairingLinkIsNeverWrittenDownAndCostsTheOtherWordsNothing() {
        val prefs = MemoryPreferences()
        val phone = storage(prefs)
        val linked = words + (NEW to UnsavedWords(text = "Join with SOVRA://remote-control?ticket=abc"))
        phone.saveKnowledge("aa", linked)
        assertEquals("while the app is open", linked, phone.loadKnowledge("aa"))
        assertEquals(words - NEW, storage(prefs).loadKnowledge("aa"))
        phone.saveKnowledge("aa", linked - "tea")
        assertTrue("nor does what was there before come back", prefs.all.isEmpty())
    }

    @Test fun rubbishIsDroppedAndAKeystoreThatFailsLosesNothing() {
        val prefs = MemoryPreferences()
        storage(prefs).saveKnowledge("aa", words)
        assertTrue("not now", storage(prefs, Broken).loadKnowledge("aa").isEmpty())
        assertEquals("but the next time", words, storage(prefs).loadKnowledge("aa"))
        val shut = storage(MemoryPreferences(), Broken)
        shut.saveKnowledge("aa", words)
        assertEquals(words, shut.loadKnowledge("aa"))
        prefs.edit().putString(prefs.all.keys.single(), "rubbish").commit()
        assertTrue(storage(prefs).loadKnowledge("aa").isEmpty())
        assertTrue(prefs.all.isEmpty())
    }
}
