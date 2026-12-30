package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun el(
    target: String,
    label: String?,
    role: String?,
    x: Double = 0.0,
    y: Double = 0.0,
    width: Double = 100.0,
    height: Double = 28.0,
    visible: Boolean = true,
    disabled: Boolean? = false,
    checked: Boolean? = null,
    selected: Boolean? = null,
    expanded: Boolean? = null,
    composerAction: String? = null,
) = UiElement(
    target = target,
    label = label,
    role = role,
    visible = visible,
    disabled = disabled,
    checked = checked,
    selected = selected,
    expanded = expanded,
    bounds = Bounds(x, y, width, height),
    composerAction = composerAction,
)

private fun snap(
    vararg elements: UiElement,
    activeTab: String? = null,
    activeTabTitle: String? = null,
    navTabs: List<NavTabEntry>? = null,
    activeWorkspacePlugin: String? = null,
) = InspectResult(
    elements = elements.toList(),
    total = elements.size,
    truncated = false,
    appearance = "dark",
    interfaceScalePercent = 100,
    revision = "r1",
    activeTab = activeTab,
    activeTabTitle = activeTabTitle,
    navTabs = navTabs,
    activeWorkspacePlugin = activeWorkspacePlugin,
)

/**
 * Tests for the upgraded More tab navigation, inspect metadata, page reader, multi-scroller
 * pressing, field filling, card scoping, alerts/sliders, back controls, and two-pane layouts.
 * Mirrors iOS `MorePagesTest.swift`.
 */
class MorePagesTest {
    @Test
    fun parsesNavigationMetadataAndRemainsBackwardCompatibleWithOlderDesktops() {
        val modern = """
            {
              "revision": "r9",
              "appearance": "dark",
              "interface_scale_percent": 100,
              "active_tab": "Plugins",
              "active_tab_title": "Erweiterungen",
              "active_workspace_plugin": "ai.sovra.demo",
              "nav_tabs": [
                {"id": "Chat", "label": "Chat", "active": false},
                {"id": "Models", "label": "Modelle", "active": false, "badge": "Setup"},
                {"id": "Plugins", "label": "Erweiterungen", "active": true, "badge": "2"},
                {"id": "  ", "label": "Ignored"},
                {"id": "Settings"}
              ],
              "elements": []
            }
        """.trimIndent()
        val parsed = checkNotNull(parseInspect(Json.parseToJsonElement(modern)))
        assertEquals("Plugins", parsed.activeTab)
        assertEquals("Erweiterungen", parsed.activeTabTitle)
        assertEquals("ai.sovra.demo", parsed.activeWorkspacePlugin)
        assertEquals(
            listOf(
                NavTabEntry("Chat", "Chat", active = false, badge = null),
                NavTabEntry("Models", "Modelle", active = false, badge = "Setup"),
                NavTabEntry("Plugins", "Erweiterungen", active = true, badge = "2"),
                NavTabEntry("Settings", "Settings", active = false, badge = null),
            ),
            parsed.navTabs,
        )

        val older = """{"revision":"r1","appearance":"light","interface_scale_percent":100,"elements":[]}"""
        val legacy = checkNotNull(parseInspect(Json.parseToJsonElement(older)))
        assertNull(legacy.activeTab)
        assertNull(legacy.activeTabTitle)
        assertNull(legacy.navTabs)
        assertNull(legacy.activeWorkspacePlugin)
    }

