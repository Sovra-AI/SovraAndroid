/*
 * Development control: lets a coding assistant on the developer's computer see this app's own
 * controls and operate them, the way Sovra's desktop Development mode does.
 *
 * It exists only in debug builds, and stays off unless `tools/development-mcp` started this
 * launch: over adb it leaves a one-launch token in the app's private files (`run-as`, which
 * only works on a debuggable build), and the app reads and deletes it as it starts. It listens
 * on this device's loopback only, reached through `adb forward`; shows a badge while on; reads
 * what Compose exposes to accessibility (never passwords); and presses controls through their
 * own semantics actions.
 */
package ai.sovra.remote.dev

import android.app.Activity
import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.ref.WeakReference
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

object DevControl {
    const val DEFAULT_PORT = 47615
    /** Left by `tools/development-mcp` through `adb shell run-as`: `<token> <port>`. */
    const val LAUNCH_FILE = "dev-control-launch"

    private const val BADGE_TAG = "sovra-dev-control-badge"
    private const val MAX_ELEMENTS = 600
    private const val MAX_SCREENSHOT_SIDE = 1600
    private const val DP_PER_LINE = 44f
    private const val MAIN_THREAD_TIMEOUT_S = 10L

    private val main = Handler(Looper.getMainLooper())
    private var token = ""
    private var activity = WeakReference<Activity>(null)
    private var generation = 0
    private var observed: List<Observed> = emptyList()

    private class Observed(val node: SemanticsNode, val owner: View, val visible: Boolean, val enabled: Boolean)

