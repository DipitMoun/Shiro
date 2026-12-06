package eu.kanade.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.paging.CombinedLoadStates
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.flow.Flow

/** paging-compose's LazyPagingItems; every read goes to its snapshot state. */
actual class PagedItems<T : Any>(private val items: LazyPagingItems<T>) {
    actual val itemCount: Int
        get() = items.itemCount

    actual val loadState: CombinedLoadStates
        get() = items.loadState

    actual operator fun get(index: Int): T? = items[index]

    actual fun peek(index: Int): T? = items.peek(index)

    actual fun retry() = items.retry()

    actual fun refresh() = items.refresh()
}

@Composable
actual fun <T : Any> Flow<PagingData<T>>.collectAsPagedItems(): PagedItems<T> {
    val items = collectAsLazyPagingItems()
    return remember(items) { PagedItems(items) }
}
