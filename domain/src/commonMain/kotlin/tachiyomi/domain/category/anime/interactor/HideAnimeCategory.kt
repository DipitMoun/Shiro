package tachiyomi.domain.category.anime.interactor

import tachiyomi.core.common.util.lang.withNonCancellableContext
import tachiyomi.core.common.util.system.LogLevel
import tachiyomi.core.common.util.system.log
import tachiyomi.domain.category.anime.repository.AnimeCategoryRepository
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryUpdate

class HideAnimeCategory(
    private val categoryRepository: AnimeCategoryRepository,
) {

    suspend fun await(category: Category) = withNonCancellableContext {
        val update = CategoryUpdate(
            id = category.id,
            hidden = !category.hidden,
        )

        try {
            categoryRepository.updatePartialAnimeCategory(update)
            RenameAnimeCategory.Result.Success
        } catch (e: Exception) {
            log(LogLevel.ERROR, e)
            Result.InternalError(e)
        }
    }

    sealed class Result {
        data object Success : Result()
        data class InternalError(val error: Throwable) : Result()
    }
}
