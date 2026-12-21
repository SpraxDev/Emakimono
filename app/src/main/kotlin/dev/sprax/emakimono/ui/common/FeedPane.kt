package dev.sprax.emakimono.ui.common

import dev.sprax.emakimono.data.api.ApiError
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.FeedState
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.store.EntityStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class GridUiState(
    val tiles: List<TileUi>,
    val refresh: LoadState,
    val append: LoadState,
    val isEmpty: Boolean,
    val hasNewerHint: Boolean,
    val stalled: Boolean,
)

class FeedPane(
    private val feed: Feed,
    store: EntityStore,
    private val feeds: FeedRegistry,
    private val messages: Messages,
    private val scope: CoroutineScope,
) {
    val feedKey: String = feeds.register(feed)

    private var shown = false
    private val loaded = MutableStateFlow(false)

    val state: StateFlow<GridUiState> = combine(feed.state, store.works, loaded, ::toUiState)
        .stateIn(scope, SharingStarted.Eagerly, toUiState(feed.state.value, store.works.value, loaded.value))

    fun show() {
        if (!shown) refresh()
    }

    fun refresh() {
        shown = true
        if (feed.state.value.refresh == LoadState.Loading) return
        scope.launch {
            feed.refresh()
            loaded.value = true
            reportRefreshFailure()
        }
    }

    fun retryAfterNoConnection() {
        val current = feed.state.value
        if (current.ids.isEmpty() && current.refresh == LoadState.Failed(ApiError.NoConnection)) refresh()
    }

    fun loadMore() {
        scope.launch { feed.loadMore() }
    }

    fun release() = feeds.release(feedKey)

    private fun reportRefreshFailure() {
        val current = feed.state.value
        val failed = current.refresh as? LoadState.Failed ?: return
        if (current.ids.isNotEmpty()) messages.show(failed.error.message())
    }
}

private fun toUiState(feed: FeedState, works: Map<Long, Work>, loaded: Boolean): GridUiState {
    val tiles = feed.ids.mapNotNull { works[it]?.toTile() }
    return GridUiState(
        tiles = tiles,
        refresh = feed.refresh,
        append = feed.append,
        isEmpty = loaded && tiles.isEmpty() && feed.refresh == LoadState.Idle,
        hasNewerHint = feed.hasNewerHint,
        stalled = feed.stalled,
    )
}
