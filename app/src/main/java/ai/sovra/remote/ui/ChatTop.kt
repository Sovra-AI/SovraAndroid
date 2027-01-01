/*
 * What floats over the conversation on a phone, in place of a bar: the bird, New chat, and
 * between them a few words only when something needs the person or the connection is gone.
 * The buttons slip away while the person reads down and come back on the way up.
 */
package ai.sovra.remote.ui

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.offset

/**
 * Whether reading has sent the buttons away. Fed only by the person's own scrolling, never by
 * the list following a new answer. [step] is how far one way counts as meaning it, so a finger
 * that trembles does not make them flicker.
 */
class ReadingScroll(private val step: Float) {
    var away = false
        private set
    private var travelled = 0f

    /** @param dy how far the words moved: below zero while reading on, above zero on the way back up. */
    fun moved(dy: Float) {
        if (dy == 0f) return
        travelled = if ((dy < 0) == (travelled < 0)) travelled + dy else dy
        if (travelled <= -step) away = true
        if (travelled >= step) away = false
    }
}

/** What the conversation and the buttons over it know of each other. Lives as long as the screen. */
@Stable
class ChatTopState(step: Float) : NestedScrollConnection {
    private val scroll = ReadingScroll(step)
    private var away by mutableStateOf(false)

    /** Nothing above the first message is hidden. Also true for whatever is no list of messages. */
    var atTop by mutableStateOf(true)

    /** The empty chat is shown. Null until the chat has said so, so that nothing is told twice for a moment. */
    var empty by mutableStateOf<Boolean?>(null)

    /** Something was said in this chat. */
    var begun by mutableStateOf(false)

    val readingOn get() = away && !atTop && empty != true

    /** The status bar, all that [ChatTop] takes, and how much of that is there now, from 0 to 1. */
    internal var inset by mutableStateOf(0.dp)
    internal var tall by mutableStateOf(0.dp)
    internal var there: State<Float> by mutableStateOf(mutableFloatStateOf(1f))

    /**
     * How far down the words of the page fade: behind the status bar, and behind the buttons while
     * they are there. What rests under the buttons is not touched. To be read while drawing.
     */
    fun fade(): Dp = lerp(inset, maxOf(inset, tall - Layout.glassGap), there.value)

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        scroll.moved(consumed.y)
        away = scroll.away
        return Offset.Zero
    }
}

/**
 * Somebody finds their way with a screen reader or a keyboard now. What they look for must not
 * move away. A keyboard that is only connected does not count, using it does.
 */
