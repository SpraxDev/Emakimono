package dev.sprax.emakimono.ui.series

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.model.Series
import dev.sprax.emakimono.data.model.User
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.ui.common.FeedPane
import dev.sprax.emakimono.ui.common.GridUiState
import dev.sprax.emakimono.ui.common.Messages
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class SeriesHeaderUi(
    val known: Boolean,
    val title: String,
    val artistId: Long?,
    val artistName: String,
    val partCount: Int,
    val watched: Boolean?,
)

class SeriesViewModel(
    private val seriesId: Long,
    store: EntityStore,
    seriesFeed: (seriesId: Long) -> Feed,
    private val mutations: Mutations,
    messages: Messages,
    feeds: FeedRegistry,
) : ViewModel() {
    val pane = FeedPane(seriesFeed(seriesId), store, feeds, messages, viewModelScope)

    val header: StateFlow<SeriesHeaderUi> = combine(store.series, store.users) { series, users ->
        toHeader(series[seriesId], users)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, toHeader(store.series.value[seriesId], store.users.value))

    val grid: StateFlow<GridUiState> = combine(pane.state, store.series) { state, series ->
        state.withPartNumbers(series[seriesId]?.workCount)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, pane.state.value.withPartNumbers(store.series.value[seriesId]?.workCount))

    init {
        pane.show()
    }

    fun toggleWatch() = mutations.toggleWatch(seriesId)

    fun toggleLike(workId: Long) = mutations.toggleLike(workId)

    override fun onCleared() = pane.release()
}

private fun toHeader(series: Series?, users: Map<Long, User>) = SeriesHeaderUi(
    known = series != null,
    title = series?.title.orEmpty(),
    artistId = series?.userId,
    artistName = series?.let { users[it.userId]?.name }.orEmpty(),
    partCount = series?.workCount ?: 0,
    watched = series?.watched,
)

// Pixiv lists the newest part first; a series with deleted parts can be numbered off by their count.
private fun GridUiState.withPartNumbers(workCount: Int?): GridUiState = copy(
    tiles = tiles.mapIndexed { index, tile ->
        val part = workCount?.minus(index)?.takeIf { it > 0 }
        tile.copy(badge = part?.let { "Part $it" })
    },
)
