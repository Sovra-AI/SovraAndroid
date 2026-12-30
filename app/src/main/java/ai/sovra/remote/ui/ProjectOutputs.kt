package ai.sovra.remote.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.ChatAttachment
import ai.sovra.remote.protocol.ChatMediaKind
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.SavedOutput
import ai.sovra.remote.protocol.toMediaItem
import ai.sovra.remote.protocol.transcript
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A pull on the conversation asks saved files to be read again, even when the message count did not change. */
internal val LocalReloadOutputs = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * The newest saved result, for a conversation that shows it itself where its turn ended.
 *
 * @param says the whole name of the button that opens it: "Open website".
 * @param openMore null while there is only this one.
 * @param picture null when there is none, or when the pane beside the conversation shows it.
 * @param beside that pane is open. It has the same buttons.
 */
internal class NewestResult(
    val says: String, val open: () -> Unit, val openMore: (() -> Unit)?,
    val picture: (@Composable (Modifier) -> Unit)?, val beside: Boolean,
)

internal val LocalNewestResult = compositionLocalOf<NewestResult?> { null }

/** Fixed geometry threshold so large fontScale on tablets never disables side-by-side panes. */
internal val CODE_SPLIT_WIDTH = 660.dp

/** Threshold above which tablets get a wider gutter and slightly roomier secondary pane. */
internal val CODE_EXPANDED_WIDTH = 840.dp

@Composable
internal fun ProjectOutputs(
    store: RemoteStore,
    session: String?,
    settled: Boolean,
    revision: Int?,
    livePreview: String? = null,
    externalReload: Int = 0,
    /** The conversation shows the newest result itself, from [LocalNewestResult], and not a row above it. */
    inConversation: Boolean = false,
    conversation: @Composable (List<SavedOutput>) -> Unit,
) {
    val p = LocalPalette.current
    var items by remember(session) { mutableStateOf(emptyList<SavedOutput>()) }
    var selected by remember(session) { mutableStateOf<SavedOutput?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var reload by remember(session) { mutableIntStateOf(0) }
    val generation = externalReload + reload
    LaunchedEffect(session, if (settled) revision else null, settled, livePreview, generation) {
        if (session == null || (!settled && livePreview == null)) return@LaunchedEffect
        do {
            val results = store.outputs(session)
            if (results is Outcome.Ok) items = results.value
            if (settled) break
            kotlinx.coroutines.delay(5000)
        } while (true)
    }
    val storeState by store.state.collectAsState()
    val inlineArtifactIds = remember(storeState.snapshot, storeState.chatUpdate, session) {
        if (session == null || storeState.snapshot?.chatSession != session) emptySet()
        else {
            val fromInspect = transcript(storeState.snapshot!!).messages.flatMap { it.mediaItems }.map { it.id }
            val fromMessages = storeState.chatUpdate.mediaItemsByMessage.values.flatten().map { it.id }
            (fromInspect + fromMessages).toSet()
        }
    }
    val files = items.filterNot { it.isProgressPreview || it.id in inlineArtifactIds }
    val latest = files.firstOrNull()?.takeIf { settled }
    var preview by remember(latest) { mutableStateOf<String?>(null) }
    CompositionLocalProvider(LocalReloadOutputs provides { reload += 1 }) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val split = latest != null && maxWidth >= CODE_SPLIT_WIDTH
            val pictured = latest != null && (latest.isWebsite || latest.kind == "picture")
            val previewed = split || (inConversation && pictured)
            LaunchedEffect(previewed, latest, session) {
                if (previewed && latest.kind != "file" && session != null) {
                    val mediaKind = latest.toMediaItem(session).mediaKind
                    if (mediaKind in setOf(ChatMediaKind.Document, ChatMediaKind.Code, ChatMediaKind.Table, ChatMediaKind.Webpage, ChatMediaKind.Diagram, ChatMediaKind.Screen)) {
                        val result = store.fetchOutput(session, latest)
                        if (result is Outcome.Ok) {
                            preview = result.value.toString(Charsets.UTF_8)
                        }
                    } else {
                        preview = null
                    }
                }
            }
            CodePanes(
                Modifier.fillMaxSize(),
                hasDetail = latest != null && (split || !inConversation),
                split = split,
                conversation = {
                    val newest = latest?.takeIf { inConversation }?.let {
                        val text = preview
                        NewestResult(
                            says = openName(it), open = { selected = it }, openMore = if (files.size > 1) ({ choosing = true }) else null,
                            picture = if (split || text == null || !pictured) null else { where -> WebsiteThumbnail(text, where, bundled = it.kind == "static_website") },
                            beside = split,
                        )
                    }
                    CompositionLocalProvider(LocalNewestResult provides newest) { conversation(items.filter { it.isProgressPreview }) }
                },
                detailAbove = true,
            ) {
                if (latest != null && (split || !inConversation)) {
                    val body: @Composable ColumnScope.() -> Unit = {
                        if (split) {
                            SText("Result", Modifier.semantics { heading() }, style = Type.sectionTitle)
                            SText(latest.title, style = Type.body, tone = TextTone.Secondary)
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Space.small),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            SButton(
                                openName(latest),
                                { selected = latest },
                                modifier = Modifier.weight(1f),
                                variant = ButtonVariant.Primary,
                            )
                            if (files.size > 1) {
                                SButton("More results", { choosing = true }, compact = true)
                            }
                        }
                        if (split) {
                            preview?.let { text ->
                                if (latest.isWebsite || latest.kind == "picture") {
                                    WebsiteThumbnail(
                                        text,
                                        Modifier.weight(1f).fillMaxWidth(),
                                        bundled = latest.kind == "static_website",
                                    )
                                } else {
                                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                                        SText(text.take(8000), style = Type.caption)
                                    }
                                }
                            }
                        }
                    }
                    if (split) {
                        Surface(
                            modifier = Modifier.fillMaxHeight().fillMaxWidth(),
                            shape = RoundedCornerShape(Radius.card),
                            color = p.surfaceContainerLow,
                            border = if (inConversation) null else BorderStroke(0.5.dp, p.hairline),
                        ) {
                            Column(
                                Modifier.fillMaxSize().padding(Space.medium),
                                verticalArrangement = Arrangement.spacedBy(Space.small),
                                content = body,
                            )
                        }
                    } else {
                        Column(
                            Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(Space.small),
                            content = body,
                        )
                    }
                }
            }
        }
    }
    if (session == null) return
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        containerColor = p.surface,
        title = { SText("Saved results", style = Type.sectionTitle) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                files.forEach { item ->
                    SButton(item.title, { choosing = false; selected = item }, Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = { SButton("Close", { choosing = false }) },
    )
    selected?.let { item ->
        key(item) {
            if (item.kind == "file") {
                FileArtifact(store, session, ChatAttachment(item.id, item.fileName, item.mime)) { selected = null }
            } else {
                ResultDetail(store, session, item) { selected = null }
            }
        }
    }
}

private fun openName(result: SavedOutput) = if (result.isWebsite) "Open website" else "Open ${result.title}"

@Composable
internal fun FileArtifact(store: RemoteStore, session: String, file: ChatAttachment, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        containerColor = LocalPalette.current.surface,
        title = { SText("Artifacts", style = Type.sectionTitle) },
        text = { AttachmentButton(store, session, file) },
        confirmButton = { SButton("Close", close) },
    )
}

