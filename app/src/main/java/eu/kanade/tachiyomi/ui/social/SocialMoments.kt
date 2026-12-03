package eu.kanade.tachiyomi.ui.social

import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.social.WorkSourceRefs
import eu.kanade.tachiyomi.data.social.home.HomeRoomService
import eu.kanade.tachiyomi.data.social.home.ThreadSubscriptions
import eu.kanade.tachiyomi.data.social.identity.EpisodeKey
import eu.kanade.tachiyomi.data.social.identity.WorkId
import eu.kanade.tachiyomi.data.social.identity.WorkIdentity
import eu.kanade.tachiyomi.data.social.matrix.MatrixSessionManager
import eu.kanade.tachiyomi.data.social.matrix.MomentAnchor
import eu.kanade.tachiyomi.data.social.matrix.MomentClient
import eu.kanade.tachiyomi.data.social.matrix.MomentEpisode
import eu.kanade.tachiyomi.data.social.matrix.MomentPayload
import eu.kanade.tachiyomi.data.social.matrix.MomentSource
import eu.kanade.tachiyomi.data.social.matrix.MomentWork
import eu.kanade.tachiyomi.data.social.matrix.SocialCommand
import eu.kanade.tachiyomi.data.social.matrix.SocialCommandDispatcher
import eu.kanade.tachiyomi.data.social.matrix.SocialError
import eu.kanade.tachiyomi.data.social.matrix.SocialResult
import eu.kanade.tachiyomi.data.social.matrix.SocialRoomKey
import eu.kanade.tachiyomi.data.social.matrix.SocialSessionState
import eu.kanade.tachiyomi.data.social.matrix.catalog.SocialThreadCatalog
import eu.kanade.tachiyomi.data.social.matrix.room.SocialRoomService
import eu.kanade.tachiyomi.data.social.matrix.session.MatrixSessionBootstrap
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.domain.items.episode.model.Episode
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant

/**
 * A moment as the chat sends it: up to five timecodes of an episode, or pages of a chapter for a
 * manga, with the optional note. Shared by the work chat and the quick share button of the player
 * and the reader, so a moment is the same card wherever it comes from.
 */
internal fun buildMomentPayload(
    context: SocialChatContext,
    episode: SocialChatEpisode,
    note: String,
    positions: List<Long>,
): MomentPayload {
    if (context.medium == SocialChatMedium.MANGA) {
        return MomentPayload(
            v = MomentPayload.PAGE_VERSION,
            work = MomentWork(
                id = context.work.id.value,
                ids = context.work.ids,
                title = context.work.title,
                format = "MANGA",
            ),
            episode = MomentEpisode(
                key = episode.key.value,
                number = episode.number,
                kind = "regular",
                numbering = "unknown",
                title = episode.title,
            ),
            moments = positions
                .map { it.toInt().coerceIn(1, 9999) }
                .distinct()
                .take(5)
                .map { page -> MomentAnchor(page = page) },
            note = note.takeIf { it.isNotBlank() },
            source = MomentSource(key = context.work.id.value, kind = "reader"),
            capturedAt = Instant.now().toString(),
            client = MomentClient("Shiro", BuildConfig.VERSION_NAME),
        )
    }
    val durationMs = episode.durationSeconds.takeIf { it > 0L }?.times(1000L)
    return MomentPayload(
        v = MomentPayload.VERSION,
        work = MomentWork(
            id = context.work.id.value,
            ids = context.work.ids,
            title = context.work.title,
        ),
        episode = MomentEpisode(
            key = episode.key.value,
            number = episode.number,
            season = null,
            kind = "regular",
            numbering = "unknown",
            title = episode.title,
        ),
        moments = positions
            .distinct()
            .take(5)
            .map { positionMs ->
                MomentAnchor(
                    positionMs = positionMs.coerceAtLeast(0L),
                    beforeMs = 15_000L,
                    afterMs = 15_000L,
                )
            },
        note = note.takeIf { it.isNotBlank() },
        source = MomentSource(
            key = context.work.id.value,
            kind = "local",
            durationMs = durationMs,
        ),
        capturedAt = Instant.now().toString(),
        client = MomentClient("Shiro", BuildConfig.VERSION_NAME),
    )
}

/** The chat context of a work, built the same way as from its page (same work id, same thread). */
internal object SocialWorkContexts {

    fun forAnime(anime: Anime, episodes: List<SocialChatEpisode>): SocialChatContext {
        val workId = WorkId.localStable(anime.source, anime.url)
        return SocialChatContext(
            animeId = anime.id,
            work = WorkIdentity(
                id = workId,
                ids = mapOf("local" to workId.remoteId),
                title = anime.title,
                legacyId = WorkId.parse("local:${anime.id}"),
                addedAt = anime.dateAdded,
                source = WorkSourceRefs.forAnime(anime),
            ),
            title = anime.title,
            posterUrl = anime.thumbnailUrl,
            episodes = episodes,
        )
    }