    @Test
    fun findComposerAndConversationAreaIgnoreNonChatTabsAndSelectedSidebarButtons() {
        val navChat = el("nav-chat", "Chat", "Button", 8.0, 120.0, 220.0, 28.0, selected = false)
        val navSettings = el("nav-settings", "Settings", "Button", 8.0, 152.0, 220.0, 28.0, selected = true)
        val log = el("log", "Conversation", "Log", 280.0, 60.0, 900.0, 500.0)
        val box = el("msg", "Message template", "MultilineTextInput", 300.0, 620.0, 600.0, 80.0)

        // Explicit non-Chat active_tab suppresses both composer and conversation area.
        val explicit = snap(navChat.copy(selected = true), log, box, activeTab = "Settings")
        assertNull(findComposer(explicit))
        assertNull(conversationArea(explicit))

        // Older desktop without active_tab: selected or checked non-Chat nav button suppresses composer.
        assertNull(findComposer(snap(navChat, navSettings, log, box)))
        assertNull(findComposer(snap(navChat, navSettings.copy(selected = false, checked = true, visible = false), log, box)))

        // On Chat, prefers inputs carrying composerAction and still finds the regular composer.
        val tagged = el("tagged", "Reply box", "TextInput", 300.0, 500.0, 600.0, 40.0, composerAction = "send")
        assertEquals("tagged", findComposer(snap(navChat.copy(selected = true), log, box, tagged, activeTab = "Chat"))?.target)
        assertEquals("msg", findComposer(snap(navChat.copy(selected = true), log, box, activeTab = "Chat"))?.target)
        assertEquals("log", conversationArea(snap(navChat.copy(selected = true), log, box, activeTab = "Chat"))?.target)
    }

    @Test
    fun directoryEntriesMergesNavTabsWithBadgesAndFallsBackToSidebarPages() {
        val navScroller = el("nav-scroll", "Sidebar navigation", "ScrollView", 0.0, 60.0, 240.0, 400.0)
        val railButtons = arrayOf(
            navScroller,
            el("expand", "Expand sidebar and chat history", "Button", 8.0, 64.0, 220.0, 28.0),
            el("collapse", "Collapse sidebar", "Button", 8.0, 64.0, 220.0, 28.0),
            el("fresh", "Start a fresh conversation", "Button", 8.0, 64.0, 220.0, 28.0),
            el("new-chat", "New chat", "Button", 8.0, 64.0, 220.0, 28.0),
            el("sign-out", "Sign out", "Button", 8.0, 64.0, 220.0, 28.0),
            el("tour", "Take a guided tour", "Button", 8.0, 64.0, 220.0, 28.0),
            el("nav-chat", "Chat", "Button", 8.0, 96.0, 220.0, 28.0),
            el("nav-groups", "Groups", "Button", 8.0, 128.0, 220.0, 28.0),
            el("nav-models", "Modelle", "Button", 8.0, 520.0, 220.0, 28.0, visible = false),
        )
        val tabs = listOf(
            NavTabEntry("Chat", "Chat", active = false),
            NavTabEntry("Groups", "Groups", active = false),
            NavTabEntry("Models", "Modelle", active = true, badge = "Setup"),
            NavTabEntry("Plugins", "Plugins", active = false, badge = "2"),
        )
        val entries = directoryEntries(snap(*railButtons, activeTab = "Models", navTabs = tabs))
        assertEquals(listOf("Groups", "Models", "Plugins"), entries.map { it.id })
        assertEquals(listOf("Groups", "Modelle", "Plugins"), entries.map { it.label })
        assertEquals("Start or join a Sovra group, invite people and share notes.", entries[0].subtitle)
        assertEquals("Setup", entries[1].badge)
        assertTrue(entries[1].active)
        assertEquals("nav-models", entries[1].element?.target)
        assertNull(entries[2].element)

        // Fallback without nav_tabs skips Chat and excluded non-page buttons.
        val fallback = directoryEntries(snap(*railButtons))
        assertEquals(listOf("Groups"), fallback.map { it.id })
        assertEquals(listOf("Chat", "Groups"), pages(snap(*railButtons)).map { it.label })
    }

    @Test
    fun scrolledSidebarKeepsSidebarEndSoNavButtonsNeverLeakIntoOpenPage() {
        val navScroller = el("nav-scroll", "Sidebar navigation", "ScrollView", 0.0, 40.0, 250.0, 500.0)
        val hiddenChat = el("nav-chat", "Chat", "Button", 8.0, -40.0, 230.0, 28.0, visible = false)
        val visibleSettings = el("nav-settings", "Settings", "Button", 8.0, 120.0, 230.0, 28.0, selected = true)
        val pageHeading = el("h", "Settings", "Heading", 280.0, 60.0, 200.0, 30.0)
        val pageBtn = el("b", "Reset", "Button", 280.0, 110.0, 120.0, 32.0)

        val view = snap(navScroller, hiddenChat, visibleSettings, pageHeading, pageBtn)
        assertEquals(listOf("Settings"), pages(view).map { it.label })
        val page = openPage(view)
        assertEquals("Settings", page.title)
        assertEquals(listOf("b"), page.items.map { it.key })

        // Even without a Sidebar navigation ScrollView, hidden Chat preserves sidebarEnd.
        val withoutScroller = openPage(snap(hiddenChat, visibleSettings, pageHeading, pageBtn))
        assertEquals(listOf("b"), withoutScroller.items.map { it.key })
    }

