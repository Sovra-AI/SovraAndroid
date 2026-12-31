/*
 * Glass: the ground of what floats over a page (its round buttons, its message box, the tabs).
 * The page runs on underneath and shows through, blurred, under a tint that keeps words readable.
 *
 * How a page uses it:
 *
 *     Box {
 *         LazyColumn(Modifier.underGlass()) { … }                         // what runs on underneath
 *         Row(Modifier.align(BottomCenter).glass(CircleShape)) { … }      // what floats over it
 *     }
 *
 * - The glass stands beside what runs under it, never inside it, and never on other glass.
 * - Only for navigation and controls, and only a few at once. Never for what is read: messages,
 *   cards, lists, code.
 * - Words and icons on it are `text`, `glassQuiet` or `glassLink` of the palette. The other
 *   colours are too faint over a photo (`GlassTest`).
 * - The page leaves room at its ends, so that its first and last lines can be scrolled clear.
 *
 * Nobody asks whether it is really see-through. Where nothing runs underneath, in a menu, sheet or
 * dialog (a window of its own), and wherever [glassMayBlur] says no, the same thing is drawn in
 * the solid tone of a card. Over a bare page the two look the same.
 */
package ai.sovra.remote.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.node.requireView
import androidx.compose.ui.node.traverseAncestors
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.util.function.Consumer
import kotlin.math.ceil

/** How far the page underneath is blurred. */
private val BLUR = 20.dp

/** Ground of something that floats over a page, in [shape]. A touch on it never reaches what is underneath. */
fun Modifier.glass(shape: Shape): Modifier =
    clip(shape).pointerInput(Unit) {}.then(GlassElement(shape))

/**
 * What runs on under the glass: put it on the whole of what scrolls there. At the edges it fades
 * into the page over [fadeTop] and [fadeBottom], so that what floats there is told from it
 * without a strip behind it. Both are read while drawing only, so they may change on every frame.
 */
fun Modifier.underGlass(fadeTop: () -> Dp = NO_FADE, fadeBottom: () -> Dp = NO_FADE): Modifier =
    this then UnderGlassElement(fadeTop, fadeBottom)

private val NO_FADE = { 0.dp }

/**
 * Whether glass is see-through on this phone, now. Android can blur a part of a window from
 * version 12 on.
 *
 * @param blurs Android draws blurs now: the phone is fast enough, it saves no power, and the
 *   person has not switched them off.
 * @param littleMemory Android says that this phone has little, and asks apps to do without extras.
 * @param moreContrast the person asked for text of high contrast.
 */
internal fun glassMayBlur(android: Int, blurs: Boolean, littleMemory: Boolean, moreContrast: Boolean): Boolean =
    android >= Build.VERSION_CODES.S && blurs && !littleMemory && !moreContrast

/** What glass can look through to in this window. One for the app, from `SovraTheme`. */
@Stable
internal class GlassPages(blurs: Boolean = false) {
    var blurs by mutableStateOf(blurs)
    val pages = mutableStateListOf<UnderGlassNode>()
}

/** Without one, all glass is solid. */
internal val LocalGlassPages = staticCompositionLocalOf<GlassPages?> { null }

/** Follows the phone's settings while it is shown: battery saver can start at any moment. */
@Composable
internal fun rememberGlassPages(): GlassPages {
    val context = LocalContext.current
    val glass = remember { GlassPages(mayBlurNow(context)) }
    DisposableEffect(context) {
        var stop = {}
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            stop = watchBlurs(context) { glass.blurs = mayBlurNow(context) }
        }
        onDispose { stop() }
    }
    return glass
}

private fun mayBlurNow(context: Context) = glassMayBlur(
    Build.VERSION.SDK_INT, drawsBlurs(context),
    littleMemory = context.getSystemService(ActivityManager::class.java).isLowRamDevice, moreContrast = wantsMoreContrast(context),
)

private fun drawsBlurs(context: Context) =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context.getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled

/** Android tells apps from version 16 on. */
private fun wantsMoreContrast(context: Context) =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && context.getSystemService(AccessibilityManager::class.java).isHighContrastTextEnabled

