package ai.sovra.remote.dev

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.webkit.WebView
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.serialization.json.*
import kotlin.math.roundToInt

/** Fixed DOM operations for the installed workspace only. Entirely absent from release builds. */
internal object WorkspaceDev {
    private val main = Handler(Looper.getMainLooper())
    private data class Target(val view: WeakReference<WebView>, val namespace: String, val target: String)
    private var targets = emptyMap<String, Target>()
    private var focus: Target? = null

    // A confirmation owns window focus, so a workspace behind it is never actionable.
    private fun browser(): WebView? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        fun find(view: View): WebView? {
            if (!view.isShown) return null
            if (view is WebView && view.tag == "sovra-plugin-workspace") return view
            if (view is ViewGroup) for (index in 0 until view.childCount) find(view.getChildAt(index))?.let { return it }
            return null
        }
        return WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.firstNotNullOfOrNull(::find)
    }

    private fun <T> onMain(work: () -> T): T {
        val result = AtomicReference<Result<T>>()
        val done = CountDownLatch(1)
        val expired = AtomicBoolean(false)
        main.post {
            if (!expired.get()) result.set(runCatching(work))
            done.countDown()
        }
        if (!done.await(3, TimeUnit.SECONDS)) {
            expired.set(true)
            throw DevError("busy", "The workspace did not respond in time. Inspect again before acting.")
        }
        return result.get().getOrThrow()
    }

    private fun call(view: WebView, namespace: String, request: JsonObject): JsonObject {
        val result = AtomicReference<String?>()
        val done = CountDownLatch(1)
        onMain {
            if (browser() !== view) throw DevError("stale_observation", "The workspace is no longer in front. Inspect again.")
            val adapter = view.context.assets.open("workspace-development.js").bufferedReader().use { it.readText() }
            val script = "(()=>{if(!window.__sovraDevelopment){$adapter}return window.__sovraDevelopment($request,${JsonPrimitive(namespace)});})()"
            view.evaluateJavascript(script) { value ->
                if (value.length <= 256 * 1024) result.set(value)
                done.countDown()
            }
        }
        if (!done.await(3, TimeUnit.SECONDS)) throw DevError("busy", "The workspace did not answer. Inspect before retrying; input may have been delivered.")
        val reply = result.get()?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
            ?: throw DevError("unavailable", "The workspace could not be inspected.")
        if ((reply["ok"] as? JsonPrimitive)?.booleanOrNull != true) throw DevError("unavailable", (reply["error"] as? JsonPrimitive)?.content?.take(400) ?: "Inspect the workspace again.")
        return reply["value"] as? JsonObject ?: throw DevError("unavailable", "The workspace returned an unreadable result.")
    }

    fun inspect(generation: Int, offset: Int): List<JsonObject> {
        targets = emptyMap()
        val view = onMain { browser() } ?: return emptyList()
        val namespace = "android-$generation"
        val result = call(view, namespace, buildJsonObject { put("action", "inspect") })
        val rows = result["elements"] as? JsonArray ?: return emptyList()
        val viewport = (result["viewport_width"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it > 0 } ?: return emptyList()
        val origin = onMain { IntArray(2).also { view.getLocationOnScreen(it) }.toList() to view.width }
        val scale = origin.second / viewport
        val seen = mutableMapOf<String, Target>()
        val elements = rows.take(160).mapIndexedNotNull { index, value ->
            val row = value as? JsonObject ?: return@mapIndexedNotNull null
            val privateId = (row["target"] as? JsonPrimitive)?.content?.takeIf { it.length <= 128 } ?: return@mapIndexedNotNull null
            val bounds = row["bounds"] as? JsonObject ?: return@mapIndexedNotNull null
            val coordinates = listOf("x", "y", "width", "height").map { (bounds[it] as? JsonPrimitive)?.doubleOrNull }
            if (coordinates.any { it == null || !it.isFinite() || kotlin.math.abs(it) > 100000 }) return@mapIndexedNotNull null
            val target = DevWire.targetId(generation, offset + index)
            seen[target] = Target(WeakReference(view), namespace, privateId)
            buildJsonObject {
                put("target", target)
                put("label", (row["label"] as? JsonPrimitive)?.content.orEmpty().take(400))
                put("role", (row["role"] as? JsonPrimitive)?.content.orEmpty().take(32))
                put("visible", (row["visible"] as? JsonPrimitive)?.booleanOrNull == true)
                put("disabled", (row["disabled"] as? JsonPrimitive)?.booleanOrNull != false)
                putJsonObject("bounds") {
                    put("x", origin.first[0] + (coordinates[0]!! * scale).roundToInt())
                    put("y", origin.first[1] + (coordinates[1]!! * scale).roundToInt())
                    put("width", (coordinates[2]!! * scale).roundToInt())
                    put("height", (coordinates[3]!! * scale).roundToInt())
                }
            }
        }
        targets = seen
        // Inspection replaces DOM target IDs, including the last focused field's ID.
        focus = focus?.takeIf { it.view.get() === view }?.copy(namespace = namespace, target = "")
        return elements
    }

    fun click(target: String): JsonObject? {
        val seen = targets[target] ?: run { focus = null; return null }
        val view = seen.view.get() ?: throw DevError("stale_observation", "Inspect the workspace again.")
        onMain { view.requestFocus() }
        val result = call(view, seen.namespace, buildJsonObject { put("action", "click"); put("target", seen.target) })
        focus = seen
        return result
    }

    fun type(text: String): JsonObject? {
        val seen = focus ?: return null
        val view = seen.view.get() ?: return null
        if (!onMain { browser() === view && view.hasFocus() }) return null
        return call(view, seen.namespace, buildJsonObject { put("action", "type"); put("text", text) })
    }

    fun scroll(target: String?, lines: Int): JsonObject? {
        val seen = if (target == null) focus else targets[target]
        seen ?: return null
        val view = seen.view.get() ?: return null
        return call(view, seen.namespace, buildJsonObject {
            put("action", "scroll"); put("lines", lines)
            if (target != null) put("target", seen.target)
        })
    }
}
