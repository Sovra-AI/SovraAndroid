/*
 * The part of "Turn on notifications" that works with the app closed: a foreground service that holds the
 * connection to the paired computer while the app is closed, with a quiet notification
 * that says so and a Stop button. It only reads the notification list. Off by default.
 */
package ai.sovra.remote.notify

import ai.sovra.remote.MainActivity
import ai.sovra.remote.R
import ai.sovra.remote.SovraApp
import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.RemoteState
import ai.sovra.remote.data.RemoteStore
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** What the ongoing notification says, or null when there is nothing left to stay connected for. */
fun keptStatus(state: RemoteState, tooOld: Boolean): String? {
    val name = state.desktop?.name ?: return null
    return when (state.phase) {
        // These wait for the person: holding on would only use the battery.
        Phase.Unpaired, Phase.Revoked, Phase.Incompatible -> null
        Phase.Connected, Phase.WindowClosed -> if (tooOld) "Update Sovra on $name to get its notifications" else "Connected to $name"
        Phase.Disabled -> "Phone control is off on $name"
        Phase.Loading, Phase.Connecting, Phase.Unreachable, Phase.Busy -> "Waiting for $name"
    }
}

class KeepConnectedService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var bound: RemoteStore? = null
    private var statusJob: Job? = null
    private val app get() = application as SovraApp

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            app.store.setPreferences(app.store.state.value.preferences.copy(keepConnected = false))
            end()
            return START_NOT_STICKY
        }
        val status = keptStatus(app.store.state.value, false)
        if (status == null || !app.store.state.value.preferences.keepConnected) {
            // Android expects every foreground start to be shown before it ends.
            show("Not connected")
            end()
            return START_NOT_STICKY
        }
        if (!show(status)) {
            stopSelf()
            return START_NOT_STICKY
        }
        // A rapid switch can start the new session before Android destroys the
        // old service. Observe and release only the store this service owns.
        val store = app.store
        if (bound !== store) {
            statusJob?.cancel()
            bound?.keepLive(false)
            bound = store
            store.keepLive(true)
            statusJob = scope.launch {
                combine(store.state, store.agents.state) { state, agents -> keptStatus(state, agents.inboxTooOld) }
                    .distinctUntilChanged()
                    .collect { if (it == null) end() else show(it) }
            }
        }
        return START_STICKY
    }

    /** False when Android refuses (it restarted us while the app was closed): opening the app starts it again. */
    private fun show(status: String): Boolean = try {
        ServiceCompat.startForeground(
            this, ONGOING, ongoing(status),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0,
        )
        true
    } catch (error: RuntimeException) {
        Log.w("Sovra", "Could not stay connected: ${error.javaClass.simpleName}")
        false
    }

    private fun ongoing(status: String): Notification {
        app.notifier // makes the channels
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, KeepConnectedService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, PhoneNotifier.CONNECTION)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(status)
            .setContentText("So its notifications can reach this phone")
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .build()
    }

    private fun end() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        bound?.keepLive(false)
        super.onDestroy()
    }

    companion object {
        private const val ACTION_STOP = "ai.sovra.remote.STOP_STAYING_CONNECTED"
        private const val ONGOING = 2

        /** Match the service to the setting. Call it with the app on screen: Android refuses starts from the background. */
        fun match(context: Context, wanted: Boolean) {
            val intent = Intent(context, KeepConnectedService::class.java)
            if (!wanted) {
                context.stopService(intent)
                return
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (error: RuntimeException) {
                Log.w("Sovra", "Could not stay connected: ${error.javaClass.simpleName}")
            }
        }
    }
}
