/*
 * Code's More sheet, laid out like the computer's More panel: the agent's name (tap to
 * rename) with its folder and a close button, "How it works" as uniform rows, "Saving your
 * work" in plain words, "Advanced" folded away, and Archive set apart with what it does.
 * Every row presses the computer's own control; the grouping is `codeMore` in protocol/.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.ARCHIVE_SESSION
import ai.sovra.remote.protocol.ARCHIVE_KEEPS
import ai.sovra.remote.protocol.ADVANCED_HINT
import ai.sovra.remote.protocol.MORE_ARCHIVE
import ai.sovra.remote.protocol.CODE_MODELS
import ai.sovra.remote.protocol.CodeComposer
import ai.sovra.remote.protocol.CodeMore
import ai.sovra.remote.protocol.MORE_ADVANCED
import ai.sovra.remote.protocol.MORE_HOW
import ai.sovra.remote.protocol.MORE_SAVING
import ai.sovra.remote.protocol.ModelChoices
import ai.sovra.remote.protocol.MoreItem
import ai.sovra.remote.protocol.ROW_STYLE
import ai.sovra.remote.protocol.ROW_WHO
import ai.sovra.remote.protocol.chooseCodeHelper
import ai.sovra.remote.protocol.codeHelpers
import ai.sovra.remote.protocol.SAVE_CHECKPOINT
import ai.sovra.remote.protocol.STYLE_MEANING
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.chooseInCode
import ai.sovra.remote.protocol.closePickerInCode
import ai.sovra.remote.protocol.fillInCode
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.tidyLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

private const val NOT_NOW = "Not available right now"

/** The one gap between rows, everywhere in the sheet: no reserved blank space. */
private val ROW_GAP = Space.small

private data class Picking(val setting: MoreItem.Setting, val session: String?)

@Composable
internal fun CodeMoreSheet(
    store: RemoteStore,
    sheet: CodeMore,
    models: ModelChoices?,
    composer: CodeComposer?,
    session: String?,
    /** The agent's name when the computer does not say it in More: the open project. */
    fallbackName: String?,
    busy: Boolean,
    press: (UiElement) -> Unit,
    onClose: () -> Unit,
) {
    val p = LocalPalette.current
    // Which picker is asking for a choice here, by the computer's target.
    var picking by remember(session) { mutableStateOf<Picking?>(null) }
    val pick: (MoreItem.Setting?) -> Unit = { item -> picking = item?.let { Picking(it, session) } }
    var asking by remember { mutableStateOf(false) }
    var localAdvanced by rememberSaveable { mutableStateOf(false) }
    // The computer's own Advanced says it is open as `checked` (or `expanded`); a phone-only fold is kept here.
    val advancedOpen = sheet.advancedToggle?.let { it.checked == true || it.expanded == true } ?: localAdvanced
    val name = sheet.name ?: fallbackName ?: "This session"

    val closeChooser: () -> Unit = {
        val local = picking?.setting?.name == ROW_WHO
        picking = null
        if (!local) store.launch { store.perform { closePickerInCode(it) } }
    }
    // How much it asks shares the choices of the button under the message box.
    val modeButton = composer?.modeButton
    val modesOpen = composer?.modes?.isNotEmpty() == true
    val toggleAsking: () -> Unit = {
        val opening = !asking
        asking = opening
        if (modeButton != null && opening != modesOpen) press(modeButton)
    }
    val close: () -> Unit = {
        if (picking != null) closeChooser()
        if (asking && modesOpen && modeButton != null) press(modeButton)
        asking = false
        onClose()
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Header(name, sheet.rename, busy, press, close)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.compact),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP),
        ) {
            // Long paths and goals scroll with the sheet, keeping Close and Rename reachable.
            sheet.folder?.let { SText(it, style = Type.caption, tone = TextTone.Muted) }
            if (sheet.renaming.isNotEmpty()) Renaming(store, sheet.renaming, name, busy, press)

            if (sheet.how.isNotEmpty()) {
                SectionTitle(MORE_HOW, "code-more-how")
                sheet.how.forEach { item ->
                    Item(
                        store, item, busy, press,
                        picking = picking, onPick = pick,
                        onCancelPick = closeChooser,
                        models = models,
                        asking = asking, composer = composer, onAsk = toggleAsking,
                        onChose = { asking = false },
                    )
                }
            }

            if (sheet.saving.isNotEmpty() || sheet.savingStatus != null) {
                SectionTitle(MORE_SAVING, "code-more-saving-work")
                sheet.savingStatus?.let { status ->
                    val files = sheet.savingFiles
                    if (files != null) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = Layout.control)
                                .clickable(enabled = !busy, role = Role.Button, onClickLabel = "Show which files") { press(files) }
                                .padding(horizontal = Space.compact),
                            verticalAlignment = Alignment.CenterVertically,
                        ) { SText(status, Modifier.weight(1f), tone = TextTone.Link) }
                    } else {
                        SText(status, Modifier.padding(horizontal = Space.compact), tone = TextTone.Secondary)
                    }
                }
                sheet.saving.forEach { item ->
                    val primary = item is MoreItem.Button && item.label == SAVE_CHECKPOINT
                    Item(store, item, busy, press, picking, pick, closeChooser, models, asking, composer, toggleAsking, { asking = false }, primary = primary)
                }
            }

            if (sheet.advanced.isNotEmpty() || sheet.advancedToggle != null) {
                AdvancedTitle(advancedOpen, busy) {
                    val toggle = sheet.advancedToggle
                    if (toggle != null) press(toggle) else localAdvanced = !localAdvanced
                }
                if (!advancedOpen) SText(ADVANCED_HINT, Modifier.padding(horizontal = Space.compact), style = Type.caption, tone = TextTone.Muted)
                if (advancedOpen) sheet.advanced.forEach { item ->
                    Item(store, item, busy, press, picking, pick, closeChooser, models, asking, composer, toggleAsking, { asking = false })
                }
            }

            sheet.archive?.let { archive ->
                Box(Modifier.fillMaxWidth().padding(top = Space.small).height(1.dp).background(p.border))
                SectionTitle(MORE_ARCHIVE, "code-more-archive")
                Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                    SButton(
                        ARCHIVE_SESSION, { press(archive) }, Modifier.fillMaxWidth(),
                        variant = ButtonVariant.Ghost, enabled = !busy && archive.disabled != true,
                        whyNot = NOT_NOW,
                    )
                    SText(ARCHIVE_KEEPS, Modifier.padding(horizontal = Space.compact), style = Type.caption, tone = TextTone.Muted)
                }
            }
        }
    }
}

