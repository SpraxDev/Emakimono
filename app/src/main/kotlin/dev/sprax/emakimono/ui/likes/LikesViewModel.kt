package dev.sprax.emakimono.ui.likes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.ui.common.FeedPane
import dev.sprax.emakimono.ui.common.Messages
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class LikesViewModel(
    userId: Long,
    store: EntityStore,
    bookmarksFeed: (userId: Long, private: Boolean) -> Feed,
    private val mutations: Mutations,
    messages: Messages,
    feeds: FeedRegistry,
) : ViewModel() {
    val public = FeedPane(bookmarksFeed(userId, false), store, feeds, messages, viewModelScope)
    val private = FeedPane(bookmarksFeed(userId, true), store, feeds, messages, viewModelScope)

    private val _showPrivate = MutableStateFlow(false)
    val showPrivate: StateFlow<Boolean> = _showPrivate

    init {
        public.show()
    }

    fun setShowPrivate(value: Boolean) {
        _showPrivate.value = value
        pane(value).show()
    }

    fun pane(private: Boolean): FeedPane = if (private) this.private else public

    fun toggleLike(workId: Long) = mutations.toggleLike(workId)

    override fun onCleared() {
        public.release()
        private.release()
    }
}
