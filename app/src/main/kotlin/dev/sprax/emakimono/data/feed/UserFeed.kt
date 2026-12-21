package dev.sprax.emakimono.data.feed

import dev.sprax.emakimono.data.api.UserPageResult
import dev.sprax.emakimono.data.store.EntityStore
import kotlinx.coroutines.flow.StateFlow


class UserFeed(
    private val store: EntityStore,
    first: suspend () -> UserPageResult,
    next: suspend (String) -> UserPageResult,
    awaitGate: suspend () -> Unit = {},
) {
    private val pager = Pager(
        first, next, awaitGate,
        merge = ::mergeIntoStore,
        idsOf = { page -> page.users.map { it.id } },
        nextUrlOf = { it.nextUrl },
        hintsNewer = false,
    )

    val state: StateFlow<FeedState> = pager.state

    suspend fun refresh() = pager.refresh()

    suspend fun loadMore() = pager.loadMore()

    private fun mergeIntoStore(page: UserPageResult) {
        store.merge(page.works, page.users)
        store.mergePreviews(page.previews)
    }
}
