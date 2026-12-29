/*
 * Phone-local audio playback for recordings and inline audio messages.
 * Strictly plays on the phone using Android's MediaPlayer; never triggers the desktop.
 * Enforces a single active player across the app, handles audio focus and headphone
 * unplug (`ACTION_AUDIO_BECOMING_NOISY`), and exposes playback state as a StateFlow.
 */
package ai.sovra.remote.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

val AUDIO_SPEED_OPTIONS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

data class AudioPlayerState(
    val activeKey: String? = null,
    val title: String? = null,
    val file: File? = null,
    val isLoading: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val error: String? = null,
)

class PhoneAudioPlayer private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(AudioPlayerState())
    val state: StateFlow<AudioPlayerState> = _state

    private var player: MediaPlayer? = null
    private var prepared = false
    private var ticker: Job? = null
    private var focusRequest: AudioFocusRequest? = null
    private var noisyRegistered = false
    private var resumeOnFocusGain = false

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pause()
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocusGain = _state.value.isPlaying
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                runCatching { player?.setVolume(0.25f, 0.25f) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                runCatching { player?.setVolume(1.0f, 1.0f) }
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    resume()
                }
            }
        }
    }

    companion object {
        @Volatile
        private var instance: PhoneAudioPlayer? = null

        fun shared(context: Context): PhoneAudioPlayer {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: PhoneAudioPlayer(context).also { instance = it }
            }
        }
    }

    fun isActive(key: String): Boolean = _state.value.activeKey == key

    fun playFile(
        key: String,
        title: String,
        file: File,
        fallbackDurationMs: Long = 0L,
    ) {
        val current = _state.value
        if (current.activeKey == key && current.file == file && prepared && player != null) {
            resume()
            return
        }
        releasePlayer()
        if (!file.isFile || file.length() == 0L) {
            _state.value = AudioPlayerState(
                activeKey = key,
                title = title,
                file = file,
                speed = current.speed,
                error = "The audio file could not be found on your phone.",
            )
            return
        }
        val speed = current.speed
        _state.value = AudioPlayerState(
            activeKey = key,
            title = title,
            file = file,
            isLoading = true,
            isPlaying = false,
            positionMs = 0L,
            durationMs = fallbackDurationMs.coerceAtLeast(0L),
            speed = speed,
            error = null,
        )
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(audioAttributes)
                setDataSource(file.absolutePath)
                setOnPreparedListener { ready ->
                    if (player !== ready) return@setOnPreparedListener
                    prepared = true
                    val actualDuration = runCatching { ready.duration.toLong() }.getOrDefault(0L)
                        .takeIf { it > 0L } ?: fallbackDurationMs.coerceAtLeast(0L)
                    applySpeed(ready, _state.value.speed)
                    _state.update {
                        it.copy(
                            isLoading = false,
                            durationMs = actualDuration,
                            positionMs = 0L,
                            error = null,
                        )
                    }
                    startPlayback(ready)
                }
                setOnCompletionListener { done ->
                    if (player !== done) return@setOnCompletionListener
                    stopTicker()
                    unregisterNoisy()
                    abandonFocus()
                    val end = _state.value.durationMs
                    _state.update { it.copy(isPlaying = false, positionMs = end) }
                }
                setOnErrorListener { errored, _, _ ->
                    if (player !== errored) return@setOnErrorListener true
                    releasePlayer()
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isPlaying = false,
                            error = "This audio format could not be played on your phone. Try opening or saving it.",
                        )
                    }
                    true
                }
            }
            player = mp
            mp.prepareAsync()
        } catch (_: IOException) {
            releasePlayer()
            _state.update {
                it.copy(
                    isLoading = false,
                    isPlaying = false,
                    error = "Could not open this audio file on your phone.",
                )
            }
        } catch (_: IllegalStateException) {
            releasePlayer()
            _state.update {
                it.copy(
                    isLoading = false,
                    isPlaying = false,
                    error = "Could not start playback on your phone.",
                )
            }
        }
    }

    fun togglePlayPause(key: String? = null) {
        if (key != null && _state.value.activeKey != key) return
        if (_state.value.isPlaying) pause() else resume()
    }

    fun pause() {
        val mp = player ?: return
        if (!prepared) return
        stopTicker()
        runCatching {
            if (mp.isPlaying) mp.pause()
        }
        unregisterNoisy()
        val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(_state.value.positionMs)
        _state.update { it.copy(isPlaying = false, positionMs = pos.coerceAtLeast(0L)) }
    }

    fun resume() {
        val mp = player ?: return
        if (!prepared) return
        if (_state.value.durationMs > 0L && _state.value.positionMs >= _state.value.durationMs - 150L) {
            runCatching { mp.seekTo(0) }
            _state.update { it.copy(positionMs = 0L) }
        }
        startPlayback(mp)
    }

    fun seekTo(positionMs: Long) {
        val mp = player ?: return
        if (!prepared) return
        val max = _state.value.durationMs.coerceAtLeast(0L)
        val target = if (max > 0L) positionMs.coerceIn(0L, max) else positionMs.coerceAtLeast(0L)
        runCatching { mp.seekTo(target.toInt()) }
        _state.update { it.copy(positionMs = target) }
    }

    fun seekBy(deltaMs: Long) {
        seekTo(_state.value.positionMs + deltaMs)
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        _state.update { it.copy(speed = clamped) }
        val mp = player ?: return
        if (prepared) {
            applySpeed(mp, clamped)
            if (!_state.value.isPlaying) {
                // PlaybackParams.setSpeed() can auto-start MediaPlayer on some Android builds.
                runCatching { if (mp.isPlaying) mp.pause() }
            }
        }
    }

    fun cycleSpeed() {
        val current = _state.value.speed
        val idx = AUDIO_SPEED_OPTIONS.indexOfFirst { kotlin.math.abs(it - current) < 0.05f }
        val next = AUDIO_SPEED_OPTIONS[(idx + 1) % AUDIO_SPEED_OPTIONS.size]
        setSpeed(next)
    }

    fun stop() {
        resumeOnFocusGain = false
        releasePlayer()
        _state.update { AudioPlayerState(speed = it.speed) }
    }

    private fun startPlayback(mp: MediaPlayer) {
        if (!requestFocus()) {
            _state.update { it.copy(isPlaying = false, error = "Another app is using audio right now.") }
            return
        }
        registerNoisy()
        runCatching {
            mp.setVolume(1.0f, 1.0f)
            applySpeed(mp, _state.value.speed)
            mp.start()
            _state.update { it.copy(isPlaying = true, error = null) }
            startTicker()
        }.onFailure {
            unregisterNoisy()
            abandonFocus()
            _state.update { it.copy(isPlaying = false, error = "Could not start playback.") }
        }
    }

    private fun applySpeed(mp: MediaPlayer, speed: Float) {
        runCatching {
            val params = PlaybackParams().setSpeed(speed).setPitch(1.0f)
            mp.playbackParams = params
        }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                val mp = player
                if (mp != null && prepared && _state.value.isPlaying) {
                    val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(_state.value.positionMs)
                    val dur = runCatching { mp.duration.toLong() }.getOrDefault(_state.value.durationMs)
                    _state.update {
                        it.copy(
                            positionMs = pos.coerceAtLeast(0L),
                            durationMs = if (dur > 0L) dur else it.durationMs,
                        )
                    }
                }
                delay(200L)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    private fun requestFocus(): Boolean {
        val manager = audioManager ?: return true
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(audioAttributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        focusRequest = req
        return manager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        val req = focusRequest ?: return
        focusRequest = null
        runCatching { audioManager?.abandonAudioFocusRequest(req) }
    }

    private fun registerNoisy() {
        if (noisyRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                appContext.registerReceiver(noisyReceiver, filter)
            }
            noisyRegistered = true
        }
    }

    private fun unregisterNoisy() {
        if (!noisyRegistered) return
        noisyRegistered = false
        runCatching { appContext.unregisterReceiver(noisyReceiver) }
    }

    private fun releasePlayer() {
        stopTicker()
        unregisterNoisy()
        abandonFocus()
        prepared = false
        val old = player
        player = null
        if (old != null) {
            runCatching { old.stop() }
            runCatching { old.reset() }
            runCatching { old.release() }
        }
    }
}