/**
 * Only the placement changes when a fold opens. Both slots keep their drafts and scroll state.
 * Uses a hinge-safe center gutter (16 dp on foldables, 20 dp on wide tablets) and keeps the
 * secondary/leading pane ≤ 42% on foldable-width screens (660..840 dp).
 */
@Composable
internal fun CodePanes(
    modifier: Modifier,
    hasDetail: Boolean,
    split: Boolean,
    conversation: @Composable () -> Unit,
    detailAbove: Boolean = false,
    detailLeading: Boolean = false,
    splitGap: Dp? = null,
    /** How much of the width the detail takes, when it is not the usual share. */
    detailShare: Float? = null,
    detail: @Composable () -> Unit,
) {
    androidx.compose.ui.layout.Layout(
        modifier = modifier,
        content = {
            Box(Modifier.fillMaxSize()) { conversation() }
            Box { detail() }
        },
    ) { children, bounds ->
        val expanded = bounds.maxWidth >= CODE_EXPANDED_WIDTH.roundToPx()
        val gap = when {
            !hasDetail -> 0
            split -> (splitGap ?: if (expanded) 20.dp else 16.dp).roundToPx()
            else -> Space.small.roundToPx()
        }
        val available = (bounds.maxWidth - gap).coerceAtLeast(0)
        val fraction = detailShare ?: if (expanded) 0.44f else 0.40f
        val panelWidth = if (split) (available * fraction).toInt().coerceAtLeast(1) else bounds.maxWidth
        val panel = children[1].measure(bounds.copy(minWidth = 0, maxWidth = panelWidth, minHeight = 0))
        val talkWidth = if (split) (available - panelWidth).coerceAtLeast(1) else bounds.maxWidth
        val talkHeight = if (split) bounds.maxHeight else (bounds.maxHeight - panel.height - gap).coerceAtLeast(0)
        val talk = children[0].measure(Constraints.fixed(talkWidth, talkHeight))
        layout(bounds.maxWidth, bounds.maxHeight) {
            if (split) {
                if (detailLeading) {
                    panel.placeRelative(0, 0)
                    talk.placeRelative(panelWidth + gap, 0)
                } else {
                    talk.placeRelative(0, 0)
                    panel.placeRelative(talkWidth + gap, 0)
                }
            } else {
                talk.placeRelative(0, if (detailAbove) panel.height + gap else 0)
                panel.placeRelative(0, if (detailAbove) 0 else talkHeight + gap)
            }
        }
    }
}

