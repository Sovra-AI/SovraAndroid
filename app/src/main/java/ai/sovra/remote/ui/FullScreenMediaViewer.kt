/*
 * Edge-to-edge full-screen media viewer for inline chat items, recordings and saved outputs.
 * Supports pinch-to-zoom Image, multi-page PdfRenderer PDF, full-screen Audio player,
 * scrollable Document/Markdown reader, scrollable Table grid, line-numbered Code viewer,
 * safe non-JS Webpage/Diagram preview, and File/Video Open/Share/Save actions.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.AUDIO_SPEED_OPTIONS
import ai.sovra.remote.data.CachedMedia
import ai.sovra.remote.data.MediaCache
import ai.sovra.remote.data.PhoneAudioPlayer
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.ChatMediaItem
import ai.sovra.remote.protocol.ChatMediaKind
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.formatMediaDuration
import ai.sovra.remote.protocol.formatMediaSize
import ai.sovra.remote.protocol.parseTable
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun FullScreenMediaViewer(
    store: RemoteStore,
    deviceId: String?,
    item: ChatMediaItem,
    initialCached: CachedMedia? = null,
    initialBytes: ByteArray? = null,
    onClose: () -> Unit,
    onSaveCustom: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val cache = remember(context) { MediaCache.get(context) }
    val state by store.state.collectAsState()
    val effectiveDeviceId = deviceId ?: state.desktop?.address?.device
    val scope = rememberCoroutineScope()

    var cached by remember(effectiveDeviceId, item.id, initialCached) {
        mutableStateOf(initialCached ?: cache.peek(effectiveDeviceId, item, thumbnail = false))
    }
    var downloading by remember(effectiveDeviceId, item.id) { mutableStateOf(false) }
    var downloadedBytes by remember(effectiveDeviceId, item.id) { mutableLongStateOf(0L) }
    var totalBytes by remember(effectiveDeviceId, item.id) { mutableLongStateOf(item.sizeBytes ?: 0L) }
    var error by remember(effectiveDeviceId, item.id) { mutableStateOf<String?>(null) }
    var notice by remember(item.id) { mutableStateOf<String?>(null) }
    var retry by remember(item.id) { mutableIntStateOf(0) }

    val textContent = remember(cached, initialBytes, item.previewText, item.mediaKind) {
        when {
            initialBytes != null && item.mediaKind in setOf(
                ChatMediaKind.Document, ChatMediaKind.Code, ChatMediaKind.Table,
                ChatMediaKind.Webpage, ChatMediaKind.Diagram, ChatMediaKind.Screen,
            ) -> String(initialBytes, 0, minOf(initialBytes.size, MAX_VIEWER_TEXT_BYTES), Charsets.UTF_8) to (initialBytes.size > MAX_VIEWER_TEXT_BYTES)
            cached != null && item.mediaKind in setOf(
                ChatMediaKind.Document, ChatMediaKind.Code, ChatMediaKind.Table,
                ChatMediaKind.Webpage, ChatMediaKind.Diagram, ChatMediaKind.Screen,
            ) -> readTextBounded(cached!!.file, MAX_VIEWER_TEXT_BYTES)
            item.previewText != null -> item.previewText to false
            else -> null
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(item.effectiveMime),
    ) { uri ->
        val src = cached?.file
        val bytes = initialBytes
        if (uri != null && (src != null || bytes != null)) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    (context.contentResolver.openOutputStream(uri) ?: throw IOException()).use { out ->
                        if (src != null) src.inputStream().use { it.copyTo(out) }
                        else if (bytes != null) out.write(bytes)
                    }
                }
                notice = "Saved a copy."
            } catch (_: IOException) {
                notice = "Could not save this file. Try another location."
            } catch (_: SecurityException) {
                notice = "Choose a location where Sovra can save this file."
            }
        }
    }

    LaunchedEffect(effectiveDeviceId, item.id, retry) {
        if (cached != null || initialBytes != null) return@LaunchedEffect
        downloading = true
        error = null
        downloadedBytes = 0L
        try {
            when (val result = cache.getOrFetch(
                store = store,
                deviceId = effectiveDeviceId,
                item = item,
                thumbnail = false,
                onProgress = { done, total ->
                    downloadedBytes = done
                    if (total > 0L) totalBytes = total
                },
            )) {
                is Outcome.Ok -> {
                    cached = result.value
                    totalBytes = result.value.totalBytes
                }
                is Outcome.Failed -> error = result.message
            }
        } finally {
            downloading = false
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        SystemBarsMatch(p.dark)
        BackHandler(onBack = onClose)
        Column(
            Modifier
                .fillMaxSize()
                .background(p.canvas)
                .safeDrawingPadding(),
        ) {
            // Top bar
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .padding(horizontal = Space.compact, vertical = Space.compact),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.compact),
            ) {
                IconAction(SovraIcons.Close, "Close viewer", onClose)
                Column(Modifier.weight(1f)) {
                    SText(
                        item.title,
                        Modifier.semantics { heading() },
                        style = Type.label,
                        maxLines = 1,
                    )
                    val meta = listOfNotNull(
                        mediaKindLabel(item),
                        item.durationMs?.let(::formatMediaDuration),
                        (cached?.totalBytes ?: item.sizeBytes)?.let(::formatMediaSize),
                    ).joinToString(" · ")
                    if (meta.isNotEmpty()) SText(meta, style = Type.caption, tone = TextTone.Secondary, maxLines = 1)
                }
                val copyableText = textContent?.first
                if (!copyableText.isNullOrEmpty()) {
                    IconAction(SovraIcons.Document, "Copy text", {
                        notice = if (copyTextToClipboard(context, item.title, copyableText)) "Copied." else "Could not copy all text."
                    })
                }
                val readyFile = cached?.file
                if (readyFile != null) {
                    IconAction(SovraIcons.Share, "Share ${item.title}", {
                        notice = shareMediaFile(context, readyFile, cached?.mime ?: item.effectiveMime, item.title)
                    })
                    IconAction(SovraIcons.Download, "Save ${item.title}", {
                        if (onSaveCustom != null) onSaveCustom() else saveLauncher.launch(item.fileName)
                    })
                } else if (onSaveCustom != null && initialBytes != null) {
                    IconAction(SovraIcons.Download, "Save ${item.title}", onSaveCustom)
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))

            notice?.let { msg ->
                SText(msg, Modifier.fillMaxWidth().background(p.hover).padding(horizontal = Space.medium, vertical = Space.compact), style = Type.caption, tone = TextTone.Secondary)
            }

            // Content body
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    downloading && textContent == null -> Column(
                        Modifier.align(Alignment.Center).padding(Space.large).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        if (totalBytes > 0L) {
                            LinearProgressIndicator(
                                progress = { (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                                color = p.ring,
                                trackColor = p.hover,
                            )
                            SText(
                                "Loading ${formatMediaSize(downloadedBytes)} / ${formatMediaSize(totalBytes)}",
                                style = Type.caption,
                                tone = TextTone.Secondary,
                            )
                        } else {
                            CircularProgressIndicator(color = p.ring)
                            SText("Opening ${item.title}…", style = Type.caption, tone = TextTone.Secondary)
                        }
                    }

                    error != null && cached == null && initialBytes == null && textContent == null -> Column(
                        Modifier.align(Alignment.Center).padding(Space.large),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        SText(error.orEmpty(), tone = TextTone.Danger)
                        SButton("Try again", { retry += 1 }, variant = ButtonVariant.Primary)
                    }

                    item.mediaKind == ChatMediaKind.Audio -> FullScreenAudioBody(
                        item = item,
                        cached = cached,
                        onOpenExternal = {
                            cached?.let { notice = openMediaExternally(context, it.file, it.mime) }
                        },
                    )

                    item.mediaKind == ChatMediaKind.Image -> {
                        val file = cached?.file
                        if (file != null) ZoomableImageBody(file = file, title = item.title)
                        else if (initialBytes != null) ZoomableImageBytesBody(bytes = initialBytes, title = item.title)
                    }

                    item.mediaKind == ChatMediaKind.Pdf -> {
                        val file = cached?.file
                        if (file != null) PdfMultiPageBody(file = file)
                    }

                    item.mediaKind == ChatMediaKind.Document || item.mediaKind == ChatMediaKind.Screen -> {
                        val (text, truncated) = textContent ?: ("" to false)
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.medium),
                            verticalArrangement = Arrangement.spacedBy(Space.small),
                        ) {
                            if (truncated) {
                                SText("Showing the first 512 KB. Save or open externally for the whole file.", style = Type.caption, tone = TextTone.Warning)
                            }
                            Markdown(text)
                        }
                    }

                    item.mediaKind == ChatMediaKind.Table -> {
                        val (text, truncated) = textContent ?: ("" to false)
                        FullScreenTableBody(text = text, fileName = item.fileName, mime = item.effectiveMime, fileTruncated = truncated)
                    }

                    item.mediaKind == ChatMediaKind.Code -> {
                        val (text, truncated) = textContent ?: ("" to false)
                        FullScreenCodeBody(text = text, language = item.language, fileTruncated = truncated)
                    }

                    item.mediaKind == ChatMediaKind.Webpage || item.mediaKind == ChatMediaKind.Diagram -> {
                        val (raw, truncated) = textContent ?: ("" to false)
                        Column(
                            Modifier.fillMaxSize().padding(Space.medium),
                            verticalArrangement = Arrangement.spacedBy(Space.small),
                        ) {
                            if (truncated) {
                                SText("Showing the first 512 KB.", style = Type.caption, tone = TextTone.Warning)
                            }
                            val html = remember(raw, item.mediaKind) {
                                if (item.mediaKind == ChatMediaKind.Diagram && raw.trimStart().startsWith("<svg", ignoreCase = true)) {
                                    "<html><body style='margin:0;padding:12px;'>$raw</body></html>"
                                } else raw
                            }
                            if (html.trimStart().startsWith("<", ignoreCase = true)) {
                                WebsiteThumbnail(html, Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(Radius.card)))
                            } else {
                                SelectionContainer {
                                    Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                                        SText(raw, style = Type.body.copy(fontFamily = FontFamily.Monospace))
                                    }
                                }
                            }
                            if (item.mediaKind == ChatMediaKind.Webpage) {
                                OpenWebsite(raw, openImmediately = false)
                            }
                        }
                    }

                    else -> Column(
                        Modifier.align(Alignment.Center).padding(Space.large),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.medium),
                    ) {
                        Box(Modifier.size(64.dp).clip(CircleShape).background(p.selection), contentAlignment = Alignment.Center) {
                            SIcon(mediaKindIcon(item.mediaKind), null, tint = p.link, size = 32.dp)
                        }
                        SText(item.fileName, style = Type.sectionTitle)
                        val info = listOfNotNull(
                            mediaKindLabel(item),
                            item.durationMs?.let(::formatMediaDuration),
                            (cached?.totalBytes ?: item.sizeBytes)?.let(::formatMediaSize),
                        ).joinToString(" · ")
                        if (info.isNotEmpty()) SText(info, tone = TextTone.Secondary)
                        if (item.fileName.endsWith(".mkv", ignoreCase = true)) {
                            SText("MKV files usually play best in an external video player.", style = Type.caption, tone = TextTone.Muted)
                        }
                        val ready = cached
                        if (ready != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                                SButton("Open with", {
                                    notice = openMediaExternally(context, ready.file, ready.mime)
                                }, variant = ButtonVariant.Primary)
                                SButton("Share", {
                                    notice = shareMediaFile(context, ready.file, ready.mime, item.title)
                                }, variant = ButtonVariant.Secondary)
                            }
                            SButton("Save a copy", {
                                if (onSaveCustom != null) onSaveCustom() else saveLauncher.launch(item.fileName)
                            }, variant = ButtonVariant.Ghost)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FullScreenAudioBody(
    item: ChatMediaItem,
    cached: CachedMedia?,
    onOpenExternal: () -> Unit,
) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val player = remember(context) { PhoneAudioPlayer.shared(context) }
    val audioState by player.state.collectAsState()
    val isActive = audioState.activeKey == item.id
    val isPlaying = isActive && audioState.isPlaying
    val isLoading = isActive && audioState.isLoading
    val durationMs = if (isActive && audioState.durationMs > 0L) audioState.durationMs else (cached?.durationMs ?: item.durationMs ?: 0L)
    val positionMs = if (isActive) audioState.positionMs else 0L
    var dragging by remember(item.id) { mutableStateOf(false) }
    var dragValue by remember(item.id) { mutableFloatStateOf(0f) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.large),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.large, Alignment.CenterVertically),
    ) {
        Box(
            Modifier.size(96.dp).clip(CircleShape).background(p.selection),
            contentAlignment = Alignment.Center,
        ) {
            SIcon(SovraIcons.Volume, null, tint = p.link, size = 44.dp)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            SText(item.title, style = Type.sectionTitle)
            SText(item.fileName, style = Type.caption, tone = TextTone.Secondary)
        }
        Column(Modifier.fillMaxWidth()) {
            val sliderMax = durationMs.coerceAtLeast(1L).toFloat()
            val shown = if (dragging) dragValue else positionMs.toFloat().coerceIn(0f, sliderMax)
            Slider(
                value = shown,
                onValueChange = {
                    dragging = true
                    dragValue = it
                },
                onValueChangeFinished = {
                    dragging = false
                    if (isActive) player.seekTo(dragValue.toLong())
                },
                valueRange = 0f..sliderMax,
                enabled = isActive && durationMs > 0L,
                colors = SliderDefaults.colors(
                    thumbColor = p.ring,
                    activeTrackColor = p.ring,
                    inactiveTrackColor = p.hover,
                ),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SText(formatMediaDuration(if (dragging) dragValue.toLong() else positionMs), style = Type.caption, tone = TextTone.Secondary)
                SText(if (durationMs > 0L) formatMediaDuration(durationMs) else "--:--", style = Type.caption, tone = TextTone.Secondary)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.large)) {
            IconAction(
                icon = SovraIcons.Rewind15,
                label = "Back 15 seconds",
                onClick = { player.seekBy(-15_000L) },
                enabled = isActive,
                background = p.hover,
                size = 52.dp,
            )
            Box(
                Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(p.primary)
                    .clickable(enabled = !isLoading && (cached != null || isActive), role = Role.Button, onClickLabel = if (isPlaying) "Pause" else "Play") {
                        if (isActive && audioState.file != null) {
                            player.togglePlayPause(item.id)
                        } else if (cached != null) {
                            player.playFile(item.id, item.title, cached.file, cached.durationMs ?: item.durationMs ?: 0L)
                        }
                    }
                    .semantics { contentDescription = if (isPlaying) "Pause" else "Play" },
                contentAlignment = Alignment.Center,
            ) {
                if (isLoading) CircularProgressIndicator(Modifier.size(28.dp), color = p.primaryForeground, strokeWidth = 2.dp)
                else SIcon(if (isPlaying) SovraIcons.Pause else SovraIcons.Play, null, tint = p.primaryForeground, size = 32.dp)
            }
            IconAction(
                icon = SovraIcons.Forward15,
                label = "Forward 15 seconds",
                onClick = { player.seekBy(15_000L) },
                enabled = isActive,
                background = p.hover,
                size = 52.dp,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            AUDIO_SPEED_OPTIONS.forEach { speed ->
                val selected = kotlin.math.abs(audioState.speed - speed) < 0.05f
                SButton(
                    speedLabel(speed),
                    { player.setSpeed(speed) },
                    compact = true,
                    variant = if (selected) ButtonVariant.Primary else ButtonVariant.Secondary,
                    says = "Playback speed ${speedLabel(speed)}",
                )
            }
        }
        val err = if (isActive) audioState.error else null
        if (err != null) {
            SText(err, tone = TextTone.Danger, style = Type.caption)
            SButton("Open in another app", onOpenExternal, variant = ButtonVariant.Secondary)
        }
    }
}

@Composable
private fun ZoomableImageBody(file: File, title: String) {
    var bitmap by remember(file) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file) {
        bitmap = withContext(Dispatchers.IO) { decodeSampledBitmap(file, maxSidePx = 2048) }
    }
    bitmap?.let { ZoomableBitmap(it, title) } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        SText("Could not display this image.", tone = TextTone.Secondary)
    }
}

@Composable
private fun ZoomableImageBytesBody(bytes: ByteArray, title: String) {
    val bitmap = remember(bytes) {
        runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }
    bitmap?.let { ZoomableBitmap(it, title) } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        SText("Could not display this image.", tone = TextTone.Secondary)
    }
}

@Composable
private fun ZoomableBitmap(bitmap: Bitmap, title: String) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1.1f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        scale = 2.5f
                    }
                })
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val next = (scale * zoom).coerceIn(1f, 5f)
                    scale = next
                    offset = if (next <= 1.01f) Offset.Zero else offset + pan
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap.asImageBitmap(),
            contentDescription = title,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y,
                ),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun PdfMultiPageBody(file: File) {
    val p = LocalPalette.current
    var pageCount by remember(file) { mutableIntStateOf(0) }
    var failed by remember(file) { mutableStateOf(false) }

    LaunchedEffect(file) {
        val count = withContext(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { it.pageCount }
                }
            }.getOrDefault(-1)
        }
        if (count > 0) pageCount = count else failed = true
    }

    if (failed) {
        Box(Modifier.fillMaxSize().padding(Space.large), contentAlignment = Alignment.Center) {
            SText("This PDF could not be displayed. Save or open it in another app.", tone = TextTone.Secondary)
        }
        return
    }
    if (pageCount == 0) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = p.ring)
        }
        return
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = Space.small, vertical = Space.small),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        items(pageCount, key = { it }) { index ->
            var pageBitmap by remember(file, index) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(file, index) {
                pageBitmap = withContext(Dispatchers.IO) { renderPdfPage(file, index, maxWidthPx = 1080)?.first }
            }
            DisposableEffect(pageBitmap) {
                val bmp = pageBitmap
                onDispose {
                    if (bmp != null && !bmp.isRecycled) bmp.recycle()
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                val bmp = pageBitmap
                if (bmp != null) {
                    Image(
                        bmp.asImageBitmap(),
                        contentDescription = "Page ${index + 1} of $pageCount",
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.small))
                            .border(1.dp, p.border, RoundedCornerShape(Radius.small)),
                        contentScale = ContentScale.FillWidth,
                    )
                } else {
                    Box(
                        Modifier.fillMaxWidth().height(200.dp).background(p.hover),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(Modifier.size(24.dp), color = p.ring, strokeWidth = 2.dp)
                    }
                }
                SText("Page ${index + 1} of $pageCount", style = Type.caption, tone = TextTone.Muted)
            }
        }
    }
}

@Composable
private fun FullScreenTableBody(text: String, fileName: String, mime: String, fileTruncated: Boolean) {
    val p = LocalPalette.current
    val table = remember(text, fileName, mime) { parseTable(text, fileName, mime, maxRows = 500, maxCols = 40) }
    if (table.isEmpty) {
        Box(Modifier.fillMaxSize().padding(Space.large), contentAlignment = Alignment.Center) {
            SText("No table rows found.", tone = TextTone.Secondary)
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (fileTruncated || table.truncatedRows || table.truncatedColumns) {
            SText("Showing a bounded preview (up to 500 rows × 40 columns).", style = Type.caption, tone = TextTone.Warning)
        }
        SelectionContainer {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState()),
            ) {
                Column(Modifier.border(1.dp, p.border, RoundedCornerShape(Radius.small))) {
                    (listOf(table.headers) + table.rows).forEachIndexed { rowIdx, row ->
                        Row(Modifier.background(if (rowIdx == 0) p.hover else if (rowIdx % 2 == 0) p.surface else Color.Transparent)) {
                            row.forEach { cell ->
                                SText(
                                    cell,
                                    Modifier.width(140.dp).padding(horizontal = Space.small, vertical = Space.compact),
                                    style = if (rowIdx == 0) Type.caption.copy(fontWeight = FontWeight.SemiBold) else Type.caption,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FullScreenCodeBody(text: String, language: String?, fileTruncated: Boolean) {
    val p = LocalPalette.current
    val lines = remember(text) { text.split('\n') }
    val digits = remember(lines.size) { lines.size.toString().length.coerceAtLeast(2) }
    Column(Modifier.fillMaxSize().padding(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            language?.let {
                SText(it, style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Link)
            }
            SText("${lines.size} lines", style = Type.caption, tone = TextTone.Muted)
            if (fileTruncated) SText("(truncated at 512 KB)", style = Type.caption, tone = TextTone.Warning)
        }
        SelectionContainer {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.card))
                    .background(p.codeBackground)
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(Space.small),
            ) {
                Column {
                    lines.forEachIndexed { idx, line ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                            SText(
                                (idx + 1).toString().padStart(digits, ' '),
                                style = Type.caption.copy(fontFamily = FontFamily.Monospace),
                                tone = TextTone.Muted,
                            )
                            androidx.compose.material3.Text(
                                line,
                                color = p.text,
                                style = Type.caption.copy(fontFamily = FontFamily.Monospace),
                            )
                        }
                    }
                }
            }
        }
    }
}
