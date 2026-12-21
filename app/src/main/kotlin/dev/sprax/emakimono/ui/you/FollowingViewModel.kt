package dev.sprax.emakimono.ui.you

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.UserFeed
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.ui.common.ArtistPane
import dev.sprax.emakimono.ui.common.Messages
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class FollowingViewModel(
    followedUsersFeed: (private: Boolean) -> UserFeed,
    store: EntityStore,
    mutations: Mutations,
    messages: Messages,
    feeds: FeedRegistry,
) : ViewModel() {
    val public = ArtistPane(followedUsersFeed(false), store, feeds, mutations, messages, viewModelScope)
    val private = ArtistPane(followedUsersFeed(true), store, feeds, mutations, messages, viewModelScope)

    private val _showPrivate = MutableStateFlow(false)
    val showPrivate: StateFlow<Boolean> = _showPrivate

    init {
        public.show()
    }

    fun setShowPrivate(value: Boolean) {
        _showPrivate.value = value
        pane(value).show()
    }

    fun pane(private: Boolean): ArtistPane = if (private) this.private else public

    override fun onCleared() {
        public.release()
        private.release()
    }
}