@Composable
private fun ResultDetail(store: RemoteStore, session: String, item: SavedOutput, close: () -> Unit) {
    val storeState by store.state.collectAsState()
    val mediaItem = remember(session, item) { item.toMediaItem(session) }
    var data by remember { mutableStateOf<ByteArray?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val save = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(if (item.kind == "static_website") "application/zip" else item.mime),
    ) { uri ->
        val bytes = data
        if (uri != null && bytes != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    (resolver.openOutputStream(uri) ?: throw IOException()).use { output ->
                        if (item.kind == "static_website") {
                            val files = websiteFiles(bytes.toString(Charsets.UTF_8), true) ?: throw IOException()
                            ZipOutputStream(output).use { zip ->
                                for ((name, contents) in files) {
                                    zip.putNextEntry(ZipEntry(name))
                                    zip.write(contents.toByteArray(Charsets.UTF_8))
                                    zip.closeEntry()
                                }
                            }
                        } else {
                            output.write(bytes)
                        }
                    }
                }
            } catch (_: IOException) {
                problem = "The file could not be saved. Try another location."
            } catch (_: SecurityException) {
                problem = "Choose a location where Sovra can save the file."
            }
        }
    }
    LaunchedEffect(item, retry) {
        if (mediaItem.mediaKind in setOf(ChatMediaKind.Document, ChatMediaKind.Code, ChatMediaKind.Table, ChatMediaKind.Webpage, ChatMediaKind.Diagram, ChatMediaKind.Screen)) {
            when (val result = store.fetchOutput(session, item)) {
                is Outcome.Ok -> data = result.value
                is Outcome.Failed -> problem = result.message
            }
        }
    }
    FullScreenMediaViewer(
        store = store,
        deviceId = storeState.desktop?.address?.device,
        item = mediaItem,
        initialBytes = data,
        onClose = close,
        onSaveCustom = if (item.kind == "static_website" && data != null) {
            {
                val name = item.fileName.substringAfterLast('/')
                save.launch(name.substringBeforeLast('.') + ".zip")
            }
        } else null,
    )
    problem?.let { msg ->
        AlertDialog(
            onDismissRequest = { problem = null },
            title = { SText(item.title) },
            text = { SText(msg, tone = TextTone.Danger) },
            confirmButton = { SButton("Try again", { problem = null; retry++ }) },
            dismissButton = { SButton("Close", { problem = null; close() }) },
        )
    }
}

@Composable
internal fun CodePreview(store: RemoteStore, session: String, item: SavedOutput, caption: String) {
    val p = LocalPalette.current
    var page by remember(session, item.title) { mutableStateOf<Pair<String, Boolean>?>(null) }
    var picture by remember(session, item.title) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val state by store.state.collectAsState()
    val online = state.phase == ai.sovra.remote.data.Phase.Connected
    LaunchedEffect(session, item, attempt, online) {
        if (!online) return@LaunchedEffect
        failed = false
        val result = store.fetchOutput(session, item)
        if (result is Outcome.Ok && item.kind != "preview_png") {
            page = result.value.toString(Charsets.UTF_8) to (item.kind == "preview_website")
            picture = null
            return@LaunchedEffect
        }
        val image = if (result is Outcome.Ok) withContext(Dispatchers.Default) {
            try {
                val png = android.util.Base64.decode(result.value, android.util.Base64.NO_WRAP)
                val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(png, 0, png.size, size)
                if (size.outWidth in 1..2048 && size.outHeight in 1..2048) {
                    android.graphics.BitmapFactory.decodeByteArray(png, 0, png.size)
                } else null
            } catch (_: IllegalArgumentException) {
                null
            }
        } else null
        if (image == null) failed = true else { picture = image; page = null }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.card),
        color = p.surfaceContainerLow,
        border = BorderStroke(0.5.dp, p.hairline),
    ) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            SText(caption, style = Type.caption, tone = TextTone.Secondary)
            page?.let { (html, bundled) -> WebsiteThumbnail(html, Modifier.fillMaxWidth().height(180.dp), bundled) }
            picture?.let {
                androidx.compose.foundation.Image(
                    it.asImageBitmap(),
                    "Screenshot of the work in progress",
                    Modifier.fillMaxWidth().heightIn(max = 240.dp),
                )
            }
            if (failed) SButton("Retry preview", { attempt++ }, compact = true)
        }
    }
}