    @Test
    fun openSidebarPageReturnsImmediatelyWhenAlreadyActive() = runTest {
        val desktop = FakeDesktop()
        desktop.activeTab = "Models"
        desktop.element("nav-models", "Models", "Button", 120.0)
        val result = openSidebarPage(desktop.client(), id = "Models", label = "Modelle")
        assertTrue(result is Outcome.Ok)
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test
    fun openSidebarPageExitsFullWindowOverlayOnceBeforeOpeningTarget() = runTest {
        val desktop = FakeDesktop()
        val exit = desktop.element("exit", "Back to Plugins", "Button", 42.0)
        desktop.onDeliver = { input ->
            if (input.target == "exit") {
                desktop.elements.clear()
                desktop.elements += el("nav-chat", "Chat", "Button", 8.0, 80.0, 220.0, 28.0)
                desktop.elements += el("nav-models", "Models", "Button", 8.0, 120.0, 220.0, 28.0)
            }
        }
        assertTrue(openSidebarPage(desktop.client(), id = "Models") is Outcome.Ok)
        assertEquals(listOf(Input("click", "exit"), Input("click", "nav-models")), desktop.delivered)

        // Never loops clicking the overlay exit if the sidebar stays absent.
        val stuck = FakeDesktop()
        stuck.element("exit", "Close map", "Button", 42.0)
        assertTrue(openSidebarPage(stuck.client(), id = "Models") is Outcome.Failed)
        assertEquals(listOf(Input("click", "exit")), stuck.delivered)
        assertNotNull(exit)
    }

    @Test
    fun openSidebarPageScrollsBidirectionallyMatchesLocalizedLabelAndPrefersSidebar() = runTest {
        // Scroll down to reveal target below Sidebar navigation.
        val downDesktop = FakeDesktop()
        val scroller = el("nav-scroll", "Sidebar navigation", "ScrollView", 0.0, 40.0, 240.0, 200.0)
        val chat = el("nav-chat", "Chat", "Button", 8.0, 60.0, 220.0, 28.0)
        val settings = el("nav-settings", "Einstellungen", "Button", 8.0, 320.0, 220.0, 28.0, visible = false)
        downDesktop.elements += listOf(scroller, chat, settings)
        downDesktop.onDeliver = { input ->
            if (input.action == "scroll" && input.target == "nav-scroll") {
                assertEquals(-8, input.lines)
                downDesktop.elements[2] = settings.copy(visible = true, bounds = settings.bounds.copy(y = 140.0))
            }
        }
        assertTrue(openSidebarPage(downDesktop.client(), id = "Settings", label = "Einstellungen") is Outcome.Ok)
        assertEquals(listOf(Input("scroll", "nav-scroll", lines = -8), Input("click", "nav-settings")), downDesktop.delivered)

        // Scroll up to reveal target above Sidebar navigation.
        val upDesktop = FakeDesktop()
        val above = el("nav-projects", "Projects", "Button", 8.0, -30.0, 220.0, 28.0, visible = false)
        upDesktop.elements += listOf(scroller, chat, above)
        upDesktop.onDeliver = { input ->
            if (input.action == "scroll" && input.target == "nav-scroll") {
                assertEquals(8, input.lines)
                upDesktop.elements[2] = above.copy(visible = true, bounds = above.bounds.copy(y = 100.0))
            }
        }
        assertTrue(openSidebarPage(upDesktop.client(), id = "Projects") is Outcome.Ok)
        assertEquals(listOf(Input("scroll", "nav-scroll", lines = 8), Input("click", "nav-projects")), upDesktop.delivered)

        // Prefers sidebar "Chat" button over an identically labelled button inside the open page.
        val preferSidebar = FakeDesktop()
        preferSidebar.elements += listOf(
            scroller,
            el("nav-chat", "Chat", "Button", 8.0, 80.0, 220.0, 28.0),
            el("page-chat", "Chat", "Button", 400.0, 80.0, 120.0, 32.0),
        )
        assertTrue(openSidebarPage(preferSidebar.client(), id = "Chat") is Outcome.Ok)
        assertEquals(listOf(Input("click", "nav-chat")), preferSidebar.delivered)
    }

    @Test
    fun fillFieldScrollsClearsTypesMultilineAndSupportsEmptyClear() = runTest {
        val desktop = FakeDesktop()
        val frame = el("page-scroll", "Settings", "ScrollView", 260.0, 40.0, 800.0, 300.0)
        val field = el("bio", "Bio", "MultilineTextInput", 300.0, 460.0, 500.0, 60.0, visible = false)
        desktop.elements += listOf(frame, field)
        desktop.onDeliver = { input ->
            if (input.action == "scroll" && input.target == "page-scroll") {
                desktop.elements[1] = field.copy(visible = true, bounds = field.bounds.copy(y = 160.0))
            }
        }
        val client = desktop.client()
        assertTrue(fillField(client, field.ref(), "Line 1\r\nLine 2\nLine 3") is Outcome.Ok)
        assertEquals("scroll", desktop.delivered[0].action)
        assertEquals(
            listOf(
                Input("click", "bio"),
                Input("key", key = "secondary-a"),
                Input("key", key = "backspace"),
                Input("type", text = "Line 1"),
                Input("key", key = "shift-enter"),
                Input("type", text = "Line 2"),
                Input("key", key = "shift-enter"),
                Input("type", text = "Line 3"),
            ),
            desktop.delivered.drop(1),
        )

        // Clearing with empty string sends click + Cmd/Ctrl-A + backspace with no type.
        desktop.delivered.clear()
        assertTrue(fillField(client, field.ref(), "") is Outcome.Ok)
        assertEquals(
            listOf(
                Input("click", "bio"),
                Input("key", key = "secondary-a"),
                Input("key", key = "backspace"),
            ),
            desktop.delivered,
        )
    }

    @Test
    fun pressOnPageScrollsOuterThenInnerScrollViewAndUncoversTarget() = runTest {
        val desktop = FakeDesktop()
        val outer = el("outer", "Page", "ScrollView", 260.0, 40.0, 800.0, 400.0)
        val inner = el("inner", "Panel", "ScrollView", 300.0, 100.0, 500.0, 200.0)
        val target = el("save", "Save", "Button", 320.0, 520.0, 100.0, 36.0, visible = false)
        val sticky = el("sticky", "Footer", "Button", 320.0, 260.0, 100.0, 36.0, visible = false)
        desktop.elements += listOf(outer, inner, target, sticky)
        var step = 0
        desktop.onDeliver = { input ->
            step++
            when (step) {
                1 -> {
                    assertEquals("outer", input.target)
                    // Now inside outer, still below inner.
                    desktop.elements[2] = target.copy(visible = false, bounds = target.bounds.copy(y = 360.0))
                }
                2 -> {
                    assertEquals("inner", input.target)
                    // Now visible inside inner, but covered by sticky footer button.
                    desktop.elements[2] = target.copy(visible = true, bounds = target.bounds.copy(y = 250.0))
                    desktop.elements[3] = sticky.copy(visible = true)
                }
                3 -> {
                    assertEquals("inner", input.target)
                    // Scrolled clear of sticky footer.
                    desktop.elements[2] = target.copy(visible = true, bounds = target.bounds.copy(y = 180.0))
                }
            }
        }
        assertTrue(pressOnPage(desktop.client(), target.ref()) is Outcome.Ok)
        assertEquals(
            listOf("scroll", "scroll", "scroll", "click"),
            desktop.delivered.map { it.action },
        )
        assertEquals("outer", desktop.delivered[0].target)
        assertEquals("inner", desktop.delivered[1].target)
        assertEquals("inner", desktop.delivered[2].target)
        assertEquals("save", desktop.delivered[3].target)

        // Fixed header button above a ScrollView in the same X column must click directly without scrolling.
        val fixedHeader = FakeDesktop()
        val recordsBtn = el("records", "Records", "Button", 381.0, 88.0, 88.0, 36.0, visible = true)
        val bodyScroll = el("artifacts-scroll", "Artifacts", "ScrollView", 256.0, 132.0, 1024.0, 662.0, visible = true)
        fixedHeader.elements += listOf(recordsBtn, bodyScroll)
        assertTrue(pressOnPage(fixedHeader.client(), recordsBtn.ref()) is Outcome.Ok)
        assertEquals(listOf(Input("click", "records")), fixedHeader.delivered)
    }

    @Test
    fun scopesRepeatedRowButtonsPerCardForGroupListItemAndArticle() {
        val view = snap(
            el("nav-chat", "Chat", "Button", 8.0, 80.0, 220.0, 28.0),
            el("h", "Schedules", "Heading", 280.0, 40.0, 400.0, 32.0),
            // Group card with its own label not repeated inside.
            el("g1", "Morning brief", "Group", 280.0, 90.0, 400.0, 90.0),
            el("d1", "Delete", "Button", 560.0, 120.0, 90.0, 32.0),
            // ListItem card with its own label and a child button + distinct child text.
            el("l1", "Weekly report", "ListItem", 280.0, 200.0, 400.0, 90.0),
            el("l1-sub", "Every Friday at 09:00", "Label", 300.0, 232.0, 220.0, 20.0),
            el("d2", "Delete", "Button", 560.0, 230.0, 90.0, 32.0),
            // Article card whose own label matches a child label (must only appear once).
            el("a1", "Release note", "Article", 280.0, 310.0, 400.0, 90.0),
            el("a1-lbl", "Release note", "Label", 300.0, 324.0, 200.0, 20.0),
            el("d3", "Delete", "Button", 560.0, 340.0, 90.0, 32.0),
            // Page footer keeps the full page area much larger than each card.
            el("foot", "Done", "Button", 280.0, 620.0, 400.0, 32.0),
        )
        val page = openPage(view)
        assertEquals("Schedules", page.title)
        assertEquals(3, page.items.filterIsInstance<PageItem.Action>().count { it.element.label == "Delete" })
        // Card labels emitted once each, ListItem child text retained, Article label not duplicated.
        val texts = page.items.filterIsInstance<PageItem.Text>().map { it.text }
        assertEquals(listOf("Morning brief", "Weekly report", "Every Friday at 09:00", "Release note"), texts)
        assertTrue(page.items.filterIsInstance<PageItem.Action>().none { it.element.target == "l1" })
    }

    @Test
    fun readsAlertsSlidersMultipleScrollViewsActiveTabTitleAndVirtualModelScroll() {
        val nav = el("nav-chat", "Chat", "Button", 8.0, 80.0, 220.0, 28.0)
        val leftScroll = el("left-scroll", "Models", "ScrollView", 260.0, 50.0, 400.0, 400.0)
        val rightScroll = el("right-scroll", "Details", "ScrollView", 700.0, 50.0, 400.0, 400.0)
        val hiddenModel = el("m2", "View details for Beta", "Button", 280.0, 620.0, 340.0, 44.0, visible = false)
        val hiddenDetail = el("det2", "Quantization Q4", "Label", 720.0, 620.0, 300.0, 24.0, visible = false)
        val alert = el("warn", "Low disk space", "Alert", 720.0, 90.0, 300.0, 32.0)
        val slider = el("temp", "Temperature", "Slider", 720.0, 140.0, 300.0, 32.0)

        val page = openPage(
            snap(
                nav, leftScroll, rightScroll, hiddenModel, hiddenDetail, alert, slider,
                activeTab = "Models",
                activeTabTitle = "Modelle",
            ),
        )
        assertEquals("Modelle", page.title)
        assertTrue(page.items.any { it is PageItem.Alert && it.text == "Low disk space" })
        assertTrue(page.items.any { it is PageItem.Slider && it.key == "temp" })
        assertTrue(page.items.any { it.key == "m2" })
        assertTrue(page.items.any { it.key == "det2" })
        // Virtualized model catalog keeps scroll controls even with a labelled ScrollView.
        assertEquals("m2", page.scroll?.target)
    }

    @Test
    fun pageBackButtonDetectsSubpageControlsAndExcludesChatReturns() {
        val labels = listOf(
            "Back to folders",
            "← All models",
            "All projects",
            "All connections",
            "Close map",
            "Close details",
            "Back to memories",
            "Back to all models",
            "Back to decisions",
            "Back to Plugins",
            "Back to Settings",
            "Back to Knowledge",
            "Back to Models",
            "Back to custom view",
        )
        for (label in labels) {
            val btn = el("back", label, "Button", 280.0, 60.0)
            assertEquals(label, btn, pageBackButton(SovraPage("Sub", listOf(PageItem.Action(btn)), null)))
        }
        for (ignored in listOf("Back to chat", "Back to conversation")) {
            val btn = el("back", ignored, "Button", 280.0, 60.0)
            assertNull(ignored, pageBackButton(SovraPage("Sub", listOf(PageItem.Action(btn)), null)))
        }
        val disabled = el("back", "Back to Plugins", "Button", 280.0, 60.0, disabled = true)
        assertNull(pageBackButton(SovraPage("Sub", listOf(PageItem.Action(disabled)), null)))
    }

    @Test
    fun deinterleavesTwoPanePagesWithoutAffectingCardGrids() {
        // Virtualized Models two-pane page (no ScrollView role) must not interleave by y.
        val twoPane = snap(
            el("nav-chat", "Chat", "Button", 8.0, 80.0, 220.0, 28.0),
            el("m1", "View details for Alpha", "Button", 280.0, 100.0, 320.0, 44.0),
            el("dh", "Alpha", "Heading", 680.0, 100.0, 400.0, 32.0),
            el("m2", "View details for Beta", "Button", 280.0, 160.0, 320.0, 44.0),
            el("dt", "7B · Ready", "Label", 680.0, 150.0, 300.0, 24.0),
            el("m3", "View details for Gamma", "Button", 280.0, 220.0, 320.0, 44.0),
            el("db", "Use model", "Button", 680.0, 200.0, 140.0, 36.0),
        )
        val keys = openPage(twoPane).items.map { it.key }
        assertEquals(listOf("m1", "m2", "m3", "pane-break-dh", "dh", "dt", "db"), keys)

        // Left ScrollView with off-screen row keeps that off-screen row inside the left column.
        val scrolledSplit = snap(
            el("nav-chat", "Chat", "Button", 8.0, 80.0, 220.0, 28.0),
            el("ls", "Catalog", "ScrollView", 280.0, 80.0, 340.0, 260.0),
            el("m1", "View details for Alpha", "Button", 290.0, 100.0, 320.0, 44.0),
            el("m2", "View details for Beta", "Button", 290.0, 460.0, 320.0, 44.0, visible = false),
            el("dh", "Alpha", "Heading", 680.0, 100.0, 400.0, 32.0),
            el("db", "Download", "Button", 680.0, 160.0, 140.0, 36.0),
        )
        assertEquals(listOf("m1", "m2", "pane-break-dh", "dh", "db"), openPage(scrolledSplit).items.map { it.key })

        // Horizontal grid of equal-width peer cards (Team) must stay in row-major order.
        val teamGrid = snap(
            el("nav-chat", "Chat", "Button", 8.0, 80.0, 220.0, 28.0),
            el("card-1", null, null, 280.0, 100.0, 220.0, 180.0),
            el("c1-a", "Ask Alex", "Button", 296.0, 150.0, 120.0, 32.0),
            el("c1-b", "Edit", "Button", 296.0, 200.0, 80.0, 32.0),
            el("card-2", null, null, 520.0, 100.0, 220.0, 180.0),
            el("c2-a", "Ask Morgan", "Button", 536.0, 150.0, 120.0, 32.0),
            el("c2-b", "Edit", "Button", 536.0, 200.0, 80.0, 32.0),
        )
        assertFalse(openPage(teamGrid).items.any { it.key.startsWith("pane-break-") })
    }

    @Test
    fun readsEveryRealDesktopMorePageFixture() {
        // The chat AI is the top of Models, so the computer lists no page of its own for it.
        val expectedTabs = listOf(
            "Projects", "Code", "Skills", "Plugins", "Team", "Artifacts", "Schedules",
            "Workflows", "Groups", "Models", "Training", "Knowledge", "Connections", "Settings",
        )
        fun load(name: String): InspectResult {
            val text = checkNotNull(MorePagesTest::class.java.getResource("/fixtures/more/$name.json")) { "$name.json is missing" }.readText()
            return checkNotNull(parseInspect(Json.parseToJsonElement(text))) { "$name.json is not an observation" }
        }
        val compact = load("more-compact-sidebar")
        assertEquals(expectedTabs, directoryEntries(compact).map { it.id })
        assertNotNull(sidebarScroller(compact))

        val pageFixtures = listOf(
            "more-projects" to "Projects",
            "more-workflows" to "Workflows",
            "more-skills" to "Skills",
            "more-plugins" to "Plugins",
            "more-team" to "Team",
            "more-artifacts" to "Artifacts",
            "more-schedules" to "Schedules",
            "more-groups" to "Groups",
            "more-models" to "Models",
            "more-training" to "Training",
            "more-knowledge" to "Knowledge",
            "more-connections" to "Connections",
            "more-settings" to "Settings",
        )
        for ((name, tab) in pageFixtures) {
            val view = load(name)
            assertEquals(name, tab, view.activeTab)
            assertNull(name, findComposer(view))
            assertNull(name, conversationArea(view))
            // More is the computer's own list without Chat, however many pages it has.
            val listed = checkNotNull(view.navTabs) { "$name names no pages" }.map { it.id }.filter { it != "Chat" }
            assertEquals(name, listed, directoryEntries(view).map { it.id })
            assertEquals(name, expectedTabs, listed)
            assertEquals(name, listOf(tab), directoryEntries(view).filter { it.active }.map { it.id })
            val page = openPage(view)
            assertTrue(name, !page.title.isNullOrBlank())
            assertTrue(name, page.items.isNotEmpty())
            val navTargets = pages(view).map { it.target }.toSet()
            assertTrue("sidebar button leaked into $name", page.items.none { it.key in navTargets })
            if (name == "more-schedules") {
                val pauses = page.items.filterIsInstance<PageItem.Action>()
                    .filter { it.element.label == "Pause" }
                    .map { it.element.target }
                    .toSet()
                assertTrue("expected 2 Pause buttons in more-schedules, got $pauses", pauses.size >= 2)
            }
            if (name == "more-skills") {
                val actions = page.items.filterIsInstance<PageItem.Action>().map { it.element.label }
                assertTrue("project note shortcut", "Try in chat: Save a project note" in actions)
                assertTrue("project note help", "Help and examples for Save a project note" in actions)
            }
            if (name == "more-artifacts") {
                assertTrue(
                    "expected checked Library in more-artifacts",
                    page.items.any { it is PageItem.Choice && it.element.label == "Library" && it.chosen },
                )
                assertTrue(
                    "expected Records tab in more-artifacts",
                    page.items.any {
                        (it is PageItem.Choice && it.element.label == "Records") ||
                            (it is PageItem.Action && it.element.label == "Records")
                    },
                )
            }
            if (name == "more-models") {
                // Models opens on the chat AI, also before one is ready, and ends at the full list.
                assertEquals("Models", page.title)
                assertEquals("Your chat AI", page.items.filterIsInstance<PageItem.Heading>().first().text)
                assertTrue(page.items.any { it is PageItem.Text && it.text == "Choose a chat AI first." })
                assertTrue(page.items.any { it is PageItem.Action && it.element.label == "Open the full list of models" })
            }
            if (name == "more-team") {
                assertTrue(
                    "expected tappable controls in more-team",
                    page.items.any { it is PageItem.Action },
                )
            }
        }
    }
}
