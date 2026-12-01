package eu.kanade.tachiyomi.data.music

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.ui.social.story.ThemeCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** One opening, ending or insert song of an anime. */
data class MusicTrack(
    val id: Long,
    /** "OP", "ED" or "IN". */
    val type: String,
    /** "OP1", "ED2"… */
    val slug: String,
    val title: String,
    val artist: String?,
    val animeTitle: String,
    val coverUrl: String?,
    val audioUrl: String?,
    val videoUrl: String?,
) {
    val playable: Boolean get() = audioUrl != null || videoUrl != null
}

/**
 * The one player of the app for songs: a queue, a position, and the commands. It lives with the
 * process; [MusicPlaybackService] keeps the process in the foreground and shows the notification
 * so the sound goes on when the app is left.
 */
object MusicPlayer {

    data class State(
        val queue: List<MusicTrack> = emptyList(),
        val index: Int = -1,
        val playing: Boolean = false,
        val preparing: Boolean = false,
        val positionMs: Int = 0,
        val durationMs: Int = 0,
        val failed: Boolean = false,
    ) {
        val track: MusicTrack? get() = queue.getOrNull(index)
        val hasNext: Boolean get() = index in 0 until queue.lastIndex
        val hasPrevious: Boolean get() = index > 0
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var appContext: Context? = null
    private var player: MediaPlayer? = null
    private var loadJob: Job? = null
    private var ticker: Job? = null
    private var focusRequest: AudioFocusRequest? = null
    private var resumeOnFocusGain = false

    /** Starts the queue at [index]. */
    fun play(context: Context, queue: List<MusicTrack>, index: Int) {
        val app = context.applicationContext
        appContext = app
        if (queue.getOrNull(index)?.playable != true) return
        _state.update { State(queue = queue, index = index, preparing = true) }
        // The service must be running before the sound starts, or the system stops the app in the background.
        ContextCompat.startForegroundService(app, MusicPlaybackService.intent(app))
        load(index)
    }

    fun toggle() {
        val current = _state.value
        if (current.track == null) return
        if (current.failed) {
            load(current.index)
            return
        }
        val mp = player ?: return
        if (current.preparing) return
        if (mp.isPlaying) pause() else resume()
    }

    fun pause() {
        val mp = player ?: return
        runCatching { if (mp.isPlaying) mp.pause() }
        resumeOnFocusGain = false
        stopTicker()
        _state.update { it.copy(playing = false, positionMs = runCatching { mp.currentPosition }.getOrDefault(it.positionMs)) }
    }

    private fun resume() {
        val mp = player ?: return
        if (!requestFocus()) return
        runCatching { mp.start() }
        _state.update { it.copy(playing = true) }
        startTicker()
    }

    fun next() {
        val current = _state.value
        if (current.hasNext) {
            _state.update { it.copy(index = current.index + 1, preparing = true, playing = false, failed = false, positionMs = 0, durationMs = 0) }
            load(current.index + 1)
        }
    }

    fun previous() {
        val current = _state.value
        // Like every player: a long way into the song, "previous" starts it again.
        if (current.positionMs > 3_000 || !current.hasPrevious) {
            seekTo(0)
        } else {
            _state.update { it.copy(index = current.index - 1, preparing = true, playing = false, failed = false, positionMs = 0, durationMs = 0) }
            load(current.index - 1)
        }
    }

    fun skipTo(index: Int) {
        val current = _state.value
        if (index !in current.queue.indices || current.queue[index].playable.not()) return
        _state.update { it.copy(index = index, preparing = true, playing = false, failed = false, positionMs = 0, durationMs = 0) }
        load(index)
    }

    fun seekTo(positionMs: Int) {
        val mp = player ?: return
        if (_state.value.preparing) return
        runCatching { mp.seekTo(positionMs) }
        _state.update { it.copy(positionMs = positionMs) }
    }

    /** Ends the playback and the notification. */
    fun stop() {
        loadJob?.cancel()
        stopTicker()
        releasePlayer()
        abandonFocus()
        _state.value = State()
    }

    private fun load(index: Int) {
        val app = appContext ?: return
        val track = _state.value.queue.getOrNull(index) ?: return
        loadJob?.cancel()
        stopTicker()
        releasePlayer()
        _state.update { it.copy(index = index, preparing = true, playing = false, failed = false, positionMs = 0, durationMs = 0) }
        loadJob = scope.launch {
            // The file goes to the cache first: the player cannot seek in a stream of unknown length.
            val source = track.audioUrl?.let { url -> ThemeCache.fetch(app, url)?.absolutePath ?: url }
                ?: track.videoUrl
            if (source == null) {
                fail()
                return@launch
            }
            val mp = MediaPlayer()
            player = mp
            runCatching {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build(),
                )
                mp.setDataSource(source)
                mp.setOnPreparedListener { prepared ->
                    _state.update { it.copy(preparing = false, durationMs = prepared.duration.coerceAtLeast(0)) }
                    resume()
                }
                mp.setOnCompletionListener {
                    stopTicker()
                    if (_state.value.hasNext) {
                        next()
                    } else {
                        _state.update { it.copy(playing = false, positionMs = it.durationMs) }
                    }
                }
                mp.setOnErrorListener { _, _, _ ->
                    fail()
                    true
                }
                mp.prepareAsync()
            }.onFailure { fail() }
        }
    }

    private fun fail() {
        stopTicker()
        _state.update { it.copy(preparing = false, playing = false, failed = true) }
    }

    private fun startTicker() {
        stopTicker()
        ticker = scope.launch {
            while (isActive) {
                val mp = player
                if (mp != null) {
                    val position = runCatching { mp.currentPosition }.getOrDefault(0)
                    _state.update { it.copy(positionMs = position) }
                }
                delay(500)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    private fun releasePlayer() {
        player?.let { runCatching { it.release() } }
        player = null
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (_state.value.playing) {
                    pause()
                    resumeOnFocusGain = true
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocusGain) {
                resumeOnFocusGain = false
                resume()
            }
        }
    }

    private fun requestFocus(): Boolean {
        val audio = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return true
        val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build(),
            )
            .setOnAudioFocusChangeListener(focusListener)
            .build()
            .also { focusRequest = it }
        return audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        val audio = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        focusRequest?.let { audio.abandonAudioFocusRequest(it) }
        focusRequest = null
    }
}
