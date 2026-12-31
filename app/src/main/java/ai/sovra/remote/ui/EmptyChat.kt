/*
 * A new chat, before the first word: a greeting, one thing Sovra can do said by the bird in
 * large words, and three quiet ways to begin. If something waits for the person the bird says
 * that first. Nothing here sends anything, and nothing changes by itself. The hints and their
 * order are in `data/Hints.kt`.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.ForYou
import ai.sovra.remote.data.Hint
import ai.sovra.remote.data.Starter
import ai.sovra.remote.data.greeting
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalTime

private const val TRY_IT = "Try it"
private const val SOMETHING_ELSE = "Something else"

/**
 * How large Sovra speaks and how large the bird is, largest first. The last one is for where not
 * everything has room: it leaves the greeting out, so that what is said and **Try it** are in view
 * before anybody scrolls, also at 200% text in a window of 320 by 640 dp.
 */
private enum class Speaking(
    val style: TextStyle, val bird: Dp, val pad: Dp = 24.dp, val overButtons: Dp = 20.dp,
    /** Under the greeting and under the bird. */
    val around: Dp = 14.dp,
    val greets: Boolean = true,
) {
    Large(Type.speech, 60.dp),
    Medium(Type.speechMedium, 44.dp),
    Small(Type.speechSmall, 36.dp),
    Tight(Type.speechLeast, 28.dp, pad = Space.medium, overButtons = 12.dp, around = Space.small),
    Least(Type.speechLeast, 28.dp, pad = Space.medium, overButtons = 12.dp, around = Space.small, greets = false),
}

private val BUTTON_PAD = 24.dp
private val BUBBLE_FOOT = 16.dp
private val OVER_BIRD = 8.dp

/**
 * @param chat which chat this is. It comes in once, and not again when the phone is turned.
 * @param hint what Sovra says. Null when nothing it could say works here: then there is no
 *   bubble, only the greeting and the ways to begin.
 * @param forYou what waits for the person; said in place of the hint.
 * @param enabled the message box can be used now.
 * @param topRoom what floats above and must not be over the words.
 * @param endRoom the same at the bottom: the message box and the tabs.
 * @param low at the bottom, near the thumb and the message box, as on a phone. Otherwise in the middle.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmptyChat(
    chat: String, hint: Hint?, forYou: ForYou?, enabled: Boolean, topRoom: Dp, endRoom: () -> Dp, low: Boolean,
    onDraft: (String) -> Unit, onNext: () -> Unit, onAnswer: () -> Unit, onLater: () -> Unit,
) {
    val p = LocalPalette.current
    var came by rememberSaveable(chat) { mutableStateOf(false) }
    val coming = remember(chat) { Animatable(if (came) 1f else 0f) }
    LaunchedEffect(chat) {
        came = true
        coming.animateTo(1f, tween(300))
    }
    val says = forYou?.says ?: hint?.says
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val hello = remember(chat) { greeting(LocalTime.now().hour) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val under = endRoom()
        val room = maxHeight - topRoom - under
        // Measured once and then only compared: the room changes on every frame while the keyboard comes or goes.
        // It suits the longest hint there is, so nothing changes its size or its place when another is
        // said, or when the computer says which skills are off.
        val needed = remember(maxWidth, density, measurer, forYou?.says) {
            val words = Hint.entries.map { it.says } + listOfNotNull(forYou?.says)
            Speaking.entries.map { size -> lazy(LazyThreadSafetyMode.NONE) { measurer.heightNeeded(size, words, density, maxWidth) } }
        }
        val speaking = Speaking.entries[largestThatFits(needed.size, room) { needed[it].value }]
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(top = topRoom, bottom = under)
                .graphicsLayer {
                    alpha = coming.value
                    translationY = (1f - coming.value) * 12.dp.toPx()
                },
            verticalArrangement = if (low) Arrangement.Bottom else Arrangement.Center,
        ) {
            if (speaking.greets || says == null) SText(hello, Modifier.padding(start = Space.compact, bottom = speaking.around), style = Type.greeting, tone = TextTone.Secondary)
            if (says != null) Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = Radius.bubble, topEnd = Radius.bubble, bottomEnd = Radius.bubble, bottomStart = Radius.tail))
                    .background(p.speech)
                    .padding(start = speaking.pad, end = speaking.pad, top = speaking.pad, bottom = BUBBLE_FOOT),
                verticalArrangement = Arrangement.spacedBy(speaking.overButtons),
            ) {
                // Ordinary words: what changes on asking is read when the person goes to it, not called out.
                SText(says, style = speaking.style.copy(color = p.speechText))
                // The same two buttons whatever is said, so the finger and the reader stay on theirs.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    SpeechButton(forYou?.action ?: TRY_IT, null, filled = true, enabled = enabled || forYou != null) {
                        if (forYou != null) onAnswer() else hint?.let { onDraft(it.draft) }
                    }
                    SpeechButton(if (forYou != null) LATER else SOMETHING_ELSE, SovraIcons.Turn.takeIf { forYou == null }, filled = false, enabled = true) {
                        if (forYou != null) onLater() else onNext()
                    }
                }
            }
            if (says != null) NoddingBird(speaking.bird, says, Modifier.padding(start = Space.hair, top = OVER_BIRD, bottom = speaking.around))
            Starter.entries.forEach { starter ->
                StarterRow(starter.label, starter.icon(), enabled) { onDraft(starter.draft) }
            }
        }
    }
}

private const val LATER = "Later"

private fun Starter.icon() = when (this) {
    Starter.Week -> SovraIcons.Calendar
    Starter.Email -> SovraIcons.Mail
    Starter.Document -> SovraIcons.Document
}

/**
 * Which of [count] sizes, largest first, to use in [room]. The smallest when none fits: then it
 * scrolls. Asks for the height of a size only when every larger one is too tall.
 */
