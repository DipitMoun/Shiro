package tachiyomi.domain.category.manga.interactor

import tachiyomi.core.common.util.system.LogLevel
import tachiyomi.core.common.util.system.log
import tachiyomi.domain.entries.manga.repository.MangaRepository

class SetMangaCategories(
    private val mangaRepository: MangaRepository,
) {

    suspend fun await(mangaId: Long, categoryIds: List<Long>) {
        try {
            mangaRepository.setMangaCategories(mangaId, categoryIds)
        } catch (e: Exception) {
            log(LogLevel.ERROR, e)
        }
    }
}