    fun forManga(manga: Manga, chapters: List<SocialChatEpisode>): SocialChatContext {
        val workId = WorkId.localStable(manga.source, manga.url)
        return SocialChatContext(
            animeId = manga.id,
            work = WorkIdentity(
                id = workId,
                ids = mapOf("local" to workId.remoteId),
                title = manga.title,
                legacyId = WorkId.parse("local:${manga.id}"),
                addedAt = manga.dateAdded,
                source = WorkSourceRefs.forManga(manga),
            ),
            title = manga.title,
            posterUrl = manga.thumbnailUrl,
            episodes = chapters,
            medium = SocialChatMedium.MANGA,
        )
    }

    fun episodeOf(episode: Episode): SocialChatEpisode {
        val number = episode.episodeNumber.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        return SocialChatEpisode(
            id = episode.id,
            key = EpisodeKey.of(number),
            number = number,
            title = episode.name,
            durationSeconds = episode.totalSeconds,
        )
    }

    /** Same as [episodeOf] for the episode model the player works with. */
    fun episodeOf(episode: eu.kanade.tachiyomi.data.database.models.anime.Episode): SocialChatEpisode {
        val number = episode.episode_number.toDouble().takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        return SocialChatEpisode(
            id = episode.id ?: 0L,
            key = EpisodeKey.of(number),
            number = number,
            title = episode.name,
            durationSeconds = episode.total_seconds,
        )
    }

    /** Same as [chapterOf] for the chapter model the reader works with. */
    fun chapterOf(chapter: eu.kanade.tachiyomi.data.database.models.manga.Chapter): SocialChatEpisode {
        val number = chapter.chapter_number.toDouble().takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        return SocialChatEpisode(
            id = chapter.id ?: 0L,
            key = EpisodeKey.of(number),
            number = number,
            title = chapter.name,
            durationSeconds = 0L,
        )
    }

    fun chapterOf(chapter: Chapter): SocialChatEpisode {
        val number = chapter.chapterNumber.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        return SocialChatEpisode(
            id = chapter.id,
            key = EpisodeKey.of(number),
            number = number,
            title = chapter.name,
            durationSeconds = 0L,
        )
    }
}

/**
 * Sends one moment from the player or the reader without opening the chat: into the user's own
 * thread of the work, created first when it does not exist yet (the same calls as the chat's first
 * message), and subscribes the user to its replies.
 */
internal class QuickMomentSender(
    private val session: MatrixSessionManager = Injekt.get(),
    private val roomService: SocialRoomService = Injekt.get(),
    private val catalog: SocialThreadCatalog = Injekt.get(),
    private val dispatcher: SocialCommandDispatcher = Injekt.get(),
    private val subscriptions: ThreadSubscriptions = Injekt.get(),
    private val homes: HomeRoomService = Injekt.get(),
) {

    /** True when the social session is already up (the button is shown only then). */
    fun available(): Boolean = session.state.value is SocialSessionState.Authenticated

    /** Restores the saved social session if needed; true when there is one. */
    suspend fun prepare(): Boolean = MatrixSessionBootstrap.ensureRestored(session)

    suspend fun send(
        context: SocialChatContext,
        episode: SocialChatEpisode,
        position: Long,
        note: String,
    ): SocialResult<String> {
        MatrixSessionBootstrap.ensureRestored(session)
        val self = (session.state.value as? SocialSessionState.Authenticated)?.account?.userId
            ?: return SocialResult.Failure(SocialError.Unknown("Social n'est pas connecté"))

        val own = (catalog.discover(context.work, EpisodeKey.MAIN, self) as? SocialResult.Success)
            ?.value.orEmpty()
            .firstOrNull { it.isOwn }
        val (roomId, rootEventId) = if (own != null) {
            own.roomId to own.threadRootEventId
        } else {
            val created = roomService.ensureThreadRoot(
                roomKey = SocialRoomKey(authorMxid = self, workId = context.work.id),
                episodeKey = "MAIN",
                workTitle = context.title,
                medium = if (context.medium == SocialChatMedium.MANGA) "manga" else "anime",
            )
            val root = when (created) {
                is SocialResult.Success -> created.value
                is SocialResult.Failure -> return created
            }
            val room = homes.homeRoomOf(self)
                ?: return SocialResult.Failure(SocialError.Unknown("Salon personnel introuvable"))
            room to root
        }

        val payload = buildMomentPayload(context, episode, note.trim(), listOf(position))
        val result = dispatcher.execute(SocialCommand.PublishToThread(roomId, rootEventId, payload))
        if (result is SocialResult.Success) {
            // Whoever writes in a thread is told about its next messages.
            subscriptions.subscribe(roomId, rootEventId)
        }
        return result
    }
}