/** Calls [changed] on the main thread now and after each change. Returns how to stop. */
@RequiresApi(Build.VERSION_CODES.S)
private fun watchBlurs(context: Context, changed: () -> Unit): () -> Unit {
    val windows = context.getSystemService(WindowManager::class.java)
    val blurs = Consumer<Boolean> { changed() }
    windows.addCrossWindowBlurEnabledListener(context.mainExecutor, blurs)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return { windows.removeCrossWindowBlurEnabledListener(blurs) }
    val reading = context.getSystemService(AccessibilityManager::class.java)
    val contrast = AccessibilityManager.HighContrastTextStateChangeListener { changed() }
    reading.addHighContrastTextStateChangeListener(context.mainExecutor, contrast)
    return {
        windows.removeCrossWindowBlurEnabledListener(blurs)
        reading.removeHighContrastTextStateChangeListener(contrast)
    }
}

private data class UnderGlassElement(val fadeTop: () -> Dp, val fadeBottom: () -> Dp) : ModifierNodeElement<UnderGlassNode>() {
    override fun create() = UnderGlassNode(fadeTop, fadeBottom)
    override fun update(node: UnderGlassNode) {
        node.fadeTop = fadeTop
        node.fadeBottom = fadeBottom
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "underGlass"
    }
}

/** Draws the page through a layer, which the glass over it draws once more. */
internal class UnderGlassNode(var fadeTop: () -> Dp, var fadeBottom: () -> Dp) :
    Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode, TraversableNode {
    override val traverseKey: Any get() = UnderGlassNode
    private var pages: GlassPages? = null
    private var picture: GraphicsLayer? = null

    /** The same one for as long as the page is there, whoever of the two is drawn first. */
    fun layer(): GraphicsLayer = picture ?: requireGraphicsContext().createGraphicsLayer().also { picture = it }

    override fun onAttach() {
        pages = currentValueOf(LocalGlassPages)?.also { it.pages += this }
    }

    override fun onDetach() {
        pages?.pages?.remove(this)
        pages = null
        picture?.let(requireGraphicsContext()::releaseGraphicsLayer)
        picture = null
    }

    override fun ContentDrawScope.draw() {
        if (currentValueOf(LocalGlassPages)?.blurs == true) {
            val page = layer()
            // Only the page itself. Whatever asks for a size in dp in here, asks this scope for its density, which asks itself, without end.
            page.record { this@draw.drawContent() }
            drawLayer(page)
        } else drawContent()
        // Beside the glass and not in what it shows: there the page goes on.
        val canvas = currentValueOf(LocalPalette).canvas
        softEdge(canvas, fadeTop(), fromTop = true)
        softEdge(canvas, fadeBottom(), fromTop = false)
    }

    /** Nothing but the ground from the edge to the middle of what floats there, and gone where the page rests. */
    private fun DrawScope.softEdge(canvas: Color, floats: Dp, fromTop: Boolean) {
        if (floats <= 0.dp) return
        val deep = (floats + Layout.glassGap).toPx().coerceAtMost(size.height)
        val back = BACK.toPx().coerceAtMost(deep * 0.75f)
        val steps = Array(EDGE.size) { (deep - back * (1f - it / (EDGE.size - 1f))) / deep to canvas.copy(alpha = EDGE[it]) }
        val brush = if (fromTop) Brush.verticalGradient(*steps, startY = 0f, endY = deep)
        else Brush.verticalGradient(*steps, startY = size.height, endY = size.height - deep)
        drawRect(brush, Offset(0f, if (fromTop) 0f else size.height - deep), Size(size.width, deep))
    }

    companion object
}

/** Over how much the words come back, and how strongly they are covered on the way: soft at both ends. */
private val BACK = 36.dp
private val EDGE = floatArrayOf(1f, 0.99f, 0.96f, 0.9f, 0.77f, 0.5f, 0.18f, 0f)

private data class GlassElement(val shape: Shape) : ModifierNodeElement<GlassNode>() {
    override fun create() = GlassNode(shape)
    override fun update(node: GlassNode) {
        node.shape = shape
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "glass"
        properties["shape"] = shape
    }
}

