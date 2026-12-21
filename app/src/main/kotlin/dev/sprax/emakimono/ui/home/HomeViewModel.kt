package dev.sprax.emakimono.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.RecommendedFeed
import dev.sprax.emakimono.data.feed.UserFeed
import dev.sprax.emakimono.data.model.RankingMode
import dev.sprax.emakimono.data.settings.HomeStart
import dev.sprax.emakimono.data.settings.LocalSettings
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.ui.common.ArtistPane
import dev.sprax.emakimono.ui.common.FeedPane
import dev.sprax.emakimono.ui.common.FixedFeedKeys
import dev.sprax.emakimono.ui.common.Messages
import dev.sprax.emakimono.ui.common.PreviewUi
import dev.sprax.emakimono.ui.common.toPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

const val FOR_YOU_TAB = 0
const val FOLLOWING_TAB = 1
const val RANKINGS_TAB = 2
const val ARTISTS_TAB = 3

class HomeViewModel(
    recommended: RecommendedFeed,
    followingFeed: Feed,
    private val rankingFeed: (RankingMode) -> Feed,
    artistsFeed: UserFeed,
    private val store: EntityStore,
    private val mutations: Mutations,
    private val messages: Messages,
    private val feeds: FeedRegistry,
    private val settings: LocalSettings,
    online: Flow<Boolean>,
) : ViewModel() {
    val forYou = FeedPane(recommended.feed, store, feeds, messages, viewModelScope)
    val following = FeedPane(followingFeed, store, feeds, messages, viewModelScope)
    val artists = ArtistPane(artistsFeed, store, feeds, mutations, messages, viewModelScope)
    private val rankingPanes = mutableMapOf<RankingMode, FeedPane>()

    private val _rankingMode = MutableStateFlow(RankingMode.Daily)
    val rankingMode: StateFlow<RankingMode> = _rankingMode

    private val _selectedTab = MutableStateFlow<Int?>(null)
    val selectedTab: StateFlow<Int?> = _selectedTab

    val ranking: StateFlow<List<PreviewUi>> =
        combine(recommended.rankingIds, store.works) { ids, works -> ids.mapNotNull { works[it]?.toPreview() } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val rankingRowKeys = FixedFeedKeys(store, feeds)

    init {
        viewModelScope.launch { selectTab(startTab()) }
        viewModelScope.launch { online.drop(1).filter { it }.collect { retryTabsAfterNoConnection() } }
    }

    private fun retryTabsAfterNoConnection() {
        forYou.retryAfterNoConnection()
        following.retryAfterNoConnection()
        rankingPanes.values.forEach { it.retryAfterNoConnection() }
        artists.retryAfterNoConnection()
    }

    private suspend fun startTab(): Int = when (settings.homeStart.first()) {
        HomeStart.LastUsed -> settings.lastHomeTab.first().coerceIn(FOR_YOU_TAB, ARTISTS_TAB)
        HomeStart.ForYou -> FOR_YOU_TAB
        HomeStart.Following -> FOLLOWING_TAB
        HomeStart.Rankings -> RANKINGS_TAB
        HomeStart.Artists -> ARTISTS_TAB
    }

    fun selectTab(index: Int) {
        _selectedTab.value = index
        when (index) {
            FOR_YOU_TAB -> forYou.show()
            FOLLOWING_TAB -> following.show()
            RANKINGS_TAB -> rankingPane(rankingMode.value).show()
            ARTISTS_TAB -> artists.show()
        }
        viewModelScope.launch { settings.setLastHomeTab(index) }
    }

    fun setRankingMode(mode: RankingMode) {
        _rankingMode.value = mode
        rankingPane(mode).show()
    }

    fun rankingPane(mode: RankingMode): FeedPane =
        rankingPanes.getOrPut(mode) { FeedPane(rankingFeed(mode), store, feeds, messages, viewModelScope) }

    fun toggleLike(id: Long) = mutations.toggleLike(id)

    fun openRanking(): String = rankingRowKeys.keyFor(RANKINGS_TAB, ranking.value.map { it.id })

    override fun onCleared() {
        forYou.release()
        following.release()
        rankingPanes.values.forEach { it.release() }
        artists.release()
        rankingRowKeys.releaseAll()
    }
}
