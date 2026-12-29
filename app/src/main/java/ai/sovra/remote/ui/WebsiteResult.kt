package ai.sovra.remote.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.UUID

/** One immutable page in the system browser. The listener lives only while its result is open. */
@Composable
internal fun OpenWebsite(html: String, openImmediately: Boolean = false, bundled: Boolean = false) {
    val context = LocalContext.current
    var opening by remember(html) { mutableStateOf(openImmediately) }
    var address by remember(html) { mutableStateOf<Uri?>(null) }
    var problem by remember(html) { mutableStateOf(false) }
    SButton("Open website", {
        problem = false
        val current = address
        if (current == null) opening = true
        else try { context.startActivity(Intent(Intent.ACTION_VIEW, current)) }
        catch (_: android.content.ActivityNotFoundException) { problem = true }
    }, variant = ButtonVariant.Primary)
    if (problem) SText("The website could not open. Try again.", tone = TextTone.Danger)
    LaunchedEffect(opening, html) {
        if (!opening) return@LaunchedEffect
        try {
            serveWebsite(html, bundled) { addressText ->
                withContext(Dispatchers.Main) {
                    val url = Uri.parse(addressText)
                    address = url
                    context.startActivity(Intent(Intent.ACTION_VIEW, url))
                }
            }
        } catch (_: IOException) {
            problem = true
        } catch (_: android.content.ActivityNotFoundException) {
            problem = true
        } finally {
            address = null
            opening = false
        }
    }
}

internal suspend fun serveWebsite(html: String, bundled: Boolean, ready: suspend (String) -> Unit) {
    withContext(Dispatchers.IO) {
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 500
            val path = "/${UUID.randomUUID()}/"
            val files = websiteFiles(html, bundled) ?: throw IOException("Invalid website")
            ready("http://127.0.0.1:${server.localPort}$path")
            while (isActive) {
                val socket = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                try {
                    socket.use {
                        it.soTimeout = 1500
                        val input = it.getInputStream().buffered()
                        val request = StringBuilder()
                        while (request.length < 8192 && !request.endsWith("\r\n\r\n")) {
                            val byte = input.read()
                            if (byte == -1) break
                            request.append(byte.toChar())
                        }
                        val line = request.toString().substringBefore("\r\n")
                        val parts = line.split(' ')
                        val target = parts.getOrNull(1)?.substringBefore('?').orEmpty()
                        val name = if (parts.size == 3 && parts[0] == "GET" && target.startsWith(path)) {
                            runCatching { java.net.URI(target).path.removePrefix(path).ifEmpty { "index.html" } }.getOrNull()
                        } else null
                        val body = files[name]?.toByteArray(Charsets.UTF_8)
                        val status = if (body != null) "200 OK" else "404 Not Found"
                        val type = when (name?.substringAfterLast('.')?.lowercase()) {
                            "js", "mjs" -> "text/javascript"
                            "html", "htm" -> "text/html; charset=utf-8"
                            "css" -> "text/css; charset=utf-8"
                            "svg" -> "image/svg+xml"
                            "json" -> "application/json"
                            else -> "text/plain; charset=utf-8"
                        }
                        val headers = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body?.size ?: 0}\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n"
                        it.getOutputStream().apply {
                            write(headers.toByteArray(Charsets.US_ASCII))
                            if (body != null) write(body)
                        }
                    }
                } catch (_: IOException) { /* The browser closed this request. */ }
            }
        }
    }
}

internal fun websiteFiles(text: String, bundled: Boolean): Map<String, String>? {
    if (!bundled) return mapOf("index.html" to text)
    val root = try { kotlinx.serialization.json.Json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject }
        catch (_: IllegalArgumentException) { null }
    val files = root?.get("files") as? kotlinx.serialization.json.JsonObject ?: return null
    if (files.size > 128 || "index.html" !in files) return null
    return files.mapValues { (name, data) ->
        if (name.contains('\\') || name.contains(':') || name.split('/').any { it.isEmpty() || it == "." || it == ".." }) return null
        (data as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
    }
}

/** Non-interactive preview. The full page opens in the external browser. */
@Composable
internal fun WebsiteThumbnail(html: String, modifier: Modifier, bundled: Boolean = false) {
    val p = LocalPalette.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(Radius.control),
        color = p.surfaceContainerLowest,
        border = BorderStroke(0.5.dp, p.hairline),
    ) {
        key(html) {
            val files = remember(html, bundled) { websiteFiles(html, bundled).orEmpty() }
            androidx.compose.ui.viewinterop.AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
                android.webkit.WebView(context).apply {
                    settings.javaScriptEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.blockNetworkLoads = true
                    importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    webViewClient = object : android.webkit.WebViewClient() {
                        override fun shouldInterceptRequest(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse {
                            val name = request.url.path?.removePrefix("/")
                            val text = if (request.url.scheme == "https" && request.url.host == "result.invalid") files[name] else null
                            val type = when (name?.substringAfterLast('.')) {
                                "css" -> "text/css"
                                "svg" -> "image/svg+xml"
                                else -> "text/plain"
                            }
                            return android.webkit.WebResourceResponse(type, "UTF-8", text.orEmpty().byteInputStream())
                        }
                        override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest) = true
                    }
                    val policy = "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src https://result.invalid data:; style-src https://result.invalid 'unsafe-inline'; frame-src 'none'; form-action 'none'\">"
                    loadDataWithBaseURL("https://result.invalid/", policy + files["index.html"].orEmpty(), "text/html", "UTF-8", null)
                }
            }, onReset = null, onRelease = { it.destroy() })
        }
    }
}