/** The agent's name (tap to rename) and the close button at the far end. */
@Composable
private fun Header(name: String, rename: UiElement?, busy: Boolean, press: (UiElement) -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
        val canRename = rename != null && !busy && rename.disabled != true
        Column(
            Modifier
                .weight(1f)
                .heightIn(min = Layout.control)
                .clip(RoundedCornerShape(Radius.button))
                .clickable(enabled = canRename, role = Role.Button, onClickLabel = "Rename") { rename?.let(press) }
                .semantics(mergeDescendants = true) {
                    heading()
                    if (rename != null) customActions = listOf(CustomAccessibilityAction("Rename") { if (canRename) press(rename); canRename })
                }
                .padding(horizontal = Space.compact, vertical = Space.compact),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                SText(name, Modifier.weight(1f, fill = false), style = Type.sectionTitle)
                if (rename != null) SIcon(SovraIcons.Compose, null, tint = p.link, size = 16.dp)
            }
        }
        IconAction(SovraIcons.Close, "Close More", onClose)
    }
}

/** [id] is the computer's own id for the section, so tests find the same section on both. */
@Composable
private fun SectionTitle(text: String, id: String) {
    SText(text, Modifier.testTag(id).padding(top = Space.small, start = Space.compact).semantics { heading() }, style = Type.label, tone = TextTone.Secondary)
}

/** Advanced: one tap opens it; it says whether it is open. */
@Composable
private fun AdvancedTitle(open: Boolean, busy: Boolean, onToggle: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("code-more-advanced")
            .padding(top = Space.small)
            .heightIn(min = Layout.control)
            .clip(RoundedCornerShape(Radius.button))
            .clickable(enabled = !busy, role = Role.Button, onClickLabel = if (open) "Hide advanced choices" else "Show advanced choices", onClick = onToggle)
            .semantics(mergeDescendants = true) {
                heading()
                stateDescription = if (open) "Open" else "Closed"
            }
            .padding(horizontal = Space.compact),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SText(MORE_ADVANCED, Modifier.weight(1f), style = Type.label, tone = TextTone.Secondary)
        SIcon(SovraIcons.Chevron, null, Modifier.rotate(if (open) 270f else 90f), tint = p.link, size = 18.dp)
    }
}

