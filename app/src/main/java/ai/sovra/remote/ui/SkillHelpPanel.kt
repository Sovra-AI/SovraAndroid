package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.Skill
import ai.sovra.remote.protocol.availableExamples
import ai.sovra.remote.protocol.exampleLabel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

/** A local guide in Chat. Reading and filling an example never submit a message. */
@Composable
internal fun SkillHelpPanel(
    store: RemoteStore,
    name: String,
    skills: List<Skill>?,
    failed: Boolean,
    canFill: Boolean,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onFill: (String) -> Unit,
) {
    val skill = skills?.firstOrNull { it.name == name }
    val groups = name == "groups"
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SText(if (groups) "Sovra Groups" else skill?.title ?: "Skill help",
                Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle)
            SButton("Close", onClose, variant = ButtonVariant.Ghost, compact = true, says = "Close skill help")
        }
        if (skill == null) {
            if (skills == null && !failed) SText("Getting skills from your computer…")
            else {
                SText("Couldn’t find this skill. Check that it’s enabled in Sovra on your computer.")
                SButton("Try again", onRetry)
            }
            return@Column
        }
        if (groups) {
            var summary by remember(skill) { mutableStateOf<String?>(null) }
            LaunchedEffect(skill) {
                summary = if (skill.help.isBlank()) null else store.groupSummary()
                if (summary == null) summary = "Open Groups to see which groups you’ve joined on this computer."
            }
            Card(Modifier.fillMaxWidth()) {
                SText(summary ?: "Checking your Sovra groups…", style = Type.label)
                if (!skill.help.contains("WhatsApp")) SText("WhatsApp and Telegram are separate. Name the app to ask about its chats.", style = Type.caption, tone = TextTone.Secondary)
            }
        }
        SText(skill.help.ifBlank { skill.description })
        val examples = skill.availableExamples(skills)
        if (examples.isNotEmpty()) {
            SText(if (canFill) "Tap an example to fill the message. Review it before you send."
                  else "Your draft is still here. Clear it to try an example.",
                tone = TextTone.Secondary, style = Type.caption)
            examples.forEach { example ->
                val label = exampleLabel(example, skills)
                SButton(label, { onFill(example) }, Modifier.fillMaxWidth(), enabled = canFill, hint = "Fill message with $example")
            }
        } else {
            SText("Add details below or update Sovra on your computer to see examples.", tone = TextTone.Secondary)
        }
    }
}
