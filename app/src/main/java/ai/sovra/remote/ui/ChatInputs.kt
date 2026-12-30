package ai.sovra.remote.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.speech.RecognizerIntent
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun encodePhoto(context: Context, uri: Uri): String {
    val resolver = context.contentResolver
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    require(options.outWidth > 0 && options.outHeight > 0)
    options.inSampleSize = 1
    while (maxOf(options.outHeight, options.outWidth) / options.inSampleSize > 2000) options.inSampleSize *= 2
    options.inJustDecodeBounds = false
    val original = requireNotNull(resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
    val orientation = resolver.openInputStream(uri)?.use {
        ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
    }
    val rotated = Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
    for (side in listOf(1600, 1200, 900, 640, 400)) {
        val scale = minOf(1f, side.toFloat() / maxOf(rotated.width, rotated.height))
        val image = Bitmap.createScaledBitmap(rotated, maxOf(1, (rotated.width * scale).roundToInt()), maxOf(1, (rotated.height * scale).roundToInt()), true)
        val output = ByteArrayOutputStream()
        if (image.compress(Bitmap.CompressFormat.JPEG, 76, output) && output.size() <= 168 * 1024) {
            return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
        }
    }
    error("Photo is too large")
}

@Composable
internal fun ChatInputs(
    enabled: Boolean, chat: String?, onPhoto: suspend (String, String) -> Unit, onPreparing: (Boolean) -> Unit,
    onWords: (String) -> Unit, onNotice: (String) -> Unit,
    onSkills: () -> Unit, onOptions: (() -> Unit)?,
    /** What stands between the two buttons: the words being written. */
    words: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var pickerChat by rememberSaveable { mutableStateOf<String?>(null) }
    var capturePath by rememberSaveable { mutableStateOf<String?>(null) }
    fun process(uri: Uri, file: File? = null) {
        val destination = pickerChat ?: return
        onPreparing(true)
        scope.launch {
            try {
                val jpeg = withContext(Dispatchers.IO) { encodePhoto(context, uri) }
                onPhoto(destination, jpeg)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                onNotice("Couldn’t read that photo. Please choose another.")
            } finally {
                file?.delete()
                onPreparing(false)
            }
        }
    }
    val library = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) process(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        capturePath?.let { path ->
            val file = File(path)
            if (taken) process(Uri.fromFile(file), file) else file.delete()
        }
        capturePath = null
    }
    fun takePhoto() {
        try {
            val directory = File(context.cacheDir, "chat-photos").apply { mkdirs() }
            val file = File.createTempFile("photo-", ".jpg", directory)
            capturePath = file.path
            camera.launch(FileProvider.getUriForFile(context, context.packageName + ".chatphotos", file))
        } catch (_: Exception) {
            capturePath?.let { File(it).delete() }
            capturePath = null
            onNotice("Camera unavailable. Choose Photo library or check camera access in Settings.")
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) takePhoto() else onNotice("Allow camera access in Settings or choose Photo library.")
    }
    val dictation = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val words = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (words.isNullOrBlank()) onNotice("No words were heard. Please try again.") else onWords(words)
        }
    }
    fun dictate() {
        try {
            dictation.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
        } catch (_: android.content.ActivityNotFoundException) { onNotice("Speech recognition is unavailable on this device.") }
    }
    val p = LocalPalette.current
    Box {
        IconAction(SovraIcons.Add, "Chat options", { expanded = true }, enabled = enabled)
        DropdownMenu(expanded, { expanded = false }, containerColor = p.surfaceContainerLow) {
            if (chat == null) DropdownMenuItem({ SText("Update Sovra on your computer to attach photos.") }, {}, enabled = false)
            DropdownMenuItem({ SText("Take photo") }, {
                expanded = false
                pickerChat = chat
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) takePhoto()
                else permission.launch(Manifest.permission.CAMERA)
            }, enabled = chat != null)
            DropdownMenuItem({ SText("Photo library") }, {
                expanded = false
                pickerChat = chat
                library.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }, enabled = chat != null)
            DropdownMenuItem({ SText("Dictate message") }, { expanded = false; dictate() })
            DropdownMenuItem({ SText("Use a skill") }, { expanded = false; onSkills() })
            if (onOptions != null) DropdownMenuItem({ SText("Files, helpers and thinking") }, { expanded = false; onOptions() })
        }
    }
    words()
    IconAction(SovraIcons.Mic, "Dictate message", { dictate() }, enabled = enabled)
}
