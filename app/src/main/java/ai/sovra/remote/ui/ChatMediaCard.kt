/*
 * Rich inline chat media cards for all `ChatMediaKind` variants.
 * Audio plays strictly on the phone via `PhoneAudioPlayer`. Images, PDFs, documents,
 * tables, code, webpages, diagrams and files render safe bounded previews and expand
 * into `FullScreenMediaViewer`.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.CachedMedia
import ai.sovra.remote.data.MediaCache
import ai.sovra.remote.data.PhoneAudioPlayer
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.ChatMediaItem
import ai.sovra.remote.protocol.ChatMediaKind
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.formatMediaDuration
import ai.sovra.remote.protocol.formatMediaSize
import ai.sovra.remote.protocol.inferMimeFromName
import ai.sovra.remote.protocol.parseTable
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val MAX_INLINE_TEXT_BYTES = 64 * 1024
internal const val MAX_VIEWER_TEXT_BYTES = 512 * 1024

internal fun mediaKindIcon(kind: ChatMediaKind) = when (kind) {
    ChatMediaKind.Audio -> SovraIcons.Volume
    ChatMediaKind.Video -> SovraIcons.Video
    ChatMediaKind.Image -> SovraIcons.Document
    ChatMediaKind.Pdf -> SovraIcons.Pdf
    ChatMediaKind.Document -> SovraIcons.Document
    ChatMediaKind.Code -> SovraIcons.Code
    ChatMediaKind.Table -> SovraIcons.Table
    ChatMediaKind.Webpage -> SovraIcons.Link
    ChatMediaKind.Diagram -> SovraIcons.Skills
    ChatMediaKind.Screen -> SovraIcons.Computer
    ChatMediaKind.File -> SovraIcons.Document
}

internal fun mediaKindLabel(item: ChatMediaItem): String = when (item.mediaKind) {
    ChatMediaKind.Audio -> "Audio"
    ChatMediaKind.Video -> "Video"
    ChatMediaKind.Image -> "Image"
    ChatMediaKind.Pdf -> "PDF"
    ChatMediaKind.Document -> "Document"
    ChatMediaKind.Code -> item.language?.uppercase(Locale.ROOT) ?: item.fileName.substringAfterLast('.', "Code").uppercase(Locale.ROOT)
    ChatMediaKind.Table -> item.fileName.substringAfterLast('.', "Table").uppercase(Locale.ROOT)
    ChatMediaKind.Webpage -> "Webpage"
    ChatMediaKind.Diagram -> "Diagram"
    ChatMediaKind.Screen -> "Screen"
    ChatMediaKind.File -> item.fileName.substringAfterLast('.', "File").uppercase(Locale.ROOT)
}

internal fun speedLabel(speed: Float): String {
    val clean = if (speed % 1f == 0f) speed.toInt().toString()
    else String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
    return "${clean}x"
}

internal fun mediaProviderUri(context: Context, file: File) =
    FileProvider.getUriForFile(context, context.packageName + ".chatphotos", file)

internal fun shareMediaFile(context: Context, file: File, mime: String, title: String): String? = try {
    val uri = mediaProviderUri(context, file)
    val resolvedMime = mime.takeIf { it.isNotBlank() && it != "application/octet-stream" }
        ?: inferMimeFromName(file.name)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = resolvedMime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TITLE, title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share $title"))
    null
} catch (_: ActivityNotFoundException) {
    "No installed app can share this file."
} catch (_: SecurityException) {
    "This file could not be shared. Try saving a copy."
}

internal fun openMediaExternally(context: Context, file: File, mime: String): String? = try {
    val uri = mediaProviderUri(context, file)
    val resolvedMime = mime.takeIf { it.isNotBlank() && it != "application/octet-stream" }
        ?: inferMimeFromName(file.name)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, resolvedMime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(intent)
    null
} catch (_: ActivityNotFoundException) {
    "No installed app opens this file. You can save or share it."
} catch (_: SecurityException) {
    "This file could not be opened externally. Try saving a copy."
}

internal fun copyTextToClipboard(context: Context, label: String, text: String): Boolean = try {
    val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
    val clip = ClipData.newPlainText(label, text)
    clip.description.extras = PersistableBundle().apply {
        putBoolean("android.content.extra.IS_SENSITIVE", true)
    }
    clipboard.setPrimaryClip(clip)
    true
} catch (_: RuntimeException) {
    false
}

internal fun readTextBounded(file: File, maxBytes: Int): Pair<String, Boolean>? = try {
    if (!file.isFile) null
    else file.inputStream().use { input ->
        val buffer = ByteArray(maxBytes + 1)
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read <= 0) break
            total += read
        }
        val truncated = total > maxBytes
        val count = if (truncated) maxBytes else total
        String(buffer, 0, count, Charsets.UTF_8) to truncated
    }
} catch (_: IOException) {
    null
}

internal fun decodeSampledBitmap(file: File, maxSidePx: Int = 1280): Bitmap? = try {
    if (!file.isFile) null
    else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxSidePx * 2 || bounds.outHeight / sample > maxSidePx * 2) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.absolutePath, options)
    }
} catch (_: OutOfMemoryError) {
    null
} catch (_: Exception) {
    null
}

internal fun renderPdfPage(file: File, pageIndex: Int = 0, maxWidthPx: Int = 960): Pair<Bitmap, Int>? = try {
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { renderer ->
            val count = renderer.pageCount
            if (count <= 0 || pageIndex !in 0 until count) return null
            renderer.openPage(pageIndex).use { page ->
                val targetWidth = maxWidthPx.coerceAtLeast(1)
                val ratio = targetWidth.toFloat() / page.width.coerceAtLeast(1).toFloat()
                val targetHeight = (page.height * ratio).toInt().coerceIn(1, 2400)
                val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap to count
            }
        }
    }
} catch (_: OutOfMemoryError) {
    null
} catch (_: Exception) {
    null
}

@Composable
internal fun ChatMediaCard(
    store: RemoteStore,
    deviceId: String?,
    item: ChatMediaItem,
    onExpand: (CachedMedia?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val cache = remember(context) { MediaCache.get(context) }
    val state by store.state.collectAsState()
    val effectiveDeviceId = deviceId ?: state.desktop?.address?.device
    val scope = rememberCoroutineScope()

    var cached by remember(effectiveDeviceId, item.id, item.source) {
        mutableStateOf(cache.peek(effectiveDeviceId, item, thumbnail = false))
    }
    var downloading by remember(effectiveDeviceId, item.id) { mutableStateOf(false) }
    var downloadedBytes by remember(effectiveDeviceId, item.id) { mutableLongStateOf(0L) }
    var totalBytes by remember(effectiveDeviceId, item.id) { mutableLongStateOf(item.sizeBytes ?: 0L) }
    var error by remember(effectiveDeviceId, item.id) { mutableStateOf<String?>(null) }
    var copied by remember(item.id) { mutableStateOf(false) }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(item.effectiveMime),
    ) { uri ->
        val src = cached?.file
        if (uri != null && src != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    (context.contentResolver.openOutputStream(uri) ?: throw IOException()).use { out ->
                        src.inputStream().use { it.copyTo(out) }
                    }
                }
            } catch (_: IOException) {
                error = "Could not save this file. Try another location."
            } catch (_: SecurityException) {
                error = "Choose a location where Sovra can save this file."
            }
        }
    }

    suspend fun ensureCached(): CachedMedia? {
        cached?.let { return it }
        if (downloading) return null
        downloading = true
        error = null
        downloadedBytes = 0L
        return try {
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
                    result.value
                }
                is Outcome.Failed -> {
                    error = result.message
                    null
                }
            }
        } finally {
            downloading = false
        }
    }

    // Eagerly fetch bounded inline previews for images, PDFs, and text-like items lacking previewText.
    val shouldAutoFetch = when (item.mediaKind) {
        ChatMediaKind.Image, ChatMediaKind.Pdf -> (item.sizeBytes == null || item.sizeBytes <= 12L * 1024L * 1024L)
        ChatMediaKind.Document, ChatMediaKind.Table, ChatMediaKind.Code, ChatMediaKind.Webpage, ChatMediaKind.Diagram ->
            item.previewText == null && (item.sizeBytes == null || item.sizeBytes <= 2L * 1024L * 1024L)
        else -> false
    }
    LaunchedEffect(effectiveDeviceId, item.id, shouldAutoFetch) {
        if (shouldAutoFetch && cached == null && error == null) {
            ensureCached()
        }
    }

    when (item.mediaKind) {
        ChatMediaKind.Audio -> AudioMediaCard(
            item = item,
            cached = cached,
            downloading = downloading,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            error = error,
            modifier = modifier,
            onFetchAndPlay = {
                val player = PhoneAudioPlayer.shared(context)
                scope.launch {
                    val file = ensureCached() ?: return@launch
                    player.playFile(
                        key = item.id,
                        title = item.title,
                        file = file.file,
                        fallbackDurationMs = file.durationMs ?: item.durationMs ?: 0L,
                    )
                }
            },
            onExpand = { onExpand(cached) },
        )

        else -> Card(modifier.fillMaxWidth()) {
            MediaCardHeader(item = item, onExpand = { onExpand(cached) })

            if (downloading) {
                MediaDownloadProgress(downloadedBytes, totalBytes)
            }

            when (item.mediaKind) {
                ChatMediaKind.Image -> ImageInlinePreview(
                    item = item,
                    cached = cached,
                    onClick = { onExpand(cached) },
                )
                ChatMediaKind.Pdf -> PdfInlinePreview(
                    cached = cached,
                    onClick = { onExpand(cached) },
                )
                ChatMediaKind.Document, ChatMediaKind.Screen -> {
                    val snippet = remember(item.previewText, cached) {
                        item.previewText ?: cached?.file?.let { readTextBounded(it, MAX_INLINE_TEXT_BYTES)?.first }
                    }
                    if (!snippet.isNullOrBlank()) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .clickable(role = Role.Button, onClickLabel = "Open ${item.title}") { onExpand(cached) },
                        ) {
                            Markdown(snippet.take(600))
                        }
                    }
                }
                ChatMediaKind.Table -> {
                    val snippet = remember(item.previewText, cached) {
                        item.previewText ?: cached?.file?.let { readTextBounded(it, MAX_INLINE_TEXT_BYTES)?.first }
                    }
                    if (!snippet.isNullOrBlank()) {
                        CompactTablePreview(snippet, item.fileName, item.effectiveMime) { onExpand(cached) }
                    }
                }
                ChatMediaKind.Code -> {
                    val snippet = remember(item.previewText, cached) {
                        item.previewText ?: cached?.file?.let { readTextBounded(it, MAX_INLINE_TEXT_BYTES)?.first }
                    }
                    val p = LocalPalette.current
                    if (!snippet.isNullOrBlank()) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 160.dp)
                                .clip(RoundedCornerShape(Radius.button))
                                .background(p.codeBackground)
                                .horizontalScroll(rememberScrollState())
                                .padding(Space.small),
                        ) {
                            androidx.compose.material3.Text(
                                snippet.lines().take(10).joinToString("\n"),
                                color = p.text,
                                style = Type.caption.copy(fontFamily = FontFamily.Monospace),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                            SButton(
                                if (copied) "Copied" else "Copy",
                                {
                                    copied = copyTextToClipboard(context, item.title, snippet)
                                },
                                compact = true,
                                variant = ButtonVariant.Ghost,
                            )
                            SButton("Expand", { onExpand(cached) }, compact = true, variant = ButtonVariant.Secondary)
                        }
                    }
                }
                ChatMediaKind.Webpage, ChatMediaKind.Diagram -> {
                    val html = remember(item.previewText, cached) {
                        item.previewText ?: cached?.file?.let { readTextBounded(it, MAX_VIEWER_TEXT_BYTES)?.first }
                    }
                    if (!html.isNullOrBlank()) {
                        val safeHtml = remember(html, item.mediaKind) {
                            if (item.mediaKind == ChatMediaKind.Diagram && html.trimStart().startsWith("<svg", ignoreCase = true)) {
                                "<html><body style='margin:0;padding:8px;'>$html</body></html>"
                            } else html
                        }
                        if (safeHtml.trimStart().startsWith("<", ignoreCase = true)) {
                            WebsiteThumbnail(
                                safeHtml,
                                Modifier
                                    .fillMaxWidth()
                                    .height(140.dp)
                                    .clip(RoundedCornerShape(Radius.button)),
                            )
                        } else {
                            SText(html.take(300), style = Type.caption, tone = TextTone.Secondary, maxLines = 4)
                        }
                        if (item.mediaKind == ChatMediaKind.Webpage) {
                            OpenWebsite(html, openImmediately = false)
                        }
                    }
                }
                ChatMediaKind.Video -> {
                    val p = LocalPalette.current
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.button))
                            .background(p.hover)
                            .padding(Space.small),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        SIcon(SovraIcons.Video, null, tint = p.link, size = 24.dp)
                        Column(Modifier.weight(1f)) {
                            val meta = listOfNotNull(
                                item.durationMs?.let(::formatMediaDuration),
                                item.sizeBytes?.let(::formatMediaSize),
                            ).joinToString(" · ")
                            if (meta.isNotEmpty()) SText(meta, style = Type.caption, tone = TextTone.Secondary)
                            val isMkv = item.fileName.endsWith(".mkv", ignoreCase = true)
                            if (isMkv) {
                                SText("MKV videos may open better in an external player.", style = Type.caption, tone = TextTone.Muted)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                        SButton("Open", { onExpand(cached) }, compact = true, variant = ButtonVariant.Primary)
                        SButton("Open with", {
                            scope.launch {
                                val file = ensureCached() ?: return@launch
                                error = openMediaExternally(context, file.file, file.mime)
                            }
                        }, compact = true, variant = ButtonVariant.Secondary)
                        SButton("Save", {
                            scope.launch {
                                ensureCached() ?: return@launch
                                saveLauncher.launch(item.fileName)
                            }
                        }, compact = true, variant = ButtonVariant.Ghost)
                    }
                }
                ChatMediaKind.File, ChatMediaKind.Audio -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                        SButton("Share", {
                            scope.launch {
                                val file = ensureCached() ?: return@launch
                                error = shareMediaFile(context, file.file, file.mime, item.title)
                            }
                        }, compact = true, variant = ButtonVariant.Secondary, enabled = !downloading)
                        SButton("Save", {
                            scope.launch {
                                ensureCached() ?: return@launch
                                saveLauncher.launch(item.fileName)
                            }
                        }, compact = true, variant = ButtonVariant.Secondary, enabled = !downloading)
                        SButton("Open", {
                            scope.launch {
                                val file = ensureCached() ?: return@launch
                                error = openMediaExternally(context, file.file, file.mime)
                            }
                        }, compact = true, variant = ButtonVariant.Ghost, enabled = !downloading)
                    }
                }
            }

            error?.let { msg ->
                SText(msg, style = Type.caption, tone = TextTone.Danger)
                SButton("Try again", { scope.launch { ensureCached() } }, compact = true, variant = ButtonVariant.Ghost)
            }
        }
    }
}

@Composable
private fun MediaCardHeader(item: ChatMediaItem, onExpand: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(p.selection),
            contentAlignment = Alignment.Center,
        ) {
            SIcon(mediaKindIcon(item.mediaKind), null, tint = p.link, size = 18.dp)
        }
        Column(Modifier.weight(1f)) {
            SText(item.title, style = Type.label, maxLines = 2)
            val detail = listOfNotNull(
                mediaKindLabel(item),
                item.durationMs?.let(::formatMediaDuration),
                item.sizeBytes?.let(::formatMediaSize),
            ).joinToString(" · ")
            if (detail.isNotEmpty()) SText(detail, style = Type.caption, tone = TextTone.Secondary, maxLines = 1)
        }
        IconAction(
            icon = SovraIcons.Expand,
            label = "Expand ${item.title}",
            onClick = onExpand,
            size = Layout.control,
        )
    }
}

@Composable
private fun MediaDownloadProgress(downloadedBytes: Long, totalBytes: Long) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        if (totalBytes > 0L) {
            val fraction = (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
                color = p.ring,
                trackColor = p.hover,
            )
            SText(
                "Downloading ${formatMediaSize(downloadedBytes)} / ${formatMediaSize(totalBytes)}",
                style = Type.caption,
                tone = TextTone.Secondary,
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = p.ring,
                trackColor = p.hover,
            )
            SText("Downloading…", style = Type.caption, tone = TextTone.Secondary)
        }
    }
}

@Composable
private fun AudioMediaCard(
    item: ChatMediaItem,
    cached: CachedMedia?,
    downloading: Boolean,
    downloadedBytes: Long,
    totalBytes: Long,
    error: String?,
    modifier: Modifier,
    onFetchAndPlay: () -> Unit,
    onExpand: () -> Unit,
) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val player = remember(context) { PhoneAudioPlayer.shared(context) }
    val audioState by player.state.collectAsState()
    val isActive = audioState.activeKey == item.id
    val isPlaying = isActive && audioState.isPlaying
    val isLoading = downloading || (isActive && audioState.isLoading)
    val durationMs = if (isActive && audioState.durationMs > 0L) audioState.durationMs else (cached?.durationMs ?: item.durationMs ?: 0L)
    val positionMs = if (isActive) audioState.positionMs else 0L
    var dragging by remember(item.id) { mutableStateOf(false) }
    var dragValue by remember(item.id) { mutableFloatStateOf(0f) }

    Card(modifier.fillMaxWidth()) {
        MediaCardHeader(item = item, onExpand = onExpand)

        if (downloading) {
            MediaDownloadProgress(downloadedBytes, totalBytes)
        }

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            Box(
                Modifier
                    .size(Layout.control)
                    .clip(CircleShape)
                    .background(p.primary)
                    .clickable(enabled = !isLoading, role = Role.Button, onClickLabel = if (isPlaying) "Pause ${item.title}" else "Play ${item.title}") {
                        if (isActive && audioState.file != null) {
                            player.togglePlayPause(item.id)
                        } else {
                            onFetchAndPlay()
                        }
                    }
                    .semantics { contentDescription = if (isPlaying) "Pause ${item.title}" else "Play ${item.title}" },
                contentAlignment = Alignment.Center,
            ) {
                if (isLoading) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = p.primaryForeground, strokeWidth = 2.dp)
                } else {
                    SIcon(if (isPlaying) SovraIcons.Pause else SovraIcons.Play, null, tint = p.primaryForeground, size = 20.dp)
                }
            }
            Column(Modifier.weight(1f)) {
                val sliderMax = durationMs.coerceAtLeast(1L).toFloat()
                val shownPos = if (dragging) dragValue else positionMs.toFloat().coerceIn(0f, sliderMax)
                Slider(
                    value = shownPos,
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
            Box(
                Modifier
                    .heightIn(min = Layout.control)
                    .clip(RoundedCornerShape(Radius.button))
                    .background(p.hover)
                    .border(1.dp, p.border, RoundedCornerShape(Radius.button))
                    .clickable(role = Role.Button, onClickLabel = "Change playback speed") {
                        player.cycleSpeed()
                    }
                    .padding(horizontal = Space.small),
                contentAlignment = Alignment.Center,
            ) {
                SText(speedLabel(audioState.speed), style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Primary)
            }
        }

        val shownError = error ?: if (isActive) audioState.error else null
        if (shownError != null) {
            SText(shownError, style = Type.caption, tone = TextTone.Danger)
            SButton("Try again", onFetchAndPlay, compact = true, variant = ButtonVariant.Ghost)
        }
    }
}

@Composable
private fun ImageInlinePreview(item: ChatMediaItem, cached: CachedMedia?, onClick: () -> Unit) {
    var bitmap by remember(cached?.file) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(cached?.file) {
        val file = cached?.file ?: return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) { decodeSampledBitmap(file, maxSidePx = 1024) }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(
            bmp.asImageBitmap(),
            contentDescription = item.title,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp)
                .clip(RoundedCornerShape(Radius.button))
                .clickable(role = Role.Button, onClickLabel = "Open ${item.title}", onClick = onClick),
            contentScale = ContentScale.Fit,
        )
    } else if (cached != null) {
        SText("Preview unavailable. Tap expand to open.", style = Type.caption, tone = TextTone.Muted)
    }
}

@Composable
private fun PdfInlinePreview(cached: CachedMedia?, onClick: () -> Unit) {
    var pageInfo by remember(cached?.file) { mutableStateOf<Pair<Bitmap, Int>?>(null) }
    LaunchedEffect(cached?.file) {
        val file = cached?.file ?: return@LaunchedEffect
        pageInfo = withContext(Dispatchers.IO) { renderPdfPage(file, pageIndex = 0, maxWidthPx = 720) }
    }
    val info = pageInfo
    if (info != null) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            Image(
                info.first.asImageBitmap(),
                contentDescription = "First page of PDF",
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .clip(RoundedCornerShape(Radius.button))
                    .border(1.dp, LocalPalette.current.border, RoundedCornerShape(Radius.button))
                    .clickable(role = Role.Button, onClickLabel = "Open PDF", onClick = onClick),
                contentScale = ContentScale.Fit,
            )
            SText(
                if (info.second == 1) "1 page" else "${info.second} pages",
                style = Type.caption,
                tone = TextTone.Secondary,
            )
        }
    }
}

@Composable
private fun CompactTablePreview(text: String, fileName: String, mime: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    val table = remember(text, fileName, mime) { parseTable(text, fileName, mime, maxRows = 5, maxCols = 4) }
    if (table.isEmpty) return
    val shape = RoundedCornerShape(Radius.button)
    Box(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .clickable(role = Role.Button, onClickLabel = "Expand table", onClick = onClick),
    ) {
        Column(Modifier.border(1.dp, p.border, shape).clip(shape)) {
            val shown = listOf(table.headers) + table.rows
            shown.forEachIndexed { idx, row ->
                Row(Modifier.background(if (idx == 0) p.hover else Color.Transparent)) {
                    row.forEach { cell ->
                        SText(
                            cell,
                            Modifier.width(104.dp).padding(horizontal = Space.small, vertical = Space.compact),
                            style = if (idx == 0) Type.caption.copy(fontWeight = FontWeight.SemiBold) else Type.caption,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }
    if (table.truncatedRows || table.truncatedColumns) {
        SText("Showing preview. Tap expand to view full table.", style = Type.caption, tone = TextTone.Muted)
    }
}
