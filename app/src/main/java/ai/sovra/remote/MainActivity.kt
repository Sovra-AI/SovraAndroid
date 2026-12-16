package ai.sovra.remote

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Storage
import ai.sovra.remote.data.createNativeTransport
import ai.sovra.remote.notify.NoticeLink
import ai.sovra.remote.notify.PhoneNotifier
import ai.sovra.remote.notify.takeNotice
import ai.sovra.remote.ui.OnboardingScreen
import ai.sovra.remote.ui.PairScreen
import ai.sovra.remote.ui.PairingLink
import ai.sovra.remote.ui.PairingNames
import ai.sovra.remote.ui.RemoteScreen
import ai.sovra.remote.ui.ScanScreen
import ai.sovra.remote.ui.SettingsScreen
import ai.sovra.remote.ui.SovraTheme
import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class SovraApp : Application() {
    val storage by lazy { Storage(this) }
    val notifier by lazy { PhoneNotifier(this, storage) }
    val store by lazy {
        RemoteStore(storage) { reach -> createNativeTransport(storage, reach) }.also {
            it.agents.onInbox = notifier::sync
            it.onComputerGone = notifier::clear
        }
    }
    val names by lazy { PairingNames(Build.MODEL ?: "My phone") }
}

private sealed interface Screen {
    /** The first-run tour; `back` is where it returns to (null: home). */
    class Tour(val back: Screen?) : Screen
    data object Pair : Screen
    data object Scan : Screen
    /** A pairing link from the camera or a deep link: used once, in memory, never saved. */
    class Link(val link: String) : Screen
    data object Remote : Screen
    data object Settings : Screen
}

class MainActivity : ComponentActivity() {
    // Plain state, not saved: a pairing link must never land in saved instance state.
    private var screen by mutableStateOf<Screen>(Screen.Pair)

    /** The notification that was tapped, until the remote screen has gone to it. */
    private var notice by mutableStateOf<NoticeLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as SovraApp
        screen = when {
            !app.store.onboarded -> Screen.Tour(null)
            app.store.state.value.desktop != null -> Screen.Remote
            else -> Screen.Pair
        }
        takeLink(intent)
        setContent {
            val state by app.store.state.collectAsState()
            SovraTheme(state.preferences.appearance) {
                val home: () -> Unit = { screen = if (app.store.state.value.desktop != null) Screen.Remote else Screen.Pair }
                when (val current = screen) {
                    is Screen.Tour -> {
                        val done: () -> Unit = {
                            app.store.setOnboarded()
                            val back = current.back
                            if (back != null) screen = back else home()
                        }
                        BackHandler(enabled = current.back != null, onBack = done)
                        OnboardingScreen(done)
                    }
                    Screen.Pair -> PairScreen(
                        app.store, app.names,
                        onScan = { screen = Screen.Scan }, onPaired = { screen = Screen.Remote }, onTour = { screen = Screen.Tour(Screen.Pair) },
                    )
                    Screen.Scan -> {
                        BackHandler { screen = Screen.Pair }
                        ScanScreen(onCode = { screen = Screen.Link(it) }, onCancel = { screen = Screen.Pair })
                    }
                    is Screen.Link -> PairingLink(app.store, app.names, current.link) { paired ->
                        // Paired straight from a link on a fresh install: show the tour once, then the chat.
                        screen = when {
                            !paired -> Screen.Pair
                            !app.store.tourSeen -> Screen.Tour(Screen.Remote)
                            else -> Screen.Remote
                        }
                    }
                    Screen.Remote -> RemoteScreen(
                        app.store, onSettings = { screen = Screen.Settings }, onUnpaired = { screen = Screen.Pair },
                        notifier = app.notifier, notice = notice, onNoticeUsed = { notice = null },
                    )
                    Screen.Settings -> {
                        BackHandler(onBack = home)
                        SettingsScreen(
                            app.store, app.storage, onDone = home, onForgotten = { screen = Screen.Pair }, onTour = { screen = Screen.Tour(Screen.Settings) },
                            notifier = app.notifier,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeLink(intent)
    }

    /** `sovra://remote-control?ticket=…`: pair with it, then drop it from the intent. */
    private fun takeLink(intent: Intent?) {
        takeNotice(intent)?.let { link ->
            // Only someone with a paired computer has anything to go to.
            if ((application as SovraApp).store.state.value.desktop != null) {
                notice = link
                screen = Screen.Remote
            }
        }
        val data = intent?.data ?: return
        if (data.scheme == "sovra" && data.host == "remote-control") screen = Screen.Link(data.toString())
        intent.data = null
    }
}
