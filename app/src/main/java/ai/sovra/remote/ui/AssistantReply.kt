package ai.sovra.remote.ui

import ai.sovra.remote.protocol.documentAnswer
import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

@Composable
internal fun AssistantReply(text: String, speaker: String) {
    val answer = remember(text) { documentAnswer(text) }
    val body = answer?.body ?: text
    Box(Modifier.semantics(mergeDescendants = true) { contentDescription = "$speaker: $body" }) {
        Markdown(body)
    }
    if (answer == null) return
    Card(Modifier.fillMaxWidth()) {
        SText("Document references", Modifier.semantics { heading() }, style = Type.label)
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                for (reference in answer.references) {
                    Row(
                        Modifier.fillMaxWidth().clearAndSetSemantics {
                            contentDescription = "Reference ${reference.number}, ${reference.path}, ${reference.lines}"
                        },
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        SText("[${reference.number}]", style = Type.label)
                        Column(Modifier.weight(1f)) {
                            SText(reference.path)
                            SText(reference.lines, tone = TextTone.Secondary)
                        }
                    }
                }
                answer.note?.let { SText(it, tone = TextTone.Secondary) }
            }
        }
        if (!text.contains("sovra://remote-control?", ignoreCase = true)) CopyDocumentAnswer(text)
    }
}

@Composable
private fun CopyDocumentAnswer(text: String) {
    val context = LocalContext.current
    var outcome by remember(text) { mutableStateOf<Boolean?>(null) }
    SButton(if (outcome == true) "Copied" else "Copy answer and references", {
        outcome = try {
            val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
            val clip = ClipData.newPlainText("Sovra answer and references", text)
            // Avoid showing project details in Android's clipboard preview.
            clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            clipboard.setPrimaryClip(clip)
            true
        } catch (_: RuntimeException) {
            // A large reply can exceed the clipboard's binder transaction size.
            false
        }
    }, variant = ButtonVariant.Ghost, compact = true)
    if (outcome == false) SText("Couldn’t copy the whole answer. Select a smaller part and copy it.", tone = TextTone.Warning)
}
