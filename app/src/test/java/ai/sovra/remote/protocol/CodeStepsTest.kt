/* The plain words of the Code conversation, against the cases the iPhone app answers too. */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeStepsTest {
    private val shared = Json.parseToJsonElement(
        checkNotNull(javaClass.getResource("/fixtures/code-steps.json")) { "code-steps.json is missing" }.readText(),
    ).jsonObject

    private fun cases(name: String) = shared.getValue(name).jsonArray.map { it.jsonObject }.also { assertTrue("$name has cases", it.isNotEmpty()) }

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.contentOrNull

    private fun step(what: String, state: String = "Done", changes: List<CodeChange> = emptyList(), id: Int = 0) =
        CodeEntry.Step(
            UiElement("step-$id", "$what · $state", "ListItem", visible = true, disabled = null, checked = null, selected = null, expanded = null, bounds = Bounds(0.0, 0.0, 10.0, 10.0)),
            what, state, open = null, hint = null, note = null, output = null, changes = changes, answers = emptyList(), question = null,
        )

    private fun entries(from: JsonArray): List<CodeEntry> = from.mapIndexed { at, item ->
        val entry = item.jsonObject
        when (val kind = entry.text("kind")) {
            "request" -> CodeEntry.Request("$at", entry.text("text")!!)
            "reply" -> CodeEntry.Reply("$at", entry.text("text")!!)
            "note" -> CodeEntry.Note("$at", entry.text("text")!!, entry["problem"]?.jsonPrimitive?.boolean == true)
            "step" -> step(entry.text("what")!!, entry.text("state")!!, id = at)
            else -> error("an unknown kind: $kind")
        }
    }

    private fun finish(case: JsonObject, entries: List<CodeEntry>): CodeFinish? {
        val plan = case.getValue("plan").jsonArray.mapIndexed { at, state -> PlanItem("$at", "Part $at", state.jsonPrimitive.contentOrNull!!) }
        return codeFinish(entries, plan, case.getValue("working").jsonPrimitive.boolean, case.getValue("waiting").jsonPrimitive.boolean)
    }

    @Test
    fun finishedStepsInARowBecomeOneLine() {
        for (case in cases("folds")) {
            val entries = entries(case.getValue("entries").jsonArray)
            val expected = case.getValue("expect").jsonArray.map { it.jsonObject }.map { line ->
                line["entry"]?.let { CodeLine.One(entries[it.jsonPrimitive.int]) }
                    ?: CodeLine.Folded(line.getValue("steps").jsonArray.map { entries[it.jsonPrimitive.int] as CodeEntry.Step }, line.text("says")!!, name = "")
            }
            assertEquals(case.text("name"), expected, codeLines(entries).map { if (it is CodeLine.Folded) it.copy(name = "") else it })
        }
    }

    /** The computer's names change with every connection. An open fold is found again by what it begins with. */
    @Test
    fun aFoldKeepsItsNameOverANewConnection() {
        fun names(connection: Int, vararg steps: String) = codeLines(steps.mapIndexed { at, what -> step(what, if (what == "Fix the login") "Didn't work" else "Done", id = connection * 100 + at) })
            .filterIsInstance<CodeLine.Folded>().map { it.name }
        val steps = arrayOf("Read a.kt", "Read b.kt", "Fix the login", "Read a.kt", "Edit a.kt", "Fix the login", "Edit a.kt", "Read a.kt")
        val names = names(1, *steps)
        assertEquals(3, names.size)
        assertEquals("Two that begin alike have names of their own", names, names.distinct())
        assertEquals(names, names(2, *steps))
        assertEquals("What comes after does not change them", names, names(1, *steps, "Run: npm test", "Fix the login", "Read a.kt", "Read c.kt").take(3))
    }

    @Test
    fun aStepSaysWhatItDoesInPlainWords() {
        for (case in cases("words")) {
            assertEquals("${case.text("what")} · ${case.text("state")}", case.text("says"), stepWords(case.text("what")!!, case.text("state")!!))
        }
    }

    @Test
    fun whatWaitsForThePersonIsNotCalledRunning() {
        for (case in cases("states")) {
            assertEquals("${case.text("what")} · ${case.text("state")}", case.text("says"), stepState(case.text("state")!!, case.getValue("waits").jsonPrimitive.boolean))
        }
        val question = checkNotNull(codeScreen(CodeFixtures.observed(CodeFixtures.QUESTION))?.conversation?.waiting)
        assertEquals("Running", question.state)
        assertEquals("Waiting for you", stepState(question.state, question.waiting))
    }

    @Test
    fun whatItDoesNowIsSaidAsTheStepSaysIt() {
        for (case in cases("working")) assertEquals(case.text("headline"), case.text("says"), workingWords(case.text("headline")!!))
        val talk = checkNotNull(codeScreen(CodeFixtures.observed(CodeFixtures.WORKING))?.conversation)
        val step = talk.entries.filterIsInstance<CodeEntry.Step>().last { it.running }
        assertEquals(stepWords(step.what, step.state), workingWords(talk.working!!.headline))
    }

    @Test
    fun thePlanStandsAboveTheFinishCard() {
        for (case in cases("plan")) {
            val entries = entries(case.getValue("entries").jsonArray)
            val lines = codeLines(entries)
            val before = lines.getOrNull(planPlace(lines, finish(case, entries)))
            val expected = case.getValue("before").jsonPrimitive.contentOrNull?.let { CodeLine.One(entries[it.toInt()]) }
            assertEquals(case.text("name"), expected, before)
        }
    }

    @Test
    fun theEndOfATurnBecomesOneAnswer() {
        for (case in cases("finish")) {
            val entries = entries(case.getValue("entries").jsonArray)
            val finish = finish(case, entries)
            val expected = case.getValue("expect")
            if (expected is JsonNull) {
                assertNull(case.text("name"), finish)
                continue
            }
            val answer = expected.jsonObject
            checkNotNull(finish) { "${case.text("name")}: no answer" }
            assertEquals(case.text("name"), entries[answer.getValue("note").jsonPrimitive.int], finish.note)
            assertEquals(case.text("name"), answer.text("title"), finish.title)
            assertEquals(case.text("name"), answer.text("says"), finish.says)
            assertEquals(case.text("name"), answer.text("lines"), finish.lines)
            assertEquals(case.text("name"), answer.text("spoken"), finish.spoken)
        }
    }

    @Test
    fun aWaitingStepSaysWhatItWantsAndNeverGuesses() {
        fun change(path: String) = CodeChange(path, emptyList(), more = false)
        fun wants(what: String, vararg paths: String) = waitingTitle(step(what, "Waiting for you", paths.map(::change)))
        assertEquals("It wants to run a command", wants("Run npm install photo-frame"))
        assertEquals("It wants to run a command", wants("Run: npm install"))
        assertEquals("It wants to run a command", wants("Run in the background npm start"))
        assertEquals("It wants to run a command", wants("Explore · Run ls"))
        assertEquals("It wants to change app.js", wants("Edit src/app.js"))
        assertEquals("It wants to change app.js", wants("Edit src/app.js", "src/app.js"))
        assertEquals("It wants to change menu.html", wants("Write pages/menu.html"))
        assertEquals("It wants to change 2 files", wants("Edit src/app.js", "src/app.js", "src/menu.js"))
        // The change itself says which file, whatever the step is called.
        assertEquals("It wants to change app.js", wants("Apply a patch", "src/app.js"))
        // The same file changed in two places is one file.
        assertEquals("It wants to change app.js", wants("Edit src/app.js", "src/app.js", "src/app.js"))
        assertEquals("It wants to do this", wants("Fetch https://example.com"))
        assertEquals("It wants to do this", wants("Read /etc/hosts"))
        assertEquals("It wants to do this", wants(""))
    }

    @Test
    fun theObservedStepsGetTheirTitles() {
        val waiting = codeScreen(CodeFixtures.observed(CodeFixtures.APPROVAL))?.conversation?.waiting
        assertEquals("It wants to change app.js", waitingTitle(checkNotNull(waiting)))
    }

    @Test
    fun thePlanSaysHowFarItIs() {
        val plan = listOf("Done", "Dropped", "Doing now", "To do").mapIndexed { at, state -> PlanItem("$at", "Part $at", state) }
        assertEquals("Plan: 1 of 4 done", planWords(plan))
        assertEquals("Step 3 of 4: Part 2", planStepNow(plan))
        assertNull(planStepNow(plan.filterNot { it.doing }))
        assertNull(planStepNow(emptyList()))
    }
}