internal fun largestThatFits(count: Int, room: Dp, needed: (Int) -> Dp): Int =
    (0 until count).firstOrNull { needed(it) <= room } ?: (count - 1)

/** The height that has everything in view at this size, for the longest thing that can be said here. */
private fun TextMeasurer.heightNeeded(speaking: Speaking, words: List<String>, density: Density, width: Dp): Dp = with(density) {
    fun height(text: String, style: TextStyle, width: Dp) =
        measure(text, style, constraints = Constraints(maxWidth = width.roundToPx().coerceAtLeast(1)), density = density).size.height.toDp()
    val inside = width - speaking.pad * 2
    val hello = if (speaking.greets) height("A", Type.greeting, inside) + speaking.around else 0.dp
    val buttons = measure(TRY_IT, Type.label, density = density).size.width.toDp() + 48.dp + Space.small +
        measure(SOMETHING_ELSE, Type.label, density = density).size.width.toDp() + 60.dp
    val said = words.maxOfOrNull { height(it, speaking.style, inside) } ?: 0.dp
    val line = height("A", Type.label, inside) + Space.medium
    val button = maxOf(Layout.control, line)
    val starter = maxOf(Layout.control, height("A", Type.body, inside) + Space.medium)
    hello + speaking.pad + said + speaking.overButtons + (if (buttons > inside) button * 2 + Space.small else button) + BUBBLE_FOOT +
        OVER_BIRD + speaking.bird + speaking.around + starter * Starter.entries.size
}

/** In the bubble's own two colours: the one to press has them the other way round. */
@Composable
private fun SpeechButton(label: String, icon: ImageVector?, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val ink = if (filled) p.speech else p.speechText
    Row(
        Modifier
            .heightIn(min = Layout.control)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(Radius.field))
            .background(if (filled) p.speechText else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = if (icon != null) 12.dp else BUTTON_PAD, end = if (filled) BUTTON_PAD else Space.medium, top = Space.small, bottom = Space.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.small, Alignment.CenterHorizontally),
    ) {
        if (icon != null) SIcon(icon, null, tint = ink, size = 19.dp)
        SText(label, style = Type.label.copy(fontSize = Type.body.fontSize, color = ink, textAlign = TextAlign.Center, fontWeight = if (filled) FontWeight.SemiBold else FontWeight.Medium))
    }
}

@Composable
private fun StarterRow(label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(RoundedCornerShape(Radius.button))
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Put it in the message box", onClick = onClick)
            .padding(horizontal = Space.compact, vertical = Space.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SIcon(icon, null, tint = p.link, size = 21.dp)
        SText(label)
    }
}
