package dev.sprax.emakimono.ui.common

import dev.sprax.emakimono.data.api.ApiError
import dev.sprax.emakimono.data.feed.FeedState
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.feed.UserFeed
import dev.sprax.emakimono.data.model.User
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ArtistRowUi(
    val id: Long,
    val name: String,
    val avatarUrl: String,
    val followed: Boolean,
    val followPrivate: Boolean,
    val previews: List<PreviewUi>,
)

data class ArtistListUiState(
    val rows: List<ArtistRowUi>,
    val refresh: LoadState,
    val append: LoadState,
    val isEmpty: Boolean,
    val stalled: Boolean,
)

class ArtistPane(
    private val feed: UserFeed,
    private val store: EntityStore,
    feeds: FeedRegistry,
    private val mutations: Mutations,
    private val messages: Messages,
    private val scope: CoroutineScope,
) {
    private var shown = false
    private val loaded = MutableStateFlow(false)
    private val previewKeys = FixedFeedKeys(store, feeds)

    val state: StateFlow<ArtistListUiState> =
        combine(feed.state, store.users, store.previews, store.works, combine(loaded, store.privateFollows, ::Pair)) {
                feed, users, previews, works, (loaded, privateFollows) ->
            toUiState(feed, users, previews, works, loaded, privateFollows)
        }.stateIn(scope, SharingStarted.Eagerly, initialState())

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

    fun toggleFollow(userId: Long) = mutations.toggleFollow(userId)

    fun toggleLike(workId: Long) = mutations.toggleLike(workId)

    fun openPreview(userId: Long): String = previewKeys.keyFor(userId, store.previews.value[userId].orEmpty())

    fun release() = previewKeys.releaseAll()

    private fun reportRefreshFailure() {
        val current = feed.state.value
        val failed = current.refresh as? LoadState.Failed ?: return
        if (current.ids.isNotEmpty()) messages.show(failed.error.message())
    }

    private fun initialState() =
        toUiState(
            feed.state.value, store.users.value, store.previews.value, store.works.value, loaded.value, store.privateFollows.value,
        )
}

private fun toUiState(
    feed: FeedState,
    users: Map<Long, User>,
    previews: Map<Long, List<Long>>,
    works: Map<Long, Work>,
    loaded: Boolean,
    privateFollows: Set<Long>,
): ArtistListUiState {
    val rows = feed.ids.mapNotNull { id ->
        users[id]?.toRow(id in privateFollows, previews[id].orEmpty().mapNotNull { works[it]?.toPreview() })
    }
    return ArtistListUiState(
        rows = rows,
        refresh = feed.refresh,
        append = feed.append,
        isEmpty = loaded && rows.isEmpty() && feed.refresh == LoadState.Idle,
        stalled = feed.stalled,
    )
}

private fun User.toRow(followPrivate: Boolean, previews: List<PreviewUi>) =
    ArtistRowUi(id, name, avatarUrl, isFollowed, followPrivate, previews)
