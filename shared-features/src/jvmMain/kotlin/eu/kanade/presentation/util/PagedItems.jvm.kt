package eu.kanade.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.paging.CombinedLoadStates
import androidx.paging.ItemSnapshotList
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull

/** Same contract as paging-compose's LazyPagingItems, on the desktop main thread. */
actual class PagedItems<T : Any> internal constructor(private val flow: Flow<PagingData<T>>) {

    private val presenter = object : PagingDataPresenter<T>(Dispatchers.Main, null) {
        override suspend fun presentPagingDataEvent(event: PagingDataEvent<T>) {
            snapshot = snapshot()
        }
    }

    private var snapshot: ItemSnapshotList<T> by mutableStateOf(presenter.snapshot())

    actual val itemCount: Int
        get() = snapshot.size

    private var loadStates: CombinedLoadStates by mutableStateOf(
        presenter.loadStateFlow.value ?: InitialLoadStates,
    )

    actual val loadState: CombinedLoadStates
        get() = loadStates

    actual operator fun get(index: Int): T? {
        presenter[index]
        return snapshot[index]
    }

    actual fun peek(index: Int): T? = snapshot[index]

    actual fun retry() = presenter.retry()

    actual fun refresh() = presenter.refresh()

    internal suspend fun collectLoadState() {
        presenter.loadStateFlow.filterNotNull().collect { loadStates = it }
    }

    internal suspend fun collectPagingData() {
        flow.collectLatest { presenter.collectFrom(it) }
    }

    private companion object {
        val Incomplete = LoadState.NotLoading(endOfPaginationReached = false)
        val InitialLoadStates = CombinedLoadStates(
            refresh = LoadState.Loading,
            prepend = Incomplete,
            append = Incomplete,
            source = LoadStates(LoadState.Loading, Incomplete, Incomplete),
        )
    }
}

@Composable
actual fun <T : Any> Flow<PagingData<T>>.collectAsPagedItems(): PagedItems<T> {
    val items = remember(this) { PagedItems(this) }
    LaunchedEffect(items) { items.collectPagingData() }
    LaunchedEffect(items) { items.collectLoadState() }
    return items
}
