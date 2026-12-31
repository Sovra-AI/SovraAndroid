package ai.sovra.remote.ui

import ai.sovra.remote.protocol.FakeDesktop
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** What is written in the message box, without its hint. */
private fun holds(words: String) = SemanticsMatcher("holds “$words”") {
    SemanticsActions.SetText in it.config && it.config.getOrNull(SemanticsProperties.EditableText)?.text == words
}

/** What was typed in Chat and not sent, when Android closes the app to make room and the person comes back to it. */
class ChatWordsTest {
    @get:Rule val compose = createComposeRule()

    private val desktop = FakeDesktop().apply {
        chatSession = "garden"
        element("composer", "Message Sovra", "MultilineTextInput", 700.0)
    }
    private val chat by lazy { CodeHost(compose, desktop).also { it.showApp(Tab.Chat) } }

    @After
    fun forget() = chat.close()

    private fun opens(session: String) {
        desktop.chatSession = session
        desktop.revision += 1
    }

    @Test
    fun aMessageIsThereAfterAndroidClosedTheApp() {
        chat.write(hasSetTextAction(), "Plan the garden")
        chat.startsAfresh()
        chat.wait(holds("Plan the garden"))
        assertEquals("nothing was sent or typed at the computer", emptyList<Any>(), desktop.delivered)
    }

    @Test
    fun itStaysWithItsChatWhenAnotherOneIsOpenByThen() {
        chat.write(hasSetTextAction(), "Plan the garden")
        opens("kitchen")
        chat.startsAfresh()
        chat.wait(holds(""))
        opens("garden")
        chat.look()
        chat.wait(holds("Plan the garden"))
    }

    /** Settings has the whole window, so no page with a message box is there when Android closes the app. */
    @Test
    fun aMessageIsThereAfterAndroidClosedTheAppInSettings() {
        chat.write(hasSetTextAction(), "Plan the garden")
        chat.elsewhere = true
        chat.waitGone(hasSetTextAction())
        chat.startsAfresh()
        chat.elsewhere = false
        chat.wait(holds("Plan the garden"))
    }

    /** Android takes only the page away. The app still runs, and a message on its way arrives. */
    @Test
    fun aMessageThatWentOutMeanwhileDoesNotComeBack() {
        chat.write(hasSetTextAction(), "Plan the garden")
        chat.isMadeAnew(ended = false) { chat.store.drafts.clear() }
        chat.wait(holds(""))
        chat.write(hasSetTextAction(), "Water it")
        chat.isMadeAnew(ended = false)
        chat.wait(holds("Water it"))
    }

    @Test
    fun whatWasTakenOutAgainDoesNotComeBack() {
        chat.write(hasSetTextAction(), "Plan the garden")
        chat.write(hasSetTextAction(), "")
        chat.startsAfresh()
        chat.wait(holds(""))
    }
}
