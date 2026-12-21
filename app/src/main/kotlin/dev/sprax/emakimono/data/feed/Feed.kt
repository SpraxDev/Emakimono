package dev.sprax.emakimono.data.feed

import dev.sprax.emakimono.data.api.ApiError
import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.store.EntityStore
import kotlinx.coroutines.flow.StateFlow

sealed interface LoadState {
    data object Idle : LoadState
    data object Loading : LoadState
    data class Failed(val error: ApiError) : LoadState
}

data class FeedState(
    val ids: List<Long> = emptyList(),
    val refresh: LoadState = LoadState.Idle,
    val append: LoadState = LoadState.Idle,
    val endReached: Boolean = false,
    val hasNewerHint: Boolean = false,
    val stalled: Boolean = false,
)

class Feed(
    private val store: EntityStore,
    first: suspend () -> WorkPageResult,
    next: suspend (String) -> WorkPageResult,
    awaitGate: suspend () -> Unit = {},
    hintsNewer: Boolean = true,
    initialIds: List<Long> = emptyList(),
) {
    private val pager = Pager(
        first, next, awaitGate,
        merge = ::mergeIntoStore,
        idsOf = { page -> page.works.map { it.id } },
        nextUrlOf = { it.nextUrl },
        hintsNewer = hintsNewer,
        initialIds = initialIds,
    )

    val state: StateFlow<FeedState> = pager.state

    suspend fun refresh() = pager.refresh()

    suspend fun loadMore() = pager.loadMore()

    private fun mergeIntoStore(page: WorkPageResult) {
        store.merge(page.works + page.ranking, page.users)
        page.series?.let { store.mergeSeries(listOf(it)) }
    }
}

fun fixedFeed(store: EntityStore, ids: List<Long>) =
    Feed(store, { error("fixed feed") }, { error("fixed feed") }, initialIds = ids)