/**
 * The page moves without this being drawn again: each message is a layer of its own, and Android
 * keeps a blurred picture until something in it is recorded anew. So the picture is recorded again
 * just before every frame that the window draws anyway. That asks for no frame, no layout and no
 * composition of its own, and a still page costs nothing.
 */
private class GlassNode(var shape: Shape) :
    Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode {
    private var pane: GraphicsLayer? = null
    private var effect: Pair<Float, BlurEffect>? = null
    private var seesThrough = false
    private var asked = false
    private var frames: ViewTreeObserver? = null
    private val beforeFrame = ViewTreeObserver.OnPreDrawListener {
        follow()
        true
    }

    private fun follow() {
        val under = underneath()
        // It came over the page or left it, or the phone's settings changed: drawn anew, once.
        if (under.isNotEmpty() == seesThrough) {
            if (seesThrough) record(under)
        } else if (!asked) {
            asked = true
            invalidateDraw()
        }
    }

    /** The glass itself moved, which Compose may do after the frame has begun. */
    override fun onGloballyPositioned(coordinates: LayoutCoordinates) = follow()

    override fun onAttach() {
        frames = requireView().viewTreeObserver.also { it.addOnPreDrawListener(beforeFrame) }
    }

    override fun onDetach() {
        // The observer from before the view came into its window has handed its listeners on.
        (frames?.takeIf { it.isAlive } ?: requireView().viewTreeObserver).removeOnPreDrawListener(beforeFrame)
        frames = null
        pane?.let(requireGraphicsContext()::releaseGraphicsLayer)
        pane = null
        seesThrough = false
        asked = false
    }

    override fun ContentDrawScope.draw() {
        val p = currentValueOf(LocalPalette)
        val under = underneath()
        seesThrough = under.isNotEmpty()
        asked = false
        if (seesThrough) {
            drawLayer(record(under))
            drawRect(p.glass)
            // Light on the rim, stronger from above. Half of the line is cut off with the shape.
            val (above, below) = p.glassRim
            drawOutline(shape.createOutline(size, layoutDirection, this), Brush.verticalGradient(listOf(above, below)), style = Stroke(1.5.dp.toPx()))
        } else {
            drawRect(p.surface)
        }
        drawContent()
    }

    /** The pages of this window that are behind this glass now. None means solid. */
    private fun underneath(): List<UnderGlassNode> {
        val glass = currentValueOf(LocalGlassPages)
        if (glass == null || !glass.blurs || glass.pages.isEmpty()) return emptyList()
        val view: View = requireView()
        val here = requireLayoutCoordinates()
        if (!here.isAttached) return emptyList()
        return glass.pages.filter { page ->
            page.isAttached && page.requireView() === view && !isInside(page) && page.requireLayoutCoordinates().let {
                it.isAttached && it.localBoundingBoxOf(here, clipBounds = false).overlaps(Rect(0f, 0f, it.size.width.toFloat(), it.size.height.toFloat()))
            }
        }
    }

    /** Glass on the page itself would have to show itself. */
    private fun isInside(page: UnderGlassNode): Boolean {
        var inside = false
        traverseAncestors(UnderGlassNode) {
            inside = it === page
            !inside
        }
        return inside
    }

    /** What is underneath, blurred. A little wider than the glass, so that its edge knows what is beside it. */
    private fun record(under: List<UnderGlassNode>): GraphicsLayer {
        val picture = pane ?: requireGraphicsContext().createGraphicsLayer().also { it.clip = true; pane = it }
        val density = requireDensity()
        val blur = with(density) { BLUR.toPx() }
        val canvas = currentValueOf(LocalPalette).canvas
        val here = requireLayoutCoordinates()
        val more = ceil(blur).toInt()
        if (effect?.first != blur) effect = blur to BlurEffect(blur, blur, TileMode.Clamp)
        picture.renderEffect = effect?.second
        picture.topLeft = IntOffset(-more, -more)
        picture.record(density, requireLayoutDirection(), IntSize(here.size.width + more * 2, here.size.height + more * 2)) {
            drawRect(canvas)
            for (page in under) {
                val at = page.requireLayoutCoordinates().localPositionOf(here, Offset.Zero)
                translate(more - at.x, more - at.y) { drawLayer(page.layer()) }
            }
        }
        return picture
    }
}
