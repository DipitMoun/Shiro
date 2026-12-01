package eu.kanade.tachiyomi.data.music

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.main.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Keeps the music going when the app is left: a foreground service with the usual media
 * notification (previous, play/pause, next, stop) and a media session, so the lock screen and
 * the headset buttons work. The playback itself is [MusicPlayer].
 */
class MusicPlaybackService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var session: MediaSessionCompat
    private var artworkUrl: String? = null
    private var artwork: Bitmap? = null
    private var artworkJob: Job? = null
    private var foreground = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // Headphones unplugged: the sound must not jump to the speaker.
            MusicPlayer.pause()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("Musique")
                .setShowBadge(false)
                .build(),
        )
        session = MediaSessionCompat(this, "ShiroMusic").apply {
            setCallback(
                object : MediaSessionCompat.Callback() {
                    override fun onPlay() = MusicPlayer.toggle()
                    override fun onPause() = MusicPlayer.toggle()
                    override fun onSkipToNext() = MusicPlayer.next()
                    override fun onSkipToPrevious() = MusicPlayer.previous()
                    override fun onSeekTo(pos: Long) = MusicPlayer.seekTo(pos.toInt())
                    override fun onStop() = MusicPlayer.stop()
                },
            )
            isActive = true
        }
        ContextCompat.registerReceiver(
            this,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        scope.launch {
            // Texts, artwork and buttons: only when the song or the play state changes, not every half second.
            MusicPlayer.state
                .map { Snapshot(it.track, it.playing, it.preparing, it.hasNext, it.hasPrevious, it.durationMs) }
                .distinctUntilChanged()
                .collect { render() }
        }
        scope.launch {
            MusicPlayer.state.map { it.positionMs / 1000 }.distinctUntilChanged().collect { updateSessionState() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> MusicPlayer.toggle()
            ACTION_NEXT -> MusicPlayer.next()
            ACTION_PREVIOUS -> MusicPlayer.previous()
            ACTION_STOP -> MusicPlayer.stop()
        }
        // A foreground service must call startForeground soon after it is started, whatever the state is.
        if (!foreground) showForeground()
        if (MusicPlayer.state.value.track == null) {
            endService()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { unregisterReceiver(noisyReceiver) }
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    private data class Snapshot(
        val track: MusicTrack?,
        val playing: Boolean,
        val preparing: Boolean,
        val hasNext: Boolean,
        val hasPrevious: Boolean,
        val durationMs: Int,
    )

    private fun render() {
        val state = MusicPlayer.state.value
        val track = state.track
        if (track == null) {
            endService()
            return
        }
        loadArtwork(track.coverUrl)
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track.artist ?: track.animeTitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "${track.animeTitle} · ${track.slug}")
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, state.durationMs.toLong())
                .apply { artwork?.let { putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it) } }
                .build(),
        )
        updateSessionState()
        val notification = buildNotification()
        if (state.playing || state.preparing) {
            if (!foreground) showForeground() else notify(notification)
        } else {
            // Paused: the notification stays, but it can be swiped away and the service is no longer pinned.
            if (foreground) {
                stopForegroundCompat()
                foreground = false
            }
            notify(notification)
        }
    }

    private fun updateSessionState() {
        val state = MusicPlayer.state.value
        val actions = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SEEK_TO or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_STOP
        val code = when {
            state.preparing -> PlaybackStateCompat.STATE_BUFFERING
            state.playing -> PlaybackStateCompat.STATE_PLAYING
            else -> PlaybackStateCompat.STATE_PAUSED
        }
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(code, state.positionMs.toLong(), if (state.playing) 1f else 0f)
                .build(),
        )
    }

    private fun loadArtwork(url: String?) {
        if (url == artworkUrl) return
        artworkUrl = url
        artwork = null
        artworkJob?.cancel()
        if (url == null) return
        artworkJob = scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    val request = ImageRequest.Builder(this@MusicPlaybackService).data(url).allowHardware(false).build()
                    SingletonImageLoader.get(this@MusicPlaybackService).execute(request).image?.toBitmap()
                }.getOrNull()
            }
            if (bitmap != null && artworkUrl == url) {
                artwork = bitmap
                render()
            }
        }
    }

    private fun buildNotification(): Notification {
        val state = MusicPlayer.state.value
        val track = state.track
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music_note_24dp)
            .setContentTitle(track?.title.orEmpty())
            .setContentText(track?.let { listOfNotNull(it.artist, "${it.animeTitle} · ${it.slug}").first() })
            .setSubText(track?.animeTitle)
            .setLargeIcon(artwork)
            .setContentIntent(open)
            .setDeleteIntent(action(ACTION_STOP))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(state.playing || state.preparing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(R.drawable.ic_skip_previous_24dp, "Précédent", action(ACTION_PREVIOUS))
            .addAction(
                if (state.playing) R.drawable.ic_pause_24dp else R.drawable.ic_play_arrow_24dp,
                if (state.playing) "Pause" else "Lecture",
                action(ACTION_TOGGLE),
            )
            .addAction(R.drawable.ic_skip_next_24dp, "Suivant", action(ACTION_NEXT))
            .addAction(R.drawable.ic_close_24dp, "Arrêter", action(ACTION_STOP))
            .setStyle(
                MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
        return builder.build()
    }

    private fun action(name: String): PendingIntent = PendingIntent.getService(
        this,
        name.hashCode(),
        Intent(this, MusicPlaybackService::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun showForeground() {
        val notification = buildNotification()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            foreground = true
        }
    }

    private fun notify(notification: Notification) {
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_DETACH)
    }

    private fun endService() {
        foreground = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
        stopSelf()
    }

    companion object {
        private const val CHANNEL_ID = "music_playback_channel"
        private const val NOTIFICATION_ID = -2201
        private const val ACTION_TOGGLE = "eu.kanade.tachiyomi.music.TOGGLE"
        private const val ACTION_NEXT = "eu.kanade.tachiyomi.music.NEXT"
        private const val ACTION_PREVIOUS = "eu.kanade.tachiyomi.music.PREVIOUS"
        private const val ACTION_STOP = "eu.kanade.tachiyomi.music.STOP"

        fun intent(context: Context): Intent = Intent(context, MusicPlaybackService::class.java)
    }
}
