/*
 * The bird: Sovra's own mark, drawn as in `SovraHarness/assets/branding/sovra-logo.svg`, and
 * the round button it is on. The button takes the place of a bar across the top. It shows how
 * the connection is and how much is new, and one tap opens the sheet with everything that is
 * about the computer and not about the page (`BirdSheet.kt`).
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.Link
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The five shapes of the logo file, moved to the corner of a 500 by 520 square. */
private val BIRD = listOf(
    "M330.5 154.5C326.1 175.6 303.8 188.8 280.8 184C257.8 179.1 242.7 158.1 247.2 137C249.4 126.4 256.1 117.8 265.2 112.5" +
        "C288 116.2 309.6 123.9 329.2 134.8C331.3 141 331.9 147.8 330.5 154.5M355 35.7C327.6 24.8 297.7 18.9 266.5 18.9" +
        "C133 18.9 24.9 127.1 24.9 260.5C24.9 274.3 26 287.8 28.2 301C35.1 265.2 50.4 232.5 72.1 205" +
        "C55.1 233.4 45.3 266.6 45.3 302.1C45.3 361.5 72.6 414.5 115.4 449.1C139.2 468.4 166.9 483 197 492" +
        "C173.6 461.7 159.7 423.8 159.7 382.5C159.7 297.3 219.2 225.9 299 207.8C320.4 202.1 335 194.3 345.4 172.5" +
        "C358.5 145.2 370.7 135.2 391.8 133.8C404 133 418.6 137.1 430 143.1C428.5 94.3 398 52.8 355 35.7Z",
    "M384.2 349.5C396.4 353.2 408.3 358.9 419.5 366.5C436 377.6 449 391.8 458.3 407.4C418.6 459.3 358.3 494.5 289.6 501.1" +
        "C249.2 462.6 238.9 403.6 268 360.8C300.7 312.5 371.2 303.1 425.3 339.8C445.4 353.4 460.4 371.5 469.7 391.3" +
        "C463 384 455.4 377.4 446.8 371.6C427.2 358.3 405.5 351.1 384.2 349.5Z",
    "M402.6 155.8C402.6 149.8 397.8 145 391.8 145C385.9 145 381 149.8 381 155.8C381 161.7 385.9 166.6 391.8 166.6" +
        "C397.8 166.6 402.6 161.7 402.6 155.8Z",
    "M316.6 139.1C313.4 137.5 310.1 136 306.8 134.6C306.9 135.3 307 136 307 136.8C307 142.8 302.2 147.6 296.2 147.6" +
        "C290.2 147.6 285.4 142.8 285.4 136.8C285.4 133.3 287.1 130.2 289.7 128.2C283.8 126.4 277.9 124.8 271.8 123.6" +
        "C266.1 127.2 261.8 132.9 260.4 139.8C257.4 154.2 267.6 168.5 283.4 171.8C299.1 175.1 314.3 166.1 317.3 151.7" +
        "C318.2 147.4 317.9 143.1 316.6 139.1Z",
    "M458.9 266.6C469.1 252.7 475.1 235.6 475.1 217.1C475.1 191.9 464 169.4 446.3 154.1C430.4 154.4 417.8 164.9 408.9 178.5" +
        "C399.4 193.2 388.9 200.7 373 206.5C388.6 209.5 403.4 214.5 417.3 221.3C439.9 232.2 453.8 244.4 458.9 266.6Z",
)

private val birdMark: ImageVector by lazy {
    val (light, middle, deep) = DarkPalette.bird
    val fill = Brush.radialGradient(0f to light, 0.5f to middle, 1f to deep, center = Offset(205f, 173f), radius = 289f)
    ImageVector.Builder("Sovra", 25.dp, 26.dp, 500f, 520f).apply { BIRD.forEach { addPath(addPathNodes(it), fill = fill) } }.build()
}

/** Only the picture. Whatever it stands on says its name. */
@Composable
fun Bird(size: Dp, modifier: Modifier = Modifier) = Image(birdMark, null, modifier.size(size))

