package eu.kanade.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.paging.CombinedLoadStates
import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * The items of a paged listing as the screens read them. On Android it is paging-compose's
 * LazyPagingItems; paging-compose has no desktop build, so the PC has its own on paging-common.
 */
expect class PagedItems<T : Any> {
    val itemCount: Int
    val loadState: CombinedLoadStates

    /** Returns the item and tells the pager that this position was reached. */
    operator fun get(index: Int): T?

    fun peek(index: Int): T?

    fun retry()

    fun refresh()
}

@Composable
expect fun <T : Any> Flow<PagingData<T>>.collectAsPagedItems(): PagedItems<T>

@Composable
fun <T : Any> StateFlow<Flow<PagingData<T>>>.collectAsPagedItems(): PagedItems<T> {
    val flow by collectAsState()
    return flow.collectAsPagedItems()
}
