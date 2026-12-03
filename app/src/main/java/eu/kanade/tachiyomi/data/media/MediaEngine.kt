package eu.kanade.tachiyomi.data.media

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The one way the app plays what comes from the network (songs, clips, extracts of stories).
 *
 * Every player shares the same disk cache: what was heard once is not downloaded again, a seek
 * inside a known part is instant, and [prefetch] brings the start of the next item before it is
 * needed, so the change of track or story is immediate. The network goes through the app's own
 * OkHttp client, like everything else.
 */
@OptIn(UnstableApi::class)
object MediaEngine {

    /** Kept on disk; the system may empty the cache folder on its own when the phone lacks room. */
    private const val CACHE_BYTES = 256L * 1024 * 1024

    private const val AUDIO_PREFETCH_BYTES = 4L * 1024 * 1024
    private const val VIDEO_PREFETCH_BYTES = 3L * 1024 * 1024

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefetching = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var cache: SimpleCache? = null

    private fun cache(context: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(
            File(context.applicationContext.cacheDir, "media3"),
            LeastRecentlyUsedCacheEvictor(CACHE_BYTES),
            StandaloneDatabaseProvider(context.applicationContext),
        ).also { cache = it }
    }

    private fun dataSourceFactory(context: Context): CacheDataSource.Factory {
        val client = Injekt.get<NetworkHelper>().client
        return CacheDataSource.Factory()
            .setCache(cache(context))
            .setUpstreamDataSourceFactory(OkHttpDataSource.Factory(client))
            // A damaged cache entry must not stop the playback: read from the network instead.
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /**
     * A player for [context]. [video] false turns the picture off (a song taken from a clip only
     * decodes the sound); [handleFocus] lets the player pause for a call or another app.
     */
    fun newPlayer(context: Context, video: Boolean, handleFocus: Boolean = true): ExoPlayer {
        val app = context.applicationContext
        // Short start-up buffer so the sound begins fast, a long one so a bad network does not cut it.
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 20_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 400,
                /* bufferForPlaybackAfterRebufferMs = */ 1_500,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        return ExoPlayer.Builder(app)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory(app)))
            .setLoadControl(load)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(if (video) C.AUDIO_CONTENT_TYPE_MOVIE else C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                handleFocus,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                if (!video) {
                    trackSelectionParameters = trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                        .build()
                }
            }
    }

    /**
     * Brings the start of [url] into the cache in the background. Does nothing when it is already
     * there or on its way; never throws, a prefetch that fails is only a missed head start.
     */
    fun prefetch(context: Context, url: String?, video: Boolean) {
        if (url.isNullOrBlank() || !prefetching.add(url)) return
        val app = context.applicationContext
        io.launch {
            runCatching {
                val spec = DataSpec.Builder()
                    .setUri(Uri.parse(url))
                    .setLength(if (video) VIDEO_PREFETCH_BYTES else AUDIO_PREFETCH_BYTES)
                    .build()
                CacheWriter(dataSourceFactory(app).createDataSource(), spec, null, null).cache()
            }
            prefetching.remove(url)
        }
    }
}