/**
 * The bird that nods once each time [on] changes, and not when it first appears. Android's
 * "Remove animations" ends every Compose animation at once, so it stays still then.
 */
@Composable
fun NoddingBird(size: Dp, on: Any?, modifier: Modifier = Modifier) {
    val turn = remember { Animatable(0f) }
    val rise = remember { Animatable(0f) }
    var last by remember { mutableStateOf(on) }
    LaunchedEffect(on) {
        if (last == on) return@LaunchedEffect
        last = on
        launch { turn.animateTo(0f, keyframes { durationMillis = NOD_MS; -9f at NOD_MS * 35 / 100; 4f at NOD_MS * 70 / 100 }) }
        launch { rise.animateTo(0f, keyframes { durationMillis = NOD_MS; -5f at NOD_MS * 35 / 100; 0f at NOD_MS * 70 / 100 }) }
    }
    Bird(size, modifier.graphicsLayer { rotationZ = turn.value; translationY = rise.value.dp.toPx() })
}

private const val NOD_MS = 600

/** The connection as a dot. Its form says it as well as its colour: full, a ring, or full with a bar across. */
@Composable
fun ConnectionDot(link: Link, size: Dp, modifier: Modifier = Modifier, ground: Color = LocalPalette.current.canvas) {
    val p = LocalPalette.current
    Canvas(modifier.size(size)) {
        val radius = this.size.minDimension / 2
        when (link) {
            Link.Connected -> drawCircle(p.success, radius)
            Link.Trying -> (radius * 0.5f).let { line -> drawCircle(p.warning, radius - line / 2, style = Stroke(line)) }
            Link.Away -> {
                drawCircle(p.danger, radius)
                val bar = Size(radius * 1.1f, radius * 0.44f)
                drawRoundRect(ground, Offset(center.x - bar.width / 2, center.y - bar.height / 2), bar, CornerRadius(bar.height / 2))
            }
        }
    }
}

/**
 * The bird on its round button. A dot at the bottom shows the connection, always. A number at
 * the top counts what is new and what waits for the person. [says] has both in words for a
 * screen reader.
 *
 * @param count the number. With 0 there is none.
 * @param ground what the button stands on, which shows as a thin edge round the dot.
 * @param floats it stands over something that moves by underneath, and is of glass.
 */
@Composable
fun BirdButton(
    says: String, link: Link, count: Long, working: Boolean, modifier: Modifier = Modifier,
    ground: Color = LocalPalette.current.canvas, floats: Boolean = false, onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Box(
        modifier
            .size(Layout.control)
            .clickable(interactionSource = null, indication = ripple(bounded = false, radius = Layout.control / 2), role = Role.Button, onClickLabel = "Open", onClick = onClick)
            .semantics { contentDescription = says },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(Layout.control).then(if (floats) Modifier.glass(CircleShape).background(p.birdHalo) else Modifier.clip(CircleShape).background(p.surface)),
            contentAlignment = Alignment.Center,
        ) { Bird(30.dp) }
        // Something is on its way to or from the computer.
        if (working) CircularProgressIndicator(Modifier.size(Layout.control).clearAndSetSemantics {}, color = if (floats) p.glassLink else p.ring, strokeWidth = 2.dp, trackColor = Color.Transparent)
        Box(Modifier.align(Alignment.BottomEnd).size(15.dp).clip(CircleShape).background(ground), contentAlignment = Alignment.Center) {
            ConnectionDot(link, 11.dp, ground = ground)
        }
        if (count > 0) Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).clearAndSetSemantics {}) {
            // Larger, "99+" would cover the bird. The sheet has the same numbers at the size of the text.
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.5f))) { CountBadge(count) }
        }
    }
}

/**
 * The bird for the heading row of the page that is shown. Null where it already stands
 * somewhere else: at the side of a wide window, or over the conversation.
 */
