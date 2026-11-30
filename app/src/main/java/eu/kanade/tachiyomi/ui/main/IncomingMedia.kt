package eu.kanade.tachiyomi.ui.main

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import eu.kanade.domain.entries.anime.model.toDomainAnime
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.domain.entries.anime.interactor.NetworkToLocalAnime
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import tachiyomi.source.local.entries.manga.LocalMangaSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** A file handed to Shiro by "open with": a comic archive or a video. */
internal data class IncomingMedia(val uri: Uri, val name: String, val kind: Kind) {
    enum class Kind { COMIC, VIDEO }

    /** The name of the file without its extension, safe as a folder name. */
    val title: String
        get() = name.substringBeforeLast('.', name)
            .replace(Regex("""[\\/:*?"<>|]"""), " ")
            .trim()
            .ifBlank { "Sans titre" }
}

/** What an imported file became: the id of the local entry to open. */
internal sealed interface ImportResult {
    data class Comic(val mangaId: Long) : ImportResult
    data class Video(val animeId: Long) : ImportResult
    data class Failed(val reason: String) : ImportResult
}

/**
 * Files opened with Shiro from a file manager or a messenger. Shiro reads comics and videos from its
 * local source folders, so the file is copied there (once: the same name is not copied twice) and
 * the entry that holds it opens, with the usual reader and player.
 */
internal object IncomingMediaImporter {

    private val comicExtensions = setOf("cbz", "cbr")
    private val comicTypes = setOf(
        "application/vnd.comicbook+zip",
        "application/x-cbz",
        "application/x-cbr",
        "application/vnd.comicbook-rar",
    )
    private val videoExtensions = setOf("mkv", "mp4", "webm", "avi", "mov", "m4v", "ts", "flv", "wmv", "3gp", "mpg", "mpeg")

    /** The file of a VIEW intent when it is a comic archive or a video, else null. */
    fun parse(context: Context, intent: Intent): IncomingMedia? {
        if (intent.action != Intent.ACTION_VIEW) return null
        val uri = intent.data ?: return null
        if (uri.scheme != "content" && uri.scheme != "file") return null
        val type = (intent.type ?: runCatching { context.contentResolver.getType(uri) }.getOrNull()).orEmpty().lowercase()
        val name = displayName(context, uri) ?: return null
        val extension = name.substringAfterLast('.', "").lowercase()
        val kind = when {
            extension in comicExtensions || type in comicTypes -> IncomingMedia.Kind.COMIC
            type.startsWith("video/") || extension in videoExtensions -> IncomingMedia.Kind.VIDEO
            else -> return null
        }
        return IncomingMedia(uri, name, kind)
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    suspend fun import(context: Context, media: IncomingMedia): ImportResult = withContext(Dispatchers.IO) {
        runCatching {
            val storage = Injekt.get<StorageManager>()
            val base = when (media.kind) {
                IncomingMedia.Kind.COMIC -> storage.getLocalMangaSourceDirectory()
                IncomingMedia.Kind.VIDEO -> storage.getLocalAnimeSourceDirectory()
            } ?: return@withContext ImportResult.Failed("Le dossier de la source locale est introuvable : vérifie le stockage dans les réglages.")

            val folder = base.findFile(media.title)?.takeIf { it.isDirectory }
                ?: base.createDirectory(media.title)
                ?: return@withContext ImportResult.Failed("Impossible de créer le dossier de l'entrée.")
            if (folder.findFile(media.name) == null) {
                val target = folder.createFile(media.name)
                    ?: return@withContext ImportResult.Failed("Impossible d'écrire le fichier.")
                val copied = context.contentResolver.openInputStream(media.uri)?.use { input ->
                    target.openOutputStream().use { output -> input.copyTo(output) }
                    true
                } ?: false
                if (!copied) {
                    target.delete()
                    return@withContext ImportResult.Failed("Fichier illisible.")
                }
            }

            when (media.kind) {
                IncomingMedia.Kind.COMIC -> {
                    val sManga = SManga.create().apply {
                        url = media.title
                        title = media.title
                    }
                    ImportResult.Comic(Injekt.get<NetworkToLocalManga>().await(sManga.toDomainManga(LocalMangaSource.ID)).id)
                }
                IncomingMedia.Kind.VIDEO -> {
                    val sAnime = SAnime.create().apply {
                        url = media.title
                        title = media.title
                    }
                    ImportResult.Video(Injekt.get<NetworkToLocalAnime>().await(sAnime.toDomainAnime(LocalAnimeSource.ID)).id)
                }
            }
        }.getOrElse { ImportResult.Failed(it.message ?: "Import impossible.") }
    }
}
