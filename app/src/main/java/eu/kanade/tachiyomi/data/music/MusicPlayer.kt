package eu.kanade.tachiyomi.data.music

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import eu.kanade.tachiyomi.data.media.MediaEngine
import eu.kanade.tachiyomi.data.social.story.ThemeVideo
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
    /** Every video file of the song, the lightest first (the clip player can switch between them). */
    val videos: List<ThemeVideo> = emptyList(),
) {
    val playable: Boolean get() = audioUrl != null || videoUrl != null
}

/**
 * The one player of the app for songs: a queue, a position, and the commands. It lives with the
 * process; [MusicPlaybackService] keeps the process in the foreground and shows the notification
 * so the sound goes on when the app is left.
 *
 * The queue is one ExoPlayer playlist: the next song is loaded while the current one plays (no
 * gap), and every file goes through the shared cache of [MediaEngine].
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
    private var player: ExoPlayer? = null
    private var ticker: Job? = null

    /** Position in the queue of each playlist item (songs that cannot be played are left out). */
    private var queueIndexOfItem: List<Int> = emptyList()

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val exo = player ?: return
            when (playbackState) {
                Player.STATE_BUFFERING -> _state.update { it.copy(preparing = true) }
                Player.STATE_READY -> _state.update {
                    it.copy(preparing = false, failed = false, durationMs = exo.duration.coerceAtLeast(0).toInt())
                }
                Player.STATE_ENDED -> {
                    stopTicker()
                    _state.update { it.copy(playing = false, preparing = false, positionMs = it.durationMs) }
                }
                else -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(playing = isPlaying) }
            if (isPlaying) startTicker() else stopTicker()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val exo = player ?: return
            val queueIndex = queueIndexOfItem.getOrNull(exo.currentMediaItemIndex) ?: return
            _state.update { it.copy(index = queueIndex, positionMs = 0, durationMs = 0, failed = false) }
            prefetchAround(queueIndex)
        }

        override fun onPlayerError(error: PlaybackException) {
            fail()
        }
    }

    /** Starts the queue at [index]. */
    fun play(context: Context, queue: List<MusicTrack>, index: Int) {
        val app = context.applicationContext
        appContext = app
        if (queue.getOrNull(index)?.playable != true) return
        _state.update { State(queue = queue, index = index, preparing = true) }
        // The service must be running before the sound starts, or the system stops the app in the background.
        ContextCompat.startForegroundService(app, MusicPlaybackService.intent(app))
        load(app, queue, index)
    }

    fun toggle() {
        val current = _state.value
        if (current.track == null) return
        val exo = player ?: return
        if (current.failed) {
            // Same song again.
            _state.update { it.copy(failed = false, preparing = true) }
            exo.prepare()
            exo.play()
            return
        }
        if (exo.isPlaying) exo.pause() else exo.play()
    }

    fun pause() {
        player?.pause()
    }

    fun next() {
        val exo = player ?: return
        if (exo.hasNextMediaItem()) exo.seekToNextMediaItem()
    }

    fun previous() {
        val exo = player ?: return
        // Like every player: a long way into the song, "previous" starts it again.
        if (exo.currentPosition > 3_000 || !exo.hasPreviousMediaItem()) {
            exo.seekTo(0)
            _state.update { it.copy(positionMs = 0) }
        } else {
            exo.seekToPreviousMediaItem()
        }
    }

    fun skipTo(index: Int) {
        val current = _state.value
        if (index !in current.queue.indices || !current.queue[index].playable) return
        val item = queueIndexOfItem.indexOf(index)
        if (item < 0) return
        player?.let {
            it.seekTo(item, 0L)
            it.play()
        }
    }

    fun seekTo(positionMs: Int) {
        val exo = player ?: return
        exo.seekTo(positionMs.toLong())
        _state.update { it.copy(positionMs = positionMs) }
    }

    /** Ends the playback and the notification. */
    fun stop() {
        stopTicker()
        releasePlayer()
        _state.value = State()
    }

    private fun source(track: MusicTrack): String? = track.audioUrl ?: track.videoUrl

    private fun load(app: Context, queue: List<MusicTrack>, index: Int) {
        stopTicker()
        releasePlayer()
        val items = ArrayList<MediaItem>()
        val map = ArrayList<Int>()
        queue.forEachIndexed { position, track ->
            val url = source(track) ?: return@forEachIndexed
            items += MediaItem.Builder().setUri(url).setMediaId(position.toString()).build()
            map += position
        }
        queueIndexOfItem = map
        val start = map.indexOf(index).coerceAtLeast(0)
        val exo = MediaEngine.newPlayer(app, video = false)
        exo.addListener(listener)
        exo.setMediaItems(items, start, 0L)
        exo.prepare()
        exo.playWhenReady = true
        player = exo
        prefetchAround(index)
    }

    /** The clip of the song heard now (the user opens it most of the time) is brought in advance. */
    private fun prefetchAround(index: Int) {
        val app = appContext ?: return
        _state.value.queue.getOrNull(index)?.videoUrl?.let { MediaEngine.prefetch(app, it, video = true) }
    }

    private fun fail() {
        stopTicker()
        _state.update { it.copy(preparing = false, playing = false, failed = true) }
    }

    private fun startTicker() {
        stopTicker()
        ticker = scope.launch {
            while (isActive) {
                player?.let { exo ->
                    _state.update { it.copy(positionMs = exo.currentPosition.toInt().coerceAtLeast(0)) }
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
        player?.let {
            it.removeListener(listener)
            runCatching { it.release() }
        }
        player = null
        queueIndexOfItem = emptyList()
    }
}