@Composable
private fun Item(
    store: RemoteStore,
    item: MoreItem,
    busy: Boolean,
    press: (UiElement) -> Unit,
    picking: Picking?,
    onPick: (MoreItem.Setting?) -> Unit,
    onCancelPick: () -> Unit,
    models: ModelChoices?,
    asking: Boolean,
    composer: CodeComposer?,
    onAsk: () -> Unit,
    onChose: () -> Unit,
    primary: Boolean = false,
) {
    val p = LocalPalette.current
    when (item) {
        is MoreItem.Setting -> {
            val element = item.element
            val modelList = models?.takeIf { item.model && (it.opener != null || it.open) }
            val modes = composer?.takeIf { item.asks && it.modeButton != null }
            val tap: (() -> Unit)? = when {
                modelList != null -> { { if (!modelList.open) modelList.opener?.let(press) } }
                modes != null -> onAsk
                element != null && element.disabled != true -> { { onPick(item) } }
                else -> null
            }
            SettingRow(item.name, item.value, item.caption, if (busy) null else tap, meaning = STYLE_MEANING.takeIf { item.name == ROW_STYLE })
            when {
                modelList != null && modelList.open -> ModelChoiceCard(store, modelList, CODE_MODELS, busy)
                modes != null && asking -> AskChoices(modes, busy, press, onAsk, onChose)
                element != null && picking != null && picking.setting.element?.ref() == element.ref() ->
                    TypeChoice(store, item, picking.session, busy, onDone = { onPick(null) }, onCancel = onCancelPick)
            }
        }
        is MoreItem.Button -> {
            val off = item.element.disabled == true
            SButton(
                tidyLabel(item.label), { press(item.element) }, Modifier.fillMaxWidth(),
                variant = if (primary) ButtonVariant.Primary else ButtonVariant.Secondary,
                enabled = !busy && !off, whyNot = NOT_NOW,
            )
        }
        is MoreItem.Toggle -> {
            val label = item.element.label?.trim().orEmpty()
            Row(
                Modifier.fillMaxWidth().heightIn(min = Layout.control)
                    .clickable(enabled = !busy && item.element.disabled != true, role = Role.Switch, onClickLabel = label) { press(item.element) }
                    .padding(horizontal = Space.compact),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SText(label, Modifier.weight(1f), style = Type.label)
                Switch(item.on, null, enabled = !busy && item.element.disabled != true, colors = SwitchDefaults.colors(checkedTrackColor = p.primary, uncheckedTrackColor = p.hover))
            }
        }
        is MoreItem.Field -> FieldRow(store, item, busy)
        is MoreItem.Note -> SText(item.text, Modifier.padding(horizontal = Space.compact), style = Type.caption, tone = TextTone.Secondary)
    }
}

/**
 * One labelled setting: its name, what it is set to, and anything the computer says about
 * when a change takes hold, right under it. Every row is the same height and spacing.
 */
@Composable
private fun SettingRow(name: String, value: String?, caption: String?, onTap: (() -> Unit)?, meaning: String? = null) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control + 8.dp)
                .clip(shape)
                .background(p.surface)
                .border(1.dp, p.border, shape)
                .then(if (onTap != null) Modifier.clickable(role = Role.Button, onClickLabel = "Change $name", onClick = onTap) else Modifier)
                .semantics(mergeDescendants = true) {}
                .padding(horizontal = Space.medium, vertical = Space.small),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                SText(name, style = Type.caption, tone = TextTone.Secondary)
                SText(value ?: "Tap to choose", style = Type.label)
                meaning?.let { SText(it, style = Type.caption, tone = TextTone.Muted) }
            }
            if (onTap != null) SIcon(SovraIcons.Chevron, null, Modifier.rotate(90f), tint = p.link, size = 18.dp)
        }
        caption?.let { SText(it, Modifier.padding(horizontal = Space.small), style = Type.caption, tone = TextTone.Muted) }
    }
}

/** The same choices as the button under the message box, each with its one-line meaning. */
@Composable
private fun AskChoices(composer: CodeComposer, busy: Boolean, press: (UiElement) -> Unit, onClose: () -> Unit, onChose: () -> Unit) {
    val p = LocalPalette.current
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SText("How much may the helper do without asking?", Modifier.weight(1f).semantics { heading() }, style = Type.label)
            IconAction(SovraIcons.Close, "Close the choices", onClose, size = Layout.compactControl)
        }
        if (composer.modes.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                CircularProgressIndicator(Modifier.size(16.dp), color = p.ring, strokeWidth = 2.dp)
                SText("Getting the choices from your computer…", style = Type.caption, tone = TextTone.Secondary)
            }
        }
        composer.modes.forEach { choice ->
            val shape = RoundedCornerShape(Radius.button)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Layout.control)
                    .clip(shape)
                    .background(if (choice.chosen) p.selection else Color.Transparent)
                    .clickable(enabled = !busy, role = Role.RadioButton, onClickLabel = "Choose ${choice.label}") {
                        // Pressing a choice closes the list on the computer too.
                        onChose()
                        press(choice.element)
                    }
                    .padding(horizontal = 12.dp, vertical = Space.snug),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                Column(Modifier.weight(1f)) {
                    SText(choice.label, style = Type.label)
                    choice.meaning?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
                }
                if (choice.chosen) SIcon(SovraIcons.Check, "Chosen", tint = p.link, size = 18.dp)
            }
        }
    }
}

