package ai.sovra.remote.protocol

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SkillHelpTest {
    private val skills = parseWorkspaceSkills(Json.parseToJsonElement("""
        {"skills":[
            {"name":"groups","title":"Groups","description":"Invite your family","argument_hint":"",
             "help":"Share notes in Sovra",
             "highlights":["End-to-end encrypted across your computers", "", "  ", 42, "End-to-end encrypted across your computers", "WhatsApp and Telegram stay separate"],
             "examples":["/groups ", "/ask-group", 42, "", "/groups"],"desktop_action":true,
             "capabilities":[
                 {"label":"Open Groups","detail":"Main page","draft":"/groups"},
                 {"label":"Invite someone","detail":"Create an invite code","draft":"/groups invite"},
                 {"label":"Ask the group","detail":"Ask every member’s helper","draft":"/ask-group"},
                 {"label":"Disabled target","detail":"Hidden","draft":"/disabled"},
                 {"label":"Missing draft"}
             ]},
            {"name":"ask-group","title":"Ask my group","description":"Ask a question","argument_hint":"<question>"},
            {"name":"web-search","title":"Search the web","description":"Find information","argument_hint":"<question>",
             "aliases":["search"],"placeholder":"   ",
             "examples":["/web-search What changed in Kotlin 2.4?"]},
            {"name":"browse-the-web","title":"Browse the web","description":"Open websites","argument_hint":"<url>",
             "help":"Opens live pages in your real Chrome browser.",
             "highlights":["Uses your existing signed-in tabs","Stops before buying or sending anything"],
             "placeholder":"e.g. Check opening hours and ticket prices on kew.org",
             "examples":["/browse-the-web https://example.com","/search weather"],
             "connector":{
                 "id":"chrome","skill":"browse-the-web","title":"Chrome helper","kind":"helper",
                 "phase":"not_connected","ready":false,"can_install_in_chat":true,
                 "summary":"Install Chrome helper","action_label":"Install Chrome helper",
                 "fallback_tab":"plugins","fallback_label":"Open Plugins","percent":null,"error":null,
                 "steps":[{"label":"Check Chrome","state":"pending","detail":""}]
             }},
            {"name":"google-workspace","title":"Google Workspace","description":"Docs and email","argument_hint":""},
            {"name":"models","title":"Models","description":"Pick a model","argument_hint":"","desktop_action":true}
        ]}
    """))!!

    @Test fun discoveryNeverNeedsASlashOrAWorkingModel() {
        for (input in listOf("Group", " GROUPS ", "groujp", "/groups help", "help groups", "/help groups", "/help /groups",
            "/groups", "/groups ", "can you see a group I creat", "Can you see the group I created?", "show my groups",
            "Can you see the group I just created called Family?", "gropS", "how do I join a group?",
            "I just asked if it can see a group I creat", "I asked if you can see a group I created?",
            "I asked if Sovra can see a group I made", "I just asked whether it could see the group I started",
            "what can I do with groups?", "List my Sovra groups", "which groups am I in?", "my groups", "help with groups")) {
            assertEquals(input, "groups", skillHelpName(input, skills))
        }
        assertEquals("groups", skillHelpName("groujp", emptyList()))
        assertEquals("groups", skillHelpName("/groups", emptyList()))
        assertEquals("ask-group", skillHelpName("/ask-group", skills))
        assertEquals("browse-the-web", skillHelpName("/browse-the-web", skills))
        assertEquals("browse-the-web", skillHelpName("/browse-the-web ", skills))
        assertEquals("google-workspace", skillHelpName("/google-workspace", skills))
        assertEquals("models", skillHelpName("/models", skills))
        assertEquals("web-search", skillHelpName("/search", skills))
        assertEquals("web-search", skillHelpName("search", skills))
        assertEquals("web-search", skillHelpName("Search the web", skills))
        assertEquals("web-search", skillHelpName("/search help", skills))
        assertEquals("groups", matchSkills(skills, "groujp").first().name)
    }

    @Test fun ordinaryMessagesAndExplicitCommandsAreNotHelp() {
        for (input in listOf("/groups invite", "/web-search paris", "/tmp/groups", "/unknown-skill",
            "group my emails", "send to my WhatsApp group",
            "help me search", "group chat on Telegram", "can you see my WhatsApp group?",
            "show my groups on Telegram", "can you see the group I created in Signal?",
            "I just asked if it can see my WhatsApp group",
            "I asked if you can see my Telegram group?",
            "I asked if you can see a group I created in Signal?",
            "I asked if you can see my Slack group?",
            "I asked if you can see my Discord group?",
            "I asked if you can see my Teams group?",
            "I asked if you can see my email group?",
            "I asked if you can see my messages group?",
            "I asked if you can see a group chat I created?",
            "I asked if you can see my iMessage group?",
            "I asked if you can see my WeChat group?",
            "/search groups", "my search", "web")) {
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

    @Test fun readsHighlightsPlaceholdersCapabilitiesAndConnector() {
        val groups = skills.first()
        assertEquals("Share notes in Sovra", groups.help)
        assertTrue(groups.desktopAction)
        assertEquals(
            listOf("End-to-end encrypted across your computers", "WhatsApp and Telegram stay separate"),
            groups.highlights,
        )
        assertEquals(listOf("/groups", "/ask-group"), groups.examples)
        assertEquals(
            listOf(
                SkillCapability("Invite someone", "Create an invite code", "/groups invite"),
                SkillCapability("Ask the group", "Ask every member’s helper", "/ask-group"),
            ),
            groups.visibleCapabilities(skills),
        )
        assertTrue(groups.legacyGroupExamples(skills).isEmpty())
        assertNull(groups.connector)

        val browser = skills.first { it.name == "browse-the-web" }
        assertEquals("Opens live pages in your real Chrome browser.", browser.help)
        assertEquals(
            listOf("Uses your existing signed-in tabs", "Stops before buying or sending anything"),
            browser.highlights,
        )
        assertEquals("e.g. Check opening hours and ticket prices on kew.org", browser.placeholder)
        assertTrue(browser.capabilities.isEmpty())
        assertTrue(browser.visibleCapabilities(skills).isEmpty())
        // Ordinary single-purpose skills never fall back to rendering examples as buttons.
        assertTrue(browser.legacyGroupExamples(skills).isEmpty())
        val connector = browser.connector!!
        assertEquals("chrome", connector.id)
        assertEquals("browse-the-web", connector.skill)
        assertEquals(ConnectorPhase.NotConnected, connector.phase)
        assertFalse(connector.ready)
        assertTrue(connector.canInstallInChat)
        assertEquals("plugins", connector.fallbackTab)
        assertEquals("Open Plugins", connector.fallbackLabel)
        assertNull(connector.percent)
        assertNull(connector.error)
        assertEquals(listOf(ConnectorStep("Check Chrome", ConnectorStepState.Pending, "")), connector.steps)

        val search = skills.first { it.name == "web-search" }
        assertNull(search.placeholder)
        assertTrue(search.highlights.isEmpty())
    }

    @Test fun examplePlaceholderAndUseSkillBehaviorMatchSinglePurposeAndDesktopSkills() {
        val browser = skills.first { it.name == "browse-the-web" }
        val search = skills.first { it.name == "web-search" }
        val askGroup = skills.first { it.name == "ask-group" }
        val workspace = skills.first { it.name == "google-workspace" }
        val models = skills.first { it.name == "models" }
        val groups = skills.first { it.name == "groups" }

        assertEquals("e.g. Check opening hours and ticket prices on kew.org", browser.examplePlaceholder())
        assertEquals("e.g. What changed in Kotlin 2.4?", search.examplePlaceholder())
        assertEquals("Your question…", askGroup.examplePlaceholder())
        assertEquals("Add details, or just tap Send", workspace.examplePlaceholder())

        assertTrue(browser.takesSkillInput())
        assertFalse(browser.opensDesktopDirectly())
        assertTrue(search.takesSkillInput())
        assertFalse(search.opensDesktopDirectly())
        assertTrue(workspace.takesSkillInput())
        assertFalse(workspace.opensDesktopDirectly())

        assertFalse(models.takesSkillInput())
        assertTrue(models.opensDesktopDirectly())
        assertFalse(groups.opensDesktopDirectly())

        assertTrue(opensCapabilityDirectly("/groups invite", skills))
        assertFalse(opensCapabilityDirectly("/ask-group", skills))
        assertFalse(opensCapabilityDirectly("/search weather", skills))

        // Older desktops that sent neither capabilities nor highlights for groups keep the group action fallback.
        val olderGroups = groups.copy(
            highlights = emptyList(),
            capabilities = emptyList(),
            examples = listOf("/groups", "/groups invite", "/ask-group", "/disabled"),
        )
        assertEquals(listOf("/groups invite", "/ask-group"), olderGroups.legacyGroupExamples(skills))
    }
}
