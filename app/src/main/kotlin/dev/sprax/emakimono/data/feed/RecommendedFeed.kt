package dev.sprax.emakimono.data.feed

import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.store.EntityStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class RecommendedFeed(
    store: EntityStore,
    first: suspend () -> WorkPageResult,
    next: suspend (String) -> WorkPageResult,
    awaitGate: suspend () -> Unit = {},
) {
    private val _rankingIds = MutableStateFlow<List<Long>>(emptyList())
    val rankingIds: StateFlow<List<Long>> = _rankingIds

    val feed = Feed(store, { first().also(::keepRanking) }, next, awaitGate, hintsNewer = false)

    private fun keepRanking(page: WorkPageResult) {
        _rankingIds.value = page.ranking.map { it.id }.distinct()
    }
}