/** Helpers use an addressed request. Other pickers still use the computer’s search box. */
@Composable
private fun TypeChoice(store: RemoteStore, setting: MoreItem.Setting, session: String?, busy: Boolean, onDone: () -> Unit, onCancel: () -> Unit) {
    val element = setting.element ?: return
    if (setting.name == ROW_WHO) {
        val agents by store.agents.state.collectAsState()
        val board = agents.board
        if (board == null || session.isNullOrBlank() || board.helpers.isEmpty()) {
            Card {
                SText("Choose the helper on your computer, or update Sovra there.", tone = TextTone.Secondary)
                SButton("Cancel", onDone, variant = ButtonVariant.Ghost)
            }
        } else {
            val choices = board.codeHelpers()
            Card {
                if (choices.isEmpty()) SText("Choose a helper on your computer.", tone = TextTone.Secondary)
                choices.forEach { helper ->
                    val current = helper.name == setting.value
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = Layout.control).clip(RoundedCornerShape(Radius.button))
                            .clickable(enabled = !busy && !board.loading && element.disabled != true, role = Role.RadioButton) {
                                onDone()
                                if (!current) {
                                    store.launch { store.perform { chooseCodeHelper(it, element.ref(), helper, session) } }
                                }
                            }
                            .semantics { selected = current }
                            .padding(horizontal = Space.medium, vertical = Space.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SText(helper.name, Modifier.weight(1f), style = Type.label)
                        if (current) SIcon(SovraIcons.Check, "Chosen", tint = LocalPalette.current.link, size = 18.dp)
                    }
                }
                SButton("Cancel", onDone, variant = ButtonVariant.Ghost)
            }
        }
        return
    }
    var words by rememberSaveable(element.target) { mutableStateOf("") }
    val choose: () -> Unit = {
        val text = words
        if (text.isNotBlank()) {
            words = ""
            onDone()
            store.launch { store.perform { chooseInCode(it, element.ref(), text) } }
        }
    }
    Card {
        SText("Type the choice you want, or the start of it. The list of choices is open on your computer.", style = Type.caption, tone = TextTone.Secondary)
        SearchBox(words, { words = it }, "For example: ${setting.value ?: "the name"}", onSearch = choose)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            SButton("Cancel", onCancel, Modifier.weight(1f), variant = ButtonVariant.Ghost)
            SButton("Choose", choose, Modifier.weight(1f), variant = ButtonVariant.Primary, enabled = !busy && words.isNotBlank())
        }
    }
}

/** The name box the computer shows after Rename, with its own Save name and Cancel. */
@Composable
private fun Renaming(store: RemoteStore, items: List<MoreItem>, name: String, busy: Boolean, press: (UiElement) -> Unit) {
    val field = items.filterIsInstance<MoreItem.Field>().firstOrNull()?.element
    val save = items.filterIsInstance<MoreItem.Button>().firstOrNull { it.label == "Save name" }?.element
    val cancel = items.filterIsInstance<MoreItem.Button>().firstOrNull { it.label == "Cancel" }?.element
    var words by rememberSaveable(field?.target) { mutableStateOf(name) }
    Card {
        SText("Rename", Modifier.semantics { heading() }, style = Type.label)
        if (field != null) SearchBox(words, { words = it }, "A name for this session", icon = SovraIcons.Compose, clearLabel = "Clear the name")
        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            cancel?.let { SButton("Cancel", { press(it) }, Modifier.weight(1f), variant = ButtonVariant.Ghost, enabled = !busy) }
            if (field != null && save != null) {
                SButton(
                    "Save name",
                    { val text = words; store.launch { store.perform { fillInCode(it, field.ref(), text, save.ref()) } } },
                    Modifier.weight(1f), variant = ButtonVariant.Primary, enabled = !busy && words.isNotBlank(),
                )
            }
        }
    }
}

/** Any other box in More (what changed, a name for a try): typed here, then its button is pressed. */
@Composable
private fun FieldRow(store: RemoteStore, field: MoreItem.Field, busy: Boolean) {
    val element = field.element
    val label = element.label?.trim().orEmpty()
    val submit = field.submit
    var words by rememberSaveable(element.target) { mutableStateOf("") }
    Card {
        SText(label.ifEmpty { "Write here" }, style = Type.label)
        SearchBox(words, { words = it }, label.ifEmpty { "Write here" }, Modifier.fillMaxWidth(), icon = SovraIcons.Keyboard, clearLabel = "Clear")
        SButton(
            submit?.let { tidyLabel(it.label) } ?: "Type it on your computer",
            {
                val text = words
                store.launch { if (store.perform { fillInCode(it, element.ref(), text, submit?.element?.ref()) }) words = "" }
            },
            Modifier.fillMaxWidth(), variant = ButtonVariant.Primary,
            // The computer may only allow its button once the box has words: it is checked after typing.
            enabled = !busy && words.isNotBlank(),
        )
    }
}
