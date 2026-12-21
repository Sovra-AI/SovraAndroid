package ai.sovra.remote.protocol

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SkillHelpTest {
    private val skills = parseWorkspaceSkills(Json.parseToJsonElement("""
        {"skills":[
            {"name":"groups","title":"Groups","description":"Invite your family","argument_hint":"",
             "help":"Share notes in Sovra","examples":["/groups ", "/ask-group", 42, "", "/groups"],"desktop_action":true},
            {"name":"ask-group","title":"Ask my group","description":"Ask a question","argument_hint":""},
            {"name":"web-search","title":"Search the web","description":"Find information","argument_hint":"<question>","aliases":["search"]}
        ]}
    """))!!

    @Test fun discoveryNeverNeedsASlashOrAWorkingModel() {
        for (input in listOf("Group", " GROUPS ", "groujp", "/groups help", "help groups", "/help groups", "/help /groups",
            "can you see a group I creat", "Can you see the group I created?", "show my groups",
            "Can you see the group I just created called Family?", "gropS", "how do I join a group?",
            "what can I do with groups?", "List my Sovra groups", "which groups am I in?", "my groups", "help with groups")) {
            assertEquals(input, "groups", skillHelpName(input, skills))
        }
        assertEquals("groups", skillHelpName("groujp", emptyList()))
        assertEquals("web-search", skillHelpName("search", skills))
        assertEquals("web-search", skillHelpName("Search the web", skills))
        assertEquals("web-search", skillHelpName("/search help", skills))
        assertEquals("groups", matchSkills(skills, "groujp").first().name)
    }

    @Test fun ordinaryMessagesAndExplicitCommandsAreNotHelp() {
        for (input in listOf("/groups", "/ask-group", "group my emails", "send to my WhatsApp group",
            "help me search", "group chat on Telegram", "can you see my WhatsApp group?",
            "show my groups on Telegram", "can you see the group I created in Signal?", "/search groups", "my search", "web")) {
            assertNull(input, skillHelpName(input, skills))
        }
    }

    @Test fun anExampleCanOpenAnotherSkillOrLeaveAPlainDraft() {
        assertEquals(SkillDraft(skills[1], ""), skillDraft("/ask-group", skills))
        assertEquals(SkillDraft(skills[0], "invite"), skillDraft("/groups invite", skills))
        assertEquals(SkillDraft(skills[2], "tomorrow’s weather"), skillDraft("/search tomorrow’s weather", skills))
        assertEquals(SkillDraft(null, "Show my notes"), skillDraft("Show my notes", skills))
    }

    @Test fun unrelatedDisabledSkillsDoNotAppearAsActions() {
        val skill = skills.first().copy(examples = listOf("/groups invite", "/ask-group", "/disabled", "/search rain"))
        assertEquals(listOf("/groups", "/groups invite", "/search rain"), skill.availableExamples(skills - skills[1]))
    }

    @Test fun readsOptionalDetailsAndPreservesFullDrafts() {
        assertEquals("Share notes in Sovra", skills.first().help)
        assertTrue(skills.first().desktopAction)
        assertEquals(listOf("/groups", "/ask-group"), skills.first().examples)
        assertEquals("", skills.last().help)
        assertFalse(skills.last().desktopAction)
        assertTrue(skills.last().examples.isEmpty())
    }
}
