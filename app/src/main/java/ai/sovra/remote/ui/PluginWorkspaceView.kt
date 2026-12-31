package ai.sovra.remote.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.*
import java.io.ByteArrayInputStream
import java.util.UUID
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

/** The browser remains mounted behind the confirmation, keeping unsaved fields intact. */
@Composable
fun PluginWorkspaceView(skill: Skill, store: RemoteStore, onClose: () -> Unit) {
    var workspace by remember { mutableStateOf<PluginWorkspace?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var leaving by remember { mutableStateOf(false) }
    var reopening by remember { mutableStateOf(false) }
    val page = remember { WorkspacePage() }
    var asking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val p = LocalPalette.current
    fun reopen() { workspace = null; attempt++ }
    // Leaves at once when everything is saved; otherwise the person decides.
    fun leave(ask: () -> Unit, go: () -> Unit) {
        if (workspace == null) return go()
        if (asking) return
        asking = true
        scope.launch {
            val unsaved = page.unsaved()
            asking = false
            if (unsaved) ask() else go()
        }
    }
    fun close() = leave({ leaving = true }, onClose)
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        SystemBarsMatch(p.dark)
        BackHandler { close() }
        Column(Modifier.fillMaxSize().background(p.canvas).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(Space.small), horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = ::close, modifier = Modifier.heightIn(min = 44.dp)) { Text("Close", color = p.link) }
                Text(workspace?.title ?: skill.title, modifier = Modifier.weight(1f).padding(vertical = Space.small), color = p.text)
                if (workspace != null) TextButton(onClick = { leave({ reopening = true }, ::reopen) }, modifier = Modifier.heightIn(min = 44.dp)) { Text("Reopen", color = p.link) }
            }
            val opened = workspace
            if (opened != null) key(opened.id) { WorkspaceBrowser(opened, store, page, Modifier.weight(1f)) }
            else PullToUpdate(onUpdate = { attempt++ }, Modifier.weight(1f).fillMaxWidth()) {
                // A pull retries the open. The live workspace does not: reloading it would drop unsaved writing.
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.medium),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (problem == null) { CircularProgressIndicator(); Text("Opening your workspace…", color = p.text) }
                    else { Text(problem.orEmpty(), color = p.text); Button(onClick = { attempt++ }) { Text("Try again") } }
                }
            }
        }
        if (leaving || reopening) AlertDialog(
            onDismissRequest = { leaving = false; reopening = false },
            containerColor = p.surface,
            title = { Text(if (reopening) "Reopen saved workspace?" else "Close this workspace?") },
            text = { Text("Save unfinished changes before continuing. Your saved work stays available on your computer and phone.") },
            confirmButton = { TextButton(onClick = {
                if (reopening) reopen() else onClose()
                reopening = false; leaving = false
            }) { Text(if (reopening) "Reopen workspace" else "Close workspace", color = p.link) } },
            dismissButton = { TextButton(onClick = { leaving = false; reopening = false }) { Text("Keep working", color = p.link) } },
        )
    }
    LaunchedEffect(attempt) {
        problem = null
        when (val result = store.openWorkspace(skill.workspace ?: return@LaunchedEffect)) {
            is Outcome.Ok -> workspace = result.value
            is Outcome.Failed -> problem = result.message
        }
    }
}

