package ai.sovra.remote.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asImageBitmap
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.ChatAttachment
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.Outcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

// A live file can precede the desktop's saved chat by a few moments.
private suspend fun readAttachment(store: RemoteStore, chat: String, file: ChatAttachment): Outcome<Pair<String, ByteArray>> {
    var result = store.fetchAttachment(chat, file)
    if (file.id.startsWith("found-file-")) {
        for (wait in listOf(250L, 500L, 1000L, 2000L)) {
            if (result !is Outcome.Failed || result.code != ErrorCode.InvalidRequest) break
            kotlinx.coroutines.delay(wait)
            result = store.fetchAttachment(chat, file)
        }
    }
    return result
}

@Composable
internal fun AttachmentButton(store: RemoteStore, chat: String, file: ChatAttachment) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember(chat, file) { mutableStateOf(false) }
    var problem by remember(chat, file) { mutableStateOf<String?>(null) }
    var local by remember(chat, file) { mutableStateOf<File?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val source = local
        if (uri != null && source != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    (context.contentResolver.openOutputStream(uri) ?: throw IOException()).use { out ->
                        source.inputStream().use { it.copyTo(out) }
                    }
                }
            } catch (_: IOException) { problem = "Could not save this file. Try another location." }
            catch (_: SecurityException) { problem = "Choose a location where Sovra can save the file." }
        }
    }
    var preview by remember(chat, file) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(chat, file) {
        if (file.mime.startsWith("image/")) {
            val result = store.fetchAttachment(chat, file, thumbnail = true)
            if (result is Outcome.Ok) {
                val bytes = result.value.second
                val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                if (options.outWidth in 1..160 && options.outHeight in 1..160) {
                    preview = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }
        }
    }
    val open: () -> Unit = {
        loading = true
        problem = null
        scope.launch {
            try {
                val cached = local?.takeIf { it.isFile } ?: when (val result = readAttachment(store, chat, file)) {
                    is Outcome.Failed -> { problem = result.message; return@launch }
                    is Outcome.Ok -> withContext(Dispatchers.IO) {
                        val dir = File(context.cacheDir, "sent-attachments")
                        dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000L }
                            ?.forEach { it.deleteRecursively() }
                        val folder = File(dir, UUID.randomUUID().toString())
                        val name = File(result.value.first).name
                        if (name in listOf("", ".", "..") || !folder.mkdirs()) throw IOException()
                        File(folder, name).also { it.writeBytes(result.value.second) }
                    }
                }
                local = cached
                val uri = FileProvider.getUriForFile(context, context.packageName + ".chatphotos", cached)
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(cached.extension.lowercase()) ?: file.mime
                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (_: ActivityNotFoundException) { problem = "No installed app opens this file. You can save a copy." }
            catch (_: IOException) { problem = "Could not open the file. Try again." }
            catch (_: SecurityException) { problem = "This file could not be opened. You can save a copy." }
            finally { loading = false }
        }
    }
    preview?.let {
        androidx.compose.material3.TextButton(onClick = open, enabled = !loading) {
            Image(it.asImageBitmap(), "Open " + file.name, Modifier.sizeIn(maxWidth = 160.dp, maxHeight = 160.dp))
        }
    }
    SButton(if (loading) "Opening " + file.name else "Open " + file.name, open, enabled = !loading)
    problem?.let { SText(it) }
    if (local != null && problem != null) SButton("Save a copy", { local?.let { save.launch(it.name) } })
}
