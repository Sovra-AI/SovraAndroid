package ai.sovra.remote.protocol

import ai.sovra.remote.data.FolderBrowser
import ai.sovra.remote.ui.ChosenFolder
import ai.sovra.remote.ui.suggestedProject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun fixture(name: String) = Json.parseToJsonElement(checkNotNull(FoldersTest::class.java.getResource("/fixtures/$name")).readText()).jsonObject
private const val WINDOWS = """{"path":"C:\\","name":"C:\\","parent":null,"repository":false,"folders":[],"more":true,"places":[]}"""

class FoldersTest {
    private val generation = "01".repeat(32)
    private val session = "03".repeat(32)
    private val home = parseFolders(fixture("folders-response.json"))!!

    /** Knows the fixture's home folder and one Windows disk; refuses the rest as the desktop does. */
    private fun desktop() = FakeDesktop().also {
        it.onRead = { query ->
            when (query.textField("path")) {
                null, "/home/me" -> fixture("folders-response.json")
                "C:\\" -> Json.parseToJsonElement(WINDOWS).jsonObject
                else -> null
            }
        }
    }

    @Test
    fun requestsMatchTheDesktopFixtures() {
        assertEquals(fixture("folders-request.json").toString(), encodeRequest(RemoteOperation.Data(generation, session, 7, foldersQuery("/home/me"))))
        assertEquals("""{"kind":"folders"}""", foldersQuery(null).toString())
        assertEquals(
            fixture("agent-start-request.json").toString(),
            encodeRequest(RemoteOperation.Agent(generation, session, 5, AgentRequest.Start("/home/me/code", "Make a small web shop", null, false, "My shop"))),
        )
        assertEquals(
            fixture("agent-open-project-request.json").toString(),
            encodeRequest(RemoteOperation.Agent(generation, session, 6, AgentRequest.OpenProject("/home/me/code/shop"))),
        )
        assertEquals("""{"act":"open_project","folder":"C:\\","new_folder":"My shop"}""", AgentRequest.OpenProject("C:\\", "My shop").toJson().toString())
    }

    @Test
    fun readsAFolder() {
        assertEquals(Folder("/home/me", "me", false), home.here)
        assertEquals("/home", home.parent)
        assertEquals(listOf(Folder("/home/me/Garden", "Garden", false), Folder("/home/me/shop", "shop", true)), home.folders)
        assertEquals(listOf(Place("/home/me", "Home")), home.places)
        assertFalse(home.more)
        val disk = parseFolders(Json.parseToJsonElement(WINDOWS))!!
        assertEquals("C:\\", disk.here.path)
        assertNull(disk.parent)
        assertTrue(disk.more)
        // A folder without a name is called by its path.
        assertEquals("/", parseFolders(Json.parseToJsonElement("""{"path":"/","name":"","folders":[]}"""))!!.here.name)
        assertNull(parseFolders(Json.parseToJsonElement("""{"path":"/"}""")))
        assertNull(parseFolders(Json.parseToJsonElement("""{"path":"/","folders":["x"]}""")))
    }

    @Test
    fun checksANewNameLikeTheComputer() {
        for (good in listOf("shop", "My shop", "Büro 2", "site.v2", "a".repeat(80), "🛒".repeat(80), "console")) assertNull(good, folderNameProblem(good))
        for (bad in listOf("", " shop", "shop ", "..", ".git", "a/b", "a\\b", "a:b", "what?", "a*", "a\"", "<a>", "a|b", "a\nb", "nul", "CON.txt", "shop.", "a".repeat(81))) {
            assertNotNull(bad, folderNameProblem(bad))
        }
    }

    @Test
    fun refusesWhatTheDesktopWouldRefuse() {
        assertNull(validateAgentRequest(AgentRequest.Start("/any/folder", "Build", null, false, "My shop")))
        assertNotNull(validateAgentRequest(AgentRequest.Start("/any/folder", "Build", null, true, "My shop")))
        assertNotNull(validateAgentRequest(AgentRequest.Start("/any/folder", "Build", null, false, "a/b")))
        assertNull(validateAgentRequest(AgentRequest.OpenProject("C:\\")))
        assertNotNull(validateAgentRequest(AgentRequest.OpenProject("")))
        assertNotNull(validateAgentRequest(AgentRequest.OpenProject("/a", "nul")))
    }

    @Test
    fun offersACopyOnlyOfARepository() {
        val shop = home.folders[1]
        assertTrue(ChosenFolder(shop, null).canCopy)
        assertFalse(ChosenFolder(shop, "New").canCopy)
        assertFalse(ChosenFolder(home.here, null).canCopy)
        assertEquals("shop", ChosenFolder(shop, null).label)
        assertEquals("My shop · new, in me", ChosenFolder(home.here, "My shop").label)
    }

