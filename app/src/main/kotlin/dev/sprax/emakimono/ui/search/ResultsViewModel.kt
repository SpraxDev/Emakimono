package dev.sprax.emakimono.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.UserFeed
import dev.sprax.emakimono.data.model.SearchSort
import dev.sprax.emakimono.data.model.SearchTarget
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.ui.common.ArtistPane
import dev.sprax.emakimono.ui.common.FeedPane
import dev.sprax.emakimono.ui.common.Messages
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.plus

const val WORKS_TAB = 0
const val ARTISTS_TAB = 1

data class SearchOptions(val sort: SearchSort, val target: SearchTarget)

class ResultsViewModel(
    private val word: String,
    exactTag: Boolean,
    isPremium: Boolean,
    private val searchFeed: (word: String, sort: SearchSort, target: SearchTarget) -> Feed,
    searchUsersFeed: (word: String) -> UserFeed,
    private val store: EntityStore,
    private val mutations: Mutations,
    private val messages: Messages,
    private val feeds: FeedRegistry,
) : ViewModel() {
    val sorts: List<SearchSort> =
        if (isPremium) SearchSort.entries else SearchSort.entries - SearchSort.Popular

    private val _options =
        MutableStateFlow(SearchOptions(SearchSort.Newest, if (exactTag) SearchTarget.ExactTag else SearchTarget.PartialTag))
    val options: StateFlow<SearchOptions> = _options

    private var worksJob: Job = SupervisorJob(viewModelScope.coroutineContext.job)
    private val _works = MutableStateFlow(worksPane(_options.value, worksJob))
    val works: StateFlow<FeedPane> = _works

    val artists = ArtistPane(searchUsersFeed(word), store, feeds, mutations, messages, viewModelScope)

    private val _selectedTab = MutableStateFlow(WORKS_TAB)
    val selectedTab: StateFlow<Int> = _selectedTab

    init {
        _works.value.show()
    }

    fun selectTab(index: Int) {
        _selectedTab.value = index
        if (index == ARTISTS_TAB) artists.show() else _works.value.show()
    }

    fun setSort(sort: SearchSort) = setOptions(_options.value.copy(sort = sort))

    fun setTarget(target: SearchTarget) = setOptions(_options.value.copy(target = target))

    fun toggleLike(workId: Long) = mutations.toggleLike(workId)

    private fun setOptions(options: SearchOptions) {
        if (options == _options.value) return
        _options.value = options
        _works.value.release()
        worksJob.cancel()
        worksJob = SupervisorJob(viewModelScope.coroutineContext.job)
        _works.value = worksPane(options, worksJob).also { it.show() }
    }

    private fun worksPane(options: SearchOptions, job: Job) =
        FeedPane(searchFeed(word, options.sort, options.target), store, feeds, messages, viewModelScope + job)

    override fun onCleared() {
        _works.value.release()
        artists.release()
    }
}