@Composable
fun rememberAssisted(): Boolean {
    val manager = LocalContext.current.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
    var reader by remember { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { reader = it }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return reader || LocalInputModeManager.current.inputMode == InputMode.Keyboard
}

/**
 * The two round buttons and what stands with them, over the conversation.
 *
 * @param stay something here must not go away: it needs the person, or they could not find it again.
 * @param buttons there is room for the two buttons. Not with a keyboard in a very low window, where
 *   only the words that somebody must read are left: the pill, the project's bar and a notice.
 * @param inset the status bar, which the conversation runs under.
 * @param onRoom how much of the top all of this takes, nothing if there is nothing to show: the
 *   conversation leaves that free while it rests.
 * @param pill between the buttons, or under them when its words need more room. Usually null.
 * @param below under the buttons and going with them: the project's bar, a notice.
 */
@Composable
fun ChatTop(
    top: ChatTopState, stay: Boolean, buttons: Boolean, inset: Dp, onRoom: (Dp) -> Unit,
    bird: @Composable () -> Unit, newChat: @Composable (Boolean) -> Unit, pill: (@Composable () -> Unit)?,
    below: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val shown = stay || !top.readingOn
    // "Remove animations" ends this at once: they are there or they are not.
    val there = animateFloatAsState(if (shown) 1f else 0f, tween(180), label = "chat buttons")
    val drawn by remember { derivedStateOf { there.value > 0f } }
    SideEffect {
        top.inset = inset
        top.there = there
    }
    Box(Modifier.fillMaxSize()) {
        // While they are away nothing here can be tapped, focused or read aloud.
        if (shown || drawn) Column(
            Modifier
                .fillMaxWidth()
                .dismissKeyboardOnTap()
                .graphicsLayer {
                    alpha = there.value
                    translationY = (there.value - 1f) * 24.dp.toPx()
                }
                .onSizeChanged {
                    top.tall = with(density) { it.height.toDp() }
                    onRoom(top.tall)
                }
                .semantics { isTraversalGroup = true; traversalIndex = -1f }
                .roomAround(top = inset + Space.small, bottom = Layout.glassGap),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            if (buttons) ButtonsAndPill(bird, { newChat(shown) }, pill)
            else if (pill != null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { pill() }
            below()
        }
    }
}

/** A padding, but none round nothing: an empty top takes no room from the conversation. */
private fun Modifier.roomAround(top: Dp, bottom: Dp) = layout { content, bounds ->
    val over = top.roundToPx()
    val around = over + bottom.roundToPx()
    val it = content.measure(bounds.offset(vertical = -around))
    layout(it.width, if (it.height == 0) 0 else it.height + around) { it.place(0, over) }
}

/** The buttons in the corners; the pill in the middle while its words fit there on one line, or else under them. */
@Composable
private fun ButtonsAndPill(bird: @Composable () -> Unit, newChat: @Composable () -> Unit, pill: (@Composable () -> Unit)?) =
    Layout(contents = listOf(bird, newChat, pill ?: {}), modifier = Modifier.fillMaxWidth()) { (birds, news, pills), bounds ->
        val loose = bounds.copy(minWidth = 0, minHeight = 0)
        val left = birds.map { it.measure(loose) }
        val right = news.map { it.measure(loose) }
        val gap = Space.small.roundToPx()
        val leftWidth = left.sumOf { it.width }
        val rightWidth = right.sumOf { it.width }
        val row = (left + right).maxOfOrNull { it.height } ?: 0
        val between = (bounds.maxWidth - leftWidth - rightWidth - gap * 2).coerceAtLeast(0)
        val under = pills.any { it.maxIntrinsicWidth(row) > between }
        val words = pills.map { it.measure(loose.copy(maxWidth = if (under) bounds.maxWidth else between)) }
        val height = if (under) row + gap + words.maxOf { it.height } else maxOf(row, words.maxOfOrNull { it.height } ?: 0)
        layout(bounds.maxWidth, height) {
            left.forEach { it.placeRelative(0, 0) }
            right.forEach { it.placeRelative(bounds.maxWidth - it.width, 0) }
            words.forEach {
                if (under) it.placeRelative((bounds.maxWidth - it.width) / 2, row + gap)
                else it.placeRelative(leftWidth + gap + (between - it.width) / 2, (height - it.height) / 2)
            }
        }
    }

/**
 * A few words and the one thing to do about them. [onHide] puts them away without doing it.
 *
 * @param aloud read out when it comes up and when its words change. Not for words that go back
 *   and forth by themselves: whoever cannot see them would hear them again and again.
 */
@Composable
fun TopPill(words: String, action: String?, onAction: () -> Unit, busy: Boolean = false, aloud: Boolean = true, onHide: (() -> Unit)? = null) {
    val p = LocalPalette.current
    // Large words need the whole width to be read to their end, so what to do about them stands under them.
    val under = action != null && !busy && LocalDensity.current.fontScale >= 1.5f
    val pill = Modifier
        .heightIn(min = Layout.control)
        .glass(RoundedCornerShape(Radius.field))
        // Said without the person being led to it.
        .semantics { if (aloud) liveRegion = LiveRegionMode.Polite }
        .padding(start = Space.medium, end = if (onHide == null && action == null) Space.medium else 0.dp)
    val buttons = @Composable {
        if (action != null) Box(
            Modifier
                .heightIn(min = Layout.control)
                .widthIn(min = Layout.control)
                .clip(RoundedCornerShape(Radius.field))
                .clickable(role = Role.Button, onClickLabel = action, onClick = onAction)
                .semantics { contentDescription = "$action, $words" }
                .padding(start = 10.dp, end = if (onHide == null) Space.medium else 10.dp),
            contentAlignment = Alignment.Center,
        ) { SText(action, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = p.glassLink)) }
        if (onHide != null) IconAction(SovraIcons.Close, "Hide this", onHide, tint = p.glassQuiet, size = Layout.control)
    }
    if (under) Column(pill, horizontalAlignment = Alignment.End) {
        SText(words, Modifier.padding(top = Space.small, end = Space.medium), maxLines = 3)
        Row(verticalAlignment = Alignment.CenterVertically) { buttons() }
    } else Row(pill, verticalAlignment = Alignment.CenterVertically) {
        if (busy) CircularProgressIndicator(Modifier.padding(end = Space.small).size(16.dp), color = p.glassLink, strokeWidth = 2.dp)
        SText(words, Modifier.weight(1f, fill = false).padding(vertical = Space.small), maxLines = 3)
        buttons()
    }
}
