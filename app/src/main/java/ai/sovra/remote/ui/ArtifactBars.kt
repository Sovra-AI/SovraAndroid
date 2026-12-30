/*
 * The bars of glass that float over the Artifacts pages: the search and its filters over the
 * gallery, and what to do with an open item over its text. The page runs on underneath and keeps
 * as much room free at that end as the bar takes, so its first and last lines can be scrolled clear.
 */
package ai.sovra.remote.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Its corners follow those of the search box and the buttons in it. */
@Composable
internal fun FloatingBar(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().glass(RoundedCornerShape(Radius.field + Space.compact)).padding(Space.compact),
    content = content,
)

/** A bar floats while it takes no more than a third of the page. */
internal fun barFloats(bar: Int, page: Int): Boolean = bar * 3 <= page

/**
 * How far a bar has gone out of sight. One that floats never does. One that would cover too much
 * of the page goes with the words as the person reads on, and comes back with them.
 *
 * @param toEdge how far the page is from its end at the bar, in pixels. The room kept free there
 *   is the bar's, so the bar is in it whenever it is in sight, however the page got there.
 */
@Stable
internal class BarOverPage(private val atBottom: Boolean, private val toEdge: () -> Int) : NestedScrollConnection {
    private var gone by mutableFloatStateOf(0f)
    private var bar = 0
    private var page = 0
    private var height by mutableStateOf(0.dp)

    /** @param height the same as [bar], for the room that the page keeps free. */
    fun measured(bar: Int, page: Int, height: Dp) {
        this.bar = bar
        this.page = page
        this.height = height
    }

    fun hidden(): Int = if (barFloats(bar, page)) 0 else minOf(gone.roundToInt(), toEdge(), bar).coerceAtLeast(0)

    /** How much of its end of the page fades: what the bar stands over now. To be read while drawing. */
    fun fade(): Dp = if (bar == 0) 0.dp else height * (1f - hidden().toFloat() / bar)

    fun show() {
        gone = 0f
    }

    /** @param dy how far the words moved: below zero while reading on. */
    fun moved(dy: Float) {
        gone = if (barFloats(bar, page)) 0f else (gone - dy).coerceIn(0f, bar.toFloat())
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        moved(consumed.y)
        return Offset.Zero
    }

    /** Read while the page is measured, just after the bar was: both change in the same frame. */
    val room = object : PaddingValues {
        private val covered get() = if (height > 0.dp) height + Layout.glassGap else 0.dp
        override fun calculateTopPadding() = if (atBottom) 0.dp else covered
        override fun calculateBottomPadding() = if (atBottom) maxOf(covered, Space.medium) else Space.medium
        override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 0.dp
        override fun calculateRightPadding(layoutDirection: LayoutDirection) = 0.dp
    }

    /** What a keyboard moves to is scrolled out from under the bar, not only onto the page. */
    @OptIn(ExperimentalFoundationApi::class)
    val clear = object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
            val covered = (bar - gone).coerceIn(0f, page / 2f)
            return super.calculateScrollDistance(if (atBottom) offset else offset - covered, size, containerSize - covered)
        }
    }
}

/**
 * [page] with [bar] over its top, or its bottom.
 *
 * The bar stands beside the page, never in what scrolls, and is the same one whether it floats or
 * goes with the words. The keyboard decides between the two, and a search box that was made anew
 * would lose it at once.
 *
 * @param scroll what the page scrolls with. It has to use the room it is given at its ends.
 * @param toEdge see [BarOverPage]. It may change only together with [scroll] and [atBottom].
 * @param showFor a bar that went with the words is back when this changes.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PageUnderBar(
    scroll: ScrollableState,
    toEdge: () -> Int,
    bar: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    atBottom: Boolean = false,
    showFor: Any? = null,
    page: @Composable (PaddingValues) -> Unit,
) {
    val state = remember(scroll, atBottom) { BarOverPage(atBottom, toEdge) }
    val fade = remember(state) { state::fade }
    val none = remember { { 0.dp } }
    LaunchedEffect(state, showFor) { state.show() }
    val under: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().underGlass(if (atBottom) none else fade, if (atBottom) fade else none)) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides state.clear) { page(state.room) }
        }
    }
    val over: @Composable () -> Unit = {
        Column(
            Modifier
                .onFocusChanged { if (it.hasFocus) state.show() }
                // A finger on the bar moves the page too: in a very low window there may be nothing else to touch.
                .scrollable(scroll, Orientation.Vertical, reverseDirection = true)
                .semantics { isTraversalGroup = true; traversalIndex = if (atBottom) 1f else -1f },
            verticalArrangement = Arrangement.spacedBy(Space.small),
            content = bar,
        )
    }
    Layout(
        contents = listOf(under, over),
        modifier = modifier.clipToBounds().nestedScroll(state).semantics { isTraversalGroup = true },
    ) { (pages, bars), bounds ->
        val width = bounds.maxWidth
        val height = bounds.maxHeight
        // As tall as it needs to be, also where the page is lower than that.
        val floating = bars.map { it.measure(Constraints.fixedWidth(width)) }
        val tall = floating.maxOfOrNull { it.height } ?: 0
        state.measured(tall, height, tall.toDp())
        val behind = pages.map { it.measure(Constraints.fixed(width, height)) }
        layout(width, height) {
            behind.forEach { it.place(0, 0) }
            // Read here, so that scrolling only moves the bar.
            val hidden = state.hidden()
            floating.forEach { it.place(0, if (atBottom) height - it.height + hidden else -hidden) }
        }
    }
}
