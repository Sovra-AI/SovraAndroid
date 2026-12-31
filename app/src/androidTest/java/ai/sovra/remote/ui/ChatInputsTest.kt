package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.RecognizerIntent
import android.util.Base64
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Exercise the native activity-result contracts with known media, without recording the tester. */
class ChatInputsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cameraLibraryAndDictationReturnToTheComposer() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val image = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        image.eraseColor(android.graphics.Color.BLUE)
        val libraryPhoto = File.createTempFile("library-", ".png", context.cacheDir)
        try {
            libraryPhoto.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val photos = CopyOnWriteArrayList<Pair<String, String>>()
            val words = CopyOnWriteArrayList<String>()
            val errors = CopyOnWriteArrayList<String>()
            var cancel = false
            val registry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                    val data = Intent()
                    when (contract) {
                        is ActivityResultContracts.RequestPermission -> {
                            data.putExtra(ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSIONS, arrayOf(android.Manifest.permission.CAMERA))
                            data.putExtra(ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSION_GRANT_RESULTS, intArrayOf(android.content.pm.PackageManager.PERMISSION_GRANTED))
                        }
                        is ActivityResultContracts.PickVisualMedia -> data.data = Uri.fromFile(libraryPhoto)
                        is ActivityResultContracts.TakePicture -> {
                            val destination = input as Uri
                            assertEquals("content", destination.scheme)
                            context.contentResolver.openOutputStream(destination)!!.use {
                                assertTrue(image.compress(Bitmap.CompressFormat.JPEG, 90, it))
                            }
                        }
                        is ActivityResultContracts.StartActivityForResult -> {
                            assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, (input as Intent).action)
                            data.putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("Buy oranges"))
                        }
                        else -> error("Unexpected contract: ${contract.javaClass.simpleName}")
                    }
                    dispatchResult(requestCode, if (cancel) Activity.RESULT_CANCELED else Activity.RESULT_OK, data)
                }
            }
            val owner = object : ActivityResultRegistryOwner { override val activityResultRegistry = registry }
            compose.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                    SovraTheme(Appearance.Light) {
                        Row {
                            ChatInputs(enabled = true, chat = "original-chat",
                                onPhoto = { chat, jpeg -> photos.add(chat to jpeg) }, onPreparing = {},
                                onWords = { words.add(it) }, onNotice = { errors.add(it) },
                                onSkills = {}, onOptions = {}, words = {})
                        }
                    }
                }
            }
            for ((index, label) in listOf("Photo library", "Take photo").withIndex()) {
                compose.onNodeWithContentDescription("Chat options").performClick()
                compose.onNodeWithText(label).performClick()
                compose.waitUntil(10000) { photos.size == index + 1 || errors.isNotEmpty() }
                assertTrue(errors.toString(), errors.isEmpty())
                val (chat, encoded) = photos[index]
                val jpeg = Base64.decode(encoded, Base64.NO_WRAP)
                assertEquals("original-chat", chat)
                assertTrue(jpeg.size <= 168 * 1024)
                assertArrayEquals(byteArrayOf(-1, -40, -1), jpeg.copyOf(3))
                assertEquals(64, BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size).width)
            }
            compose.onNodeWithContentDescription("Dictate message").performClick()
            compose.waitUntil { words.size == 1 }
            compose.runOnIdle { cancel = true }
            compose.onNodeWithContentDescription("Dictate message").performClick()
            compose.onNodeWithContentDescription("Chat options").performClick()
            compose.onNodeWithText("Photo library").performClick()
            compose.runOnIdle {
                assertEquals(listOf("Buy oranges"), words.toList())
                assertEquals(2, photos.size)
                assertTrue(errors.isEmpty())
            }
        } finally { libraryPhoto.delete(); image.recycle() }
    }
}
