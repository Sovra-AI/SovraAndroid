/*
 * Real observations of Sovra's Code page, one per state, written by SovraHarness
 * (`crates/sovra-ui/tests/styling/code_phone.rs`) and copied here unchanged into
 * `src/sharedTest/resources/fixtures/code/`. When Sovra changes what it says there, the
 * harness test rewrites them; copy the new ones here and the tests say what to follow.
 */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.Json

object CodeFixtures {
    const val START_REQUEST = "code-start-request"
    const val PROJECTS = "code-projects"
    const val WORKING = "code-working"
    const val APPROVAL = "code-approval"
    const val APPROVAL_MORE = "code-approval-more"
    const val APPROVAL_OLDER = "code-approval-older"
    const val QUESTION = "code-question"
    const val DONE = "code-done"
    const val FILES = "code-files"
    const val VIEWER_CHANGE = "code-viewer-change"
    const val VIEWER_FILE = "code-viewer-file"
    const val NARROW_CONVERSATION = "code-narrow-conversation"
    const val NARROW_FILES = "code-narrow-files"
    const val MODES = "code-modes"
    const val MORE = "code-more"
    const val MORE_CHOICES = "code-more-choices"
    /** More with Advanced open; `code-more` has it closed. */
    const val MORE_ADVANCED = "code-more-advanced"
    /**
     * An older computer's More panel (Helper, Conversation and Git), kept from before the
     * redesign so the phone keeps working with it. Not rewritten by the harness.
     */
    const val MORE_OLDER = "code-more-older"

    fun observed(name: String): InspectResult {
        val text = checkNotNull(CodeFixtures::class.java.getResource("/fixtures/code/$name.json")) { "$name.json is missing" }.readText()
        return checkNotNull(parseInspect(Json.parseToJsonElement(text))) { "$name.json is not an observation" }
    }
}
