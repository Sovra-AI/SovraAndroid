package ai.sovra.remote

import ai.sovra.remote.data.NetworkMonitor
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Storage
import ai.sovra.remote.data.TransportHost
import ai.sovra.remote.data.createNativeTransport
import ai.sovra.remote.notify.NoticeLink
import ai.sovra.remote.notify.PhoneNotifier
import ai.sovra.remote.notify.takeNotice
import ai.sovra.remote.protocol.isGroupInviteLink
import ai.sovra.remote.ui.KeepUnsentWords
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class SovraApp : Application() {
    val storage by lazy { Storage(this) }
    val notifier by lazy { PhoneNotifier(this, storage) }
    val transportHost by lazy { TransportHost { reach -> createNativeTransport(storage, reach) } }
    private val monitorScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var networkMonitor: NetworkMonitor? = null
    private var sessionCreated = false
    private fun bind(store: RemoteStore) {
        store.agents.onInbox = notifier::sync
        store.onComputerGone = notifier::clear
        store.replaceSession = { next ->
            ai.sovra.remote.notify.KeepConnectedService.match(this, false)
            bind(next)
            session.value = next
        }
    }
    private val session: androidx.compose.runtime.MutableState<RemoteStore> by lazy {
        sessionCreated = true
        mutableStateOf(RemoteStore(storage, transportHost).also(::bind))
    }
    val store: RemoteStore get() = session.value
    val names by lazy { PairingNames(Build.MODEL ?: "My phone") }

    override fun onCreate() {
        super.onCreate()
        networkMonitor = NetworkMonitor(this, monitorScope) {
            if (sessionCreated) store.onNetworkChanged()
            else transportHost.networkChanged()
        }.also(NetworkMonitor::start)
    }
}

private sealed interface Screen {
    /** The first-run tour; `back` is where it returns to (null: home). */
    class Tour(val back: Screen?) : Screen
    data object Pair : Screen
    data object Scan : Screen
    data object ScanGroupInvite : Screen
    /** A pairing link from the camera or a deep link: used once, in memory, never saved. */
    /** `replacing`: the computer already paired, when the link came from outside the app. */
    class Link(val link: String, val replacing: String? = null) : Screen
    data object Remote : Screen
    data object Settings : Screen
}

class MainActivity : ComponentActivity() {
    // Plain state, not saved: a pairing link must never land in saved instance state.
    private var screen by mutableStateOf<Screen>(Screen.Pair)

    /** The notification that was tapped, until the remote screen has gone to it. */
    private var noticeStore: RemoteStore? = null
    private var notice by mutableStateOf<NoticeLink?>(null)
    /** Group invite link from the QR scanner; held only in memory, never saved. */
    private var pendingGroupInvite by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as SovraApp
        screen = when {
            !app.store.onboarded -> Screen.Tour(null)
            app.store.state.value.desktop != null -> Screen.Remote
            else -> Screen.Pair
        }
        // An activity rebuilt by the system, or reopened from Recents, gets its first
        // intent again: a pairing link is used once and a notification is opened once.
        val replayed = savedInstanceState != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!replayed) takeLink(intent)
        setContent {
            val store = app.store
            androidx.compose.runtime.key(store.state.value.desktop?.address?.device) {
                KeepUnsentWords(store)
                BackHandler(enabled = screen == Screen.Pair && store.state.value.desktop != null) { screen = Screen.Remote }
                val state by app.store.state.collectAsState()
                // Settings and the like take the place of the remote screen, which is as it was when they are left.
                val places = rememberSaveableStateHolder()
                SovraTheme(state.preferences.appearance) {
                    val home: () -> Unit = { screen = if (app.store.state.value.desktop != null) Screen.Remote else Screen.Pair }
                    val addComputer: () -> Unit = { screen = Screen.Pair }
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
                        Screen.ScanGroupInvite -> {
                            BackHandler { screen = Screen.Remote }
                            ScanScreen(
                                onCode = { scanned ->
                                    pendingGroupInvite = scanned
                                    screen = Screen.Remote
                                },
                                onCancel = { screen = Screen.Remote },
                                prompt = "Point your camera at the group invite QR code.",
                                accept = ::isGroupInviteLink,
                            )
                        }
                        is Screen.Link -> PairingLink(app.store, app.names, current.link, current.replacing) { paired ->
                            // Paired straight from a link on a fresh install: show the tour once, then the chat.
                            // Not paired: back to the computer this phone still has, if it has one.
                            if (!paired) home()
                            else screen = if (!app.store.tourSeen) Screen.Tour(Screen.Remote) else Screen.Remote
                        }
                        Screen.Remote -> places.SaveableStateProvider("remote") {
                            RemoteScreen(
                                app.store, onSettings = { screen = Screen.Settings }, onUnpaired = { screen = Screen.Pair }, onAdd = addComputer,
                                notifier = app.notifier, notice = notice.takeIf { noticeStore === store }, onNoticeUsed = { notice = null },
                                onScanInvite = { screen = Screen.ScanGroupInvite },
                                pendingGroupInvite = pendingGroupInvite,
                                onGroupInviteUsed = { pendingGroupInvite = null },
                            )
                        }
                        Screen.Settings -> {
                            BackHandler(onBack = home)
                            SettingsScreen(
                                app.store, app.storage, onDone = home, onForgotten = { screen = Screen.Pair }, onTour = { screen = Screen.Tour(Screen.Settings) },
                                notifier = app.notifier,
                                onAdd = addComputer,
                            )
                        }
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
        takeNotice(intent, (application as SovraApp).storage.notificationSelection())?.let { link ->
            // Only someone with a paired computer has anything to go to.
            if ((application as SovraApp).store.state.value.desktop != null) {
                noticeStore = (application as SovraApp).store
                notice = link
                screen = Screen.Remote
            }
        }
        val data = intent?.data ?: return
        if (data.scheme == "sovra" && data.host == "remote-control") {
            // Any web page or app can open this link. With a computer already paired, the
            // person is asked first, so a link cannot quietly move the phone to another one.
            screen = Screen.Link(data.toString(), replacing = (application as SovraApp).store.state.value.desktop?.name)
        }
        intent.data = null
    }
}