val LocalBird = compositionLocalOf<(@Composable () -> Unit)?> { null }

/** The bird, if this page is the one to carry it. */
@Composable
fun PageBird() {
    LocalBird.current?.invoke()
}

/**
 * The heading row of a page: the way back, the title, the page's own buttons and the bird
 * last. When the words are too large to stand beside the buttons they go under them, whole.
 *
 * @param indent how far from the edge the title begins at least, where the page's rows do too.
 * @param lines the most lines the title may take beside the buttons, for a name somebody gave.
 */
@Composable
internal fun PageHeading(
    modifier: Modifier = Modifier,
    back: @Composable () -> Unit = {},
    buttons: @Composable RowScope.() -> Unit = {},
    indent: Dp = 0.dp,
    lines: Int = Int.MAX_VALUE,
    title: @Composable () -> Unit,
) = HeadingRow(
    modifier.fillMaxWidth(),
    indent = indent,
    lines = lines,
    lead = back,
    end = {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.compact), verticalAlignment = Alignment.CenterVertically) {
            buttons()
            PageBird()
        }
    },
    title = title,
)

/**
 * Whether words go under the buttons instead of between them: the longest [word] is wider than the
 * room [beside] the buttons, or they might need more than [lines] lines there. [whole] is all of
 * them on one line.
 */
internal fun goesUnder(word: Int, whole: Int, beside: Int, lines: Int): Boolean =
    // Every line but the last one is filled up to less than the next word.
    word > beside || (lines < Int.MAX_VALUE && whole > beside.toLong() * lines - word.toLong() * (lines - 1))

/**
 * Something at the start, something at the end and words between them, or under them when [goesUnder] says so.
 *
 * @param staysBeside the title never goes under them. For a box to type in: it would, and the
 *   page under it would jump, as soon as what is typed is wider than the box.
 */
@Composable
internal fun HeadingRow(
    modifier: Modifier,
    lead: @Composable () -> Unit,
    end: @Composable () -> Unit,
    gap: Dp = Space.compact,
    indent: Dp = 0.dp,
    lines: Int = Int.MAX_VALUE,
    staysBeside: Boolean = false,
    title: @Composable () -> Unit,
) =
    Layout(contents = listOf(lead, end, title), modifier = modifier) { (leads, ends, titles), bounds ->
        val loose = bounds.copy(minWidth = 0, minHeight = 0)
        val first = leads.map { it.measure(loose) }
        val last = ends.map { it.measure(loose) }
        val space = gap.roundToPx()
        val edge = indent.roundToPx()
        val before = first.sumOf { it.width }.let { if (it > 0) it + space else 0 }.coerceAtLeast(edge)
        val after = last.sumOf { it.width }.let { if (it > 0) it + space else 0 }
        val beside = (bounds.maxWidth - before - after).coerceAtLeast(0)
        val under = !staysBeside && (first + last).any { it.width > 0 } &&
            titles.any { goesUnder(it.minIntrinsicWidth(Constraints.Infinity), it.maxIntrinsicWidth(Constraints.Infinity), beside, lines) }
        val words = titles.map { it.measure(loose.copy(maxWidth = if (under) (bounds.maxWidth - edge).coerceAtLeast(0) else beside)) }
        val row = (first + last).maxOfOrNull { it.height } ?: 0
        val text = words.maxOfOrNull { it.height } ?: 0
        val height = if (under) row + text else maxOf(row, text)
        layout(bounds.maxWidth, height.coerceIn(bounds.minHeight, bounds.maxHeight)) {
            val line = if (under) row else height
            var x = 0
            first.forEach { it.placeRelative(x, (line - it.height) / 2); x += it.width }
            x = bounds.maxWidth - last.sumOf { it.width }
            last.forEach { it.placeRelative(x, (line - it.height) / 2); x += it.width }
            words.forEach { it.placeRelative(if (under) edge else before, if (under) row else (line - it.height) / 2) }
        }
    }