    /** Starts only when this launch was given a token. The token is used once: the next ordinary launch is off. */
    fun startIfRequested(app: Application) {
        val file = File(app.filesDir, LAUNCH_FILE)
        val read = runCatching { file.takeIf { it.isFile && it.length() < 512 }?.readText()?.trim()?.split(" ") }.getOrNull()
        file.delete()
        val launch = read ?: return
        val given = launch.getOrNull(0)?.takeIf { it.toByteArray().size >= DevWire.MIN_TOKEN_LENGTH } ?: return
        val port = launch.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1024..65535 } ?: DEFAULT_PORT
        token = given
        val server = try {
            // This device's loopback only: reachable through `adb forward`, never from the network.
            ServerSocket(port, 4, InetAddress.getLoopbackAddress())
        } catch (_: Exception) {
            return
        }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(created: Activity, saved: Bundle?) = Unit
            override fun onActivityResumed(resumed: Activity) {
                activity = WeakReference(resumed)
                // After the activity has set its own content, which would replace a badge added earlier.
                showBadge(resumed)
            }
            override fun onActivityStarted(started: Activity) = Unit
            override fun onActivityPaused(paused: Activity) = Unit
            override fun onActivityStopped(stopped: Activity) = Unit
            override fun onActivitySaveInstanceState(saving: Activity, out: Bundle) = Unit
            override fun onActivityDestroyed(destroyed: Activity) = Unit
        })
        // Dialogs have their own window and cover the activity's development badge.
        // This monitor exists only for this explicitly enabled debug process.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) main.post(object : Runnable {
            override fun run() {
                WindowInspector.getGlobalWindowViews().filter { it.isShown && it.hasWindowFocus() }
                    .forEach { root ->
                        if (root is FrameLayout && root !== activity.get()?.window?.decorView) {
                            showBadge(root, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                        }
                    }
                main.postDelayed(this, 500)
            }
        })
        thread(name = "sovra-dev-control", isDaemon = true) {
            while (true) {
                val client = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                thread(name = "sovra-dev-control-client", isDaemon = true) { serve(client) }
            }
        }
    }

    /** The sign that a computer can see and operate this app right now. */
    private fun showBadge(activity: Activity) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        showBadge(content, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
    }

    private fun showBadge(content: ViewGroup, gravity: Int) {
        if (content.findViewWithTag<View>(BADGE_TAG) != null) return
        val badge = TextView(content.context).apply {
            tag = BADGE_TAG
            text = "Development control is on"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(0xFF111111.toInt())
            setBackgroundColor(0xE6F59E0B.toInt())
            val pad = (6 * resources.displayMetrics.density).roundToInt()
            setPadding(pad, pad / 3, pad, pad / 3)
            // Never in the way of the control underneath.
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val params = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, gravity)
        if (gravity and Gravity.TOP == Gravity.TOP) params.topMargin = (30 * content.resources.displayMetrics.density).roundToInt()
        content.addView(badge, params)
    }

    // ---- Connection ----

    private fun serve(client: Socket) {
        client.use { socket ->
            try {
                if (!socket.inetAddress.isLoopbackAddress) return
                socket.soTimeout = 120_000
                val input = socket.getInputStream().bufferedReader()
                val output = socket.getOutputStream()
                while (true) {
                    val line = readLine(input) ?: return
                    output.write(answer(line).toByteArray())
                    output.flush()
                }
            } catch (_: Exception) {
                // A dropped connection ends this client; the next one starts clean.
            }
        }
    }

    /** One line, refusing to buffer more than a request can be. */
    private fun readLine(input: java.io.BufferedReader): String? {
        val line = StringBuilder()
        while (true) {
            val next = input.read()
            if (next < 0) return if (line.isEmpty()) null else line.toString()
            if (next == '\n'.code) return line.toString()
            line.append(next.toChar())
            if (line.length > DevWire.MAX_REQUEST_BYTES) return null
        }
    }

    @Synchronized
    private fun answer(line: String): String = try {
        val request = DevWire.parse(line, token)
        DevWire.reply(when (request) {
            DevRequest.Screenshot -> screenshot()
            DevRequest.Inspect -> {
                val native = onMain { inspect() }
                val elements = native["elements"] as JsonArray
                val workspace = WorkspaceDev.inspect(generation, elements.size)
                JsonObject(native + ("elements" to JsonArray(elements + workspace)))
            }
            is DevRequest.Click -> WorkspaceDev.click(request.target) ?: onMain { click(request.target) }
            is DevRequest.Type -> WorkspaceDev.type(request.text) ?: onMain { type(request.text) }
            is DevRequest.Scroll -> WorkspaceDev.scroll(request.target, request.lines) ?: onMain { scroll(request.target, request.lines) }
            DevRequest.Hello -> onMain { hello() }
        })
    } catch (error: DevError) {
        DevWire.reply(error)
    } catch (_: Exception) {
        DevWire.reply(DevError("internal", "The app could not do that."))
    }

    private fun <T> onMain(work: () -> T): T {
        val result = AtomicReference<Result<T>>()
        val done = CountDownLatch(1)
        main.post {
            result.set(runCatching(work))
            done.countDown()
        }
        if (!done.await(MAIN_THREAD_TIMEOUT_S, TimeUnit.SECONDS)) throw DevError("busy", "The app did not respond in time.")
        return result.get().getOrThrow()
    }

    private fun perform(request: DevRequest): JsonObject = when (request) {
        DevRequest.Hello -> hello()
        DevRequest.Inspect -> inspect()
        is DevRequest.Click -> click(request.target)
        is DevRequest.Type -> type(request.text)
        is DevRequest.Scroll -> scroll(request.target, request.lines)
        DevRequest.Screenshot -> throw DevError("internal", "Screenshots are taken off the main thread.")
    }

    // ---- Operations (main thread) ----

    private fun current(): Activity = activity.get() ?: throw DevError("no_window", "The app has no screen in front. Open it, then try again.")

    private fun hello(): JsonObject {
        val activity = current()
        val metrics = activity.resources.displayMetrics
        val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
        val night = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return buildJsonObject {
            put("app", "Sovra for Android")
            put("version", info.versionName ?: "")
            put("package", activity.packageName)
            put("device", Build.MODEL ?: "")
            put("system", "Android ${Build.VERSION.RELEASE}")
            putJsonObject("window") {
                put("width", metrics.widthPixels)
                put("height", metrics.heightPixels)
            }
            put("density", metrics.density)
            put("appearance", if (night) "dark" else "light")
            put("text_scale", activity.resources.configuration.fontScale)
        }
    }

    /** Only the focused window is actionable while a dialog covers the activity. */
    private fun composeRoots(): List<ViewRootForTest> {
        val views = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }
        } else {
            listOf(current().window.decorView)
        }
        val roots = mutableListOf<ViewRootForTest>()
        fun visit(view: View) {
            if (!view.isShown) return
            if (view is ViewRootForTest) {
                roots += view
            } else if (view is ViewGroup) {
                for (index in 0 until view.childCount) visit(view.getChildAt(index))
            }
        }
        views.forEach(::visit)
        return roots
    }

    private fun inspect(): JsonObject {
        val metrics = current().resources.displayMetrics
        generation += 1
        val seen = mutableListOf<Observed>()
        val elements = buildJsonArray {
            for (root in composeRoots()) {
                for (node in root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)) {
                    if (seen.size >= MAX_ELEMENTS) break
                    val config = node.config
                    val texts = config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()
                    val descriptions = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                    val input = config.contains(SemanticsActions.SetText)
                    val secret = config.contains(SemanticsProperties.Password)
                    val clickable = config.contains(SemanticsActions.OnClick)
                    // What a screen reader would say: the description if there is one, else the text.
                    val label = (descriptions.ifEmpty { texts }).joinToString(" ").trim()
                    val value = if (input && !secret) config.getOrNull(SemanticsProperties.EditableText)?.text else null
                    if (label.isEmpty() && value.isNullOrEmpty() && !input && !clickable) continue
                    val bounds = node.boundsInWindow
                    if (bounds.width <= 0f || bounds.height <= 0f) continue
                    val visible = bounds.right > 0 && bounds.bottom > 0 && bounds.left < metrics.widthPixels && bounds.top < metrics.heightPixels
                    val enabled = !config.contains(SemanticsProperties.Disabled)
                    val role = when {
                        input -> "text_input"
                        config.getOrNull(SemanticsProperties.Role) == Role.Button || clickable -> "button"
                        config.contains(SemanticsProperties.Heading) -> "heading"
                        config.getOrNull(SemanticsProperties.Role) == Role.Image -> "image"
                        else -> "text"
                    }
                    add(buildJsonObject {
                        put("target", DevWire.targetId(generation, seen.size))
                        put("role", role)
                        put("label", label.take(400))
                        putJsonObject("bounds") {
                            put("x", bounds.left.roundToInt())
                            put("y", bounds.top.roundToInt())
                            put("width", bounds.width.roundToInt())
                            put("height", bounds.height.roundToInt())
                        }
                        put("visible", visible)
                        put("disabled", !enabled)
                        put("selected", config.getOrNull(SemanticsProperties.Selected) == true)
                        if (!value.isNullOrEmpty()) put("value", value.take(400))
                        config.getOrNull(SemanticsProperties.TestTag)?.let { put("id", it) }
                    })
                    seen += Observed(node, root as View, visible, enabled)
                }
            }
        }
        observed = seen
        return buildJsonObject {
            put("generation", generation)
            putJsonObject("window") {
                put("width", metrics.widthPixels)
                put("height", metrics.heightPixels)
            }
            put("truncated", seen.size >= MAX_ELEMENTS)
            put("elements", elements)
        }
    }

    private fun resolve(target: String): Observed {
        val parts = DevWire.targetParts(target)
        val seen = parts?.takeIf { it.first == generation }?.let { observed.getOrNull(it.second) }
        if (seen == null || !seen.node.layoutInfo.isAttached || !seen.owner.hasWindowFocus()) {
            throw DevError("stale_observation", "That target is not from the latest inspection. Inspect again.")
        }
        return seen
    }

    private val delivered = buildJsonObject {
        put("input_delivered", true)
        put("next", "Inspect to see the result; work started by the press may still be running.")
    }

    private fun click(target: String): JsonObject {
        val seen = resolve(target)
        if (!seen.visible) throw DevError("not_visible", "That control is off screen. Scroll it into view, then inspect again.")
        if (!seen.enabled) throw DevError("disabled", "That control is disabled.")
        val config = seen.node.config
        val press = config.getOrNull(SemanticsActions.OnClick)?.action
        val focus = config.getOrNull(SemanticsActions.RequestFocus)?.action
        when {
            press != null -> press()
            focus != null -> focus()
            else -> throw DevError("not_activatable", "That element has no action to press.")
        }
        return delivered
    }

    private fun type(text: String): JsonObject {
        val focused = composeRoots().asSequence()
            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
            .firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true && it.config.contains(SemanticsActions.SetText) }
            ?: throw DevError("no_focus", "No text input has focus. Click the input first.")
        val config = focused.config
        // At the end of what is there, as on iPhone: a field focused this way has its cursor at the start.
        val existing = config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
        config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(existing + text))
        return buildJsonObject { put("input_delivered", true) }
    }

    private fun scroll(target: String?, lines: Int): JsonObject {
        val start = target?.let { resolve(it).node }
        var node = start
        while (node != null && !node.config.contains(SemanticsActions.ScrollBy)) node = node.parent
        if (node == null && start == null) {
            // No target: the biggest list on screen.
            node = composeRoots().asSequence()
                .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                .filter { it.config.contains(SemanticsActions.ScrollBy) }
                .maxByOrNull { it.boundsInWindow.width * it.boundsInWindow.height }
        }
        val scrollable = node ?: throw DevError("not_scrollable", "Nothing there scrolls.")
        val distance = -lines * DP_PER_LINE * current().resources.displayMetrics.density
        // A list that scrolls sideways takes the same distance sideways.
        val vertical = scrollable.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null ||
            scrollable.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) == null
        val moved = scrollable.config.getOrNull(SemanticsActions.ScrollBy)?.action
            ?.invoke(if (vertical) 0f else distance, if (vertical) distance else 0f) ?: false
        return buildJsonObject {
            put("input_delivered", true)
            put("at_end", !moved)
        }
    }

    // ---- Screenshot (its own thread; the copy is handed back on another) ----

    private fun screenshot(): JsonObject {
        val window = onMain { current().window }
        val view = onMain {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WindowInspector.getGlobalWindowViews().lastOrNull { it.isShown && it.hasWindowFocus() } ?: window.decorView
            } else window.decorView
        }
        if (view !== window.decorView && Build.VERSION.SDK_INT < 34) {
            throw DevError("no_image", "Capturing this dialog requires Android 14 or newer. Use a device screenshot.")
        }
        if (view.width <= 0 || view.height <= 0) throw DevError("no_window", "The app has no window on screen.")
        val full = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val copier = HandlerThread("sovra-dev-control-copy").apply { start() }
        val status = AtomicReference<Int>()
        val done = CountDownLatch(1)
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val request = onMain { PixelCopy.Request.Builder.ofWindow(view).setDestinationBitmap(full).build() }
                PixelCopy.request(request, { command -> Handler(copier.looper).post(command) }) { result ->
                    status.set(result.status)
                    done.countDown()
                }
            } else {
                PixelCopy.request(window, full, { result ->
                    status.set(result)
                    done.countDown()
                }, Handler(copier.looper))
            }
            if (!done.await(MAIN_THREAD_TIMEOUT_S, TimeUnit.SECONDS) || status.get() != PixelCopy.SUCCESS) {
                throw DevError("no_image", "The screen could not be captured.")
            }
        } finally {
            copier.quitSafely()
        }
        val scale = MAX_SCREENSHOT_SIDE.toFloat() / max(full.width, full.height)
        val image = if (scale < 1f) Bitmap.createScaledBitmap(full, (full.width * scale).roundToInt(), (full.height * scale).roundToInt(), true) else full
        val png = ByteArrayOutputStream()
        image.compress(Bitmap.CompressFormat.PNG, 100, png)
        return buildJsonObject {
            put("png_base64", Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP))
            put("width", image.width)
            put("height", image.height)
        }
    }
}