    @Test
    fun startsAtHomeAndGoesWhereTheComputerSays() = runTest {
        val client = desktop().client()
        val browser = FolderBrowser(client::folders)
        browser.open(null)
        assertEquals(home, browser.state.value.listing)
        browser.open("C:\\")
        assertEquals("C:\\", browser.state.value.listing!!.here.path)
    }

    @Test
    fun aFolderThatCannotBeOpenedLeavesYouWhereYouWere() = runTest {
        val desktop = desktop()
        val browser = FolderBrowser(desktop.client()::folders)
        browser.open(null)
        browser.open("/home")
        val refused = browser.state.value
        assertEquals(home, refused.listing)
        assertEquals("invalid_request", refused.problem) // the in-memory desktop's whole message
        assertFalse(refused.tooOld || refused.loading)
        // It can be opened now: Try again goes there, not back home.
        desktop.onRead = { query -> if (query.textField("path") == "/home") Json.parseToJsonElement("""{"path":"/home","name":"home","parent":"/","folders":[]}""").jsonObject else null }
        browser.retry()
        assertEquals("/home", browser.state.value.listing!!.here.path)
        assertNull(browser.state.value.problem)
    }

    @Test
    fun saysWhenTheComputerIsTooOld() = runTest {
        val desktop = FakeDesktop()
        val browser = FolderBrowser(desktop.client()::folders)
        browser.open(null)
        assertTrue(browser.state.value.tooOld)
        assertNull(browser.state.value.problem)
        desktop.onRead = desktop().onRead // it was updated
        browser.retry()
        assertFalse(browser.state.value.tooOld)
        assertEquals(home, browser.state.value.listing)
    }

    @Test
    fun aLostConnectionIsNotAnOldComputer() = runTest {
        val desktop = desktop().also { it.unreachable = true }
        val browser = FolderBrowser(desktop.client()::folders)
        browser.open(null)
        assertFalse(browser.state.value.tooOld)
        assertNotNull(browser.state.value.problem)
        desktop.unreachable = false
        browser.retry()
        assertEquals(home, browser.state.value.listing)
    }

    @Test
    fun theLastFolderChosenWins() = runTest {
        val slow = CompletableDeferred<Unit>()
        val client = desktop().client()
        val browser = FolderBrowser { path -> if (path == null) slow.await(); client.folders(path) }
        val first = launch { browser.open(null) }
        runCurrent()
        assertTrue(browser.state.value.loading)
        browser.open("C:\\")
        slow.complete(Unit)
        first.join()
        assertEquals("C:\\", browser.state.value.listing!!.here.path)
    }

    @Test
    fun opensAndStartsInAChosenFolderOnce() = runTest {
        val desktop = desktop()
        val asked = mutableListOf<JsonObject>()
        desktop.onAgent = { asked += it; if (it.textField("new_folder") == "shop") "There is already a “shop” here. Open it, or choose another name." else null }
        val client = desktop.client()
        assertTrue(client.agent(AgentRequest.OpenProject("/home/me/shop")) is Outcome.Ok)
        val exists = client.agent(AgentRequest.OpenProject("/home/me", "shop"))
        assertEquals("There is already a “shop” here. Open it, or choose another name.", (exists as Outcome.Failed).message)
        assertTrue(client.agent(AgentRequest.OpenProject("/home/me", "a/b")) is Outcome.Failed) // never sent
        desktop.dropReplyFor = "agent"
        val lost = client.agent(AgentRequest.Start("/home/me", "Build", null, false, "My shop"))
        assertEquals(ErrorCode.OutcomeUnknown, (lost as Outcome.Failed).code)
        assertEquals(3, asked.size)
    }

    @Test
    fun theNextAgentGoesToTheProjectJustOpened() {
        fun board(vararg folders: String) = AgentBoard(emptyList(), 0, 0, 0, folders.map { AgentProject(it, it, false) }, emptyList(), false)
        val made = ChosenFolder(Folder("/code", "code", false), "My shop").path
        assertEquals("/code/My shop", made)
        assertNull(suggestedProject(board("/a"), made)) // never silently send to a different folder
        assertEquals(made, suggestedProject(board("/a", made), made))
        assertEquals("/a", suggestedProject(board("/a", "/b"), null))
        assertNull(suggestedProject(board(), made))
        assertEquals("C:\\code\\My shop", ChosenFolder(Folder("C:\\code", "code", false), "My shop").path)
        assertEquals("/shop", ChosenFolder(Folder("/", "/", false), "shop").path)
    }
}