/** The page reaches behind the system bars, so their icons must stay readable on its colour. */
@Composable
internal fun SystemBarsMatch(dark: Boolean) {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: return
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

// A unique, intercepted origin permits the origin-scoped bridge. Frames, workers,
// forms, networking and browser storage remain unavailable to publisher code.
private const val WORKSPACE_POLICY = "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self'; font-src 'none'; connect-src 'none'; media-src 'none'; object-src 'none'; frame-src 'none'; worker-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'; sandbox allow-scripts allow-same-origin; webrtc 'block'"

@SuppressLint("SetJavaScriptEnabled") // Only verified installed assets, with a restrictive CSP and origin-bound messages.
@Composable
private fun WorkspaceBrowser(workspace: PluginWorkspace, store: RemoteStore, page: WorkspacePage, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val origin = remember { "https://${UUID.randomUUID()}.sovra-workspace.invalid" }
    var browser by remember { mutableStateOf<WebView?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val theme = LocalPalette.current.workspaceTheme(LocalDensity.current.fontScale)
    val latestTheme by rememberUpdatedState(theme)
    var closed by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(false) }
    val supported = remember { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }
    fun allowed(url: Uri): Boolean = url.scheme == "https" && url.authority == Uri.parse(origin).authority && url.encodedQuery == null && url.encodedFragment == null && url.encodedPath?.removePrefix("/") in workspace.assets
    DisposableEffect(workspace.id) {
        onDispose {
            closed = true
            page.evaluate = null
            browser?.apply { stopLoading(); WebViewCompat.removeWebMessageListener(this, "sovraHost"); destroy() }
            store.launch { store.closeWorkspace(workspace.id) }
        }
    }
    if (!supported) {
        Text("Update Android System WebView to open this workspace. Your saved work is kept.", modifier.padding(Space.medium), color = LocalPalette.current.text)
        return
    }
    Column(modifier) {
        problem?.let { Text(it, Modifier.padding(Space.small), color = LocalPalette.current.danger) }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    tag = "sovra-plugin-workspace"
                    browser = this
                    page.waiting = false
                    page.evaluate = { script, reply -> evaluateJavascript(script, reply) }
                    settings.javaScriptEnabled = true
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.setSupportMultipleWindows(false)
                    settings.blockNetworkLoads = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.domStorageEnabled = false
                    settings.databaseEnabled = false
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.mediaPlaybackRequiresUserGesture = true
                    // This app uses WebView only for isolated plugin workspaces.
                    CookieManager.getInstance().setAcceptCookie(false)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                    isSaveEnabled = false
                    setDownloadListener { _, _, _, _, _ -> }
                    webChromeClient = object : WebChromeClient() {
                        override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
                        override fun onShowFileChooser(webView: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean { callback.onReceiveValue(null); return true }
                        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) { callback.invoke(origin, false, false) }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                            val path = request.url.encodedPath?.removePrefix("/")
                            val text = if (request.method == "GET" && allowed(request.url)) workspace.assets[path] else null
                            return WebResourceResponse(
                                path?.let(::workspaceMime) ?: "text/plain", "UTF-8", if (text == null) 403 else 200,
                                if (text == null) "Blocked" else "OK",
                                mapOf("Content-Security-Policy" to WORKSPACE_POLICY, "Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"),
                                ByteArrayInputStream((text ?: "").toByteArray(Charsets.UTF_8)),
                            )
                        }
                        override fun onPageFinished(view: WebView, url: String) { view.evaluateJavascript("window.__sovraTheme?.($latestTheme)", null) }
                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) problem = "This workspace could not finish opening. Reopen to try again; your saved work is kept."
                        }
                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                            closed = true; page.evaluate = null; problem = "This workspace stopped. Reopen your last saved copy to continue."; return true
                        }
                    }
                    WebViewCompat.addWebMessageListener(this, "sovraHost", setOf(origin)) { view, message, source, main, _ ->
                        val text = runCatching { message.data }.getOrNull()
                        if (!closed && !waiting && main && source.toString().trimEnd('/') == origin && text != null && utf8Length(text) <= 66560) {
                            val request = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                            val id = (request?.get("request_id") as? JsonPrimitive)?.longOrNull
                            if (id != null && id in 1..4_294_967_295) {
                                waiting = true; page.waiting = true
                                scope.launch {
                                    val result = store.workspaceMessage(workspace, text)
                                    if (!closed) {
                                        val reply = when (result) {
                                            is Outcome.Ok -> result.value
                                            is Outcome.Failed -> {
                                                closed = true
                                                buildJsonObject { put("version", 1); put("request_id", id); put("status", "error"); put("fatal", true); put("message", result.message) }
                                            }
                                        }
                                        waiting = false; page.waiting = false
                                        view.evaluateJavascript("window.__sovraReceive($reply)", null)
                                    }
                                }
                            }
                        }
                    }
                    WebViewCompat.addDocumentStartJavaScript(this, "Object.defineProperty(window,'ipc',{value:Object.freeze({postMessage:message=>sovraHost.postMessage(message)})});\n" + workspace.bridge, setOf(origin))
                    loadUrl("$origin/${workspace.entry}")
                }
            },
            update = { it.evaluateJavascript("window.__sovraTheme?.($theme)", null) },
        )
    }
}
