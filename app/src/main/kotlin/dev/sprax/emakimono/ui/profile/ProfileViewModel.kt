package dev.sprax.emakimono.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sprax.emakimono.data.api.SeriesListResult
import dev.sprax.emakimono.data.api.AppApi
import dev.sprax.emakimono.data.api.toApiError
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.feed.waitingOutRateLimits
import dev.sprax.emakimono.data.model.Series
import dev.sprax.emakimono.data.model.User
import dev.sprax.emakimono.data.model.UserProfile
import dev.sprax.emakimono.data.model.UserWorkType
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.ui.common.FeedPane
import dev.sprax.emakimono.ui.common.Messages
import dev.sprax.emakimono.ui.common.message
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

const val ILLUSTRATIONS_TAB = 0
const val MANGA_TAB = 1
const val SERIES_TAB = 2
const val LIKES_TAB = 3

data class ProfileHeaderUi(
    val known: Boolean,
    val name: String,
    val account: String,
    val avatarUrl: String,
    val followed: Boolean,
    val followPrivate: Boolean,
    val tabLabels: List<String>,
    val load: LoadState,
)

data class SeriesRowUi(val id: Long, val title: String, val coverUrl: String, val partCount: Int, val watched: Boolean?)

data class SeriesTabUi(val rows: List<SeriesRowUi>, val load: LoadState, val append: LoadState, val isEmpty: Boolean)

class ProfileViewModel(
    private val userId: Long,
    private val store: EntityStore,
    private val appApi: AppApi,
    userWorksFeed: (userId: Long, type: UserWorkType) -> Feed,
    bookmarksFeed: (userId: Long, private: Boolean) -> Feed,
    private val mutations: Mutations,
    private val messages: Messages,
    feeds: FeedRegistry,
    private val awaitGate: suspend () -> Unit = {},
) : ViewModel() {
    val illustrations = FeedPane(userWorksFeed(userId, UserWorkType.Illust), store, feeds, messages, viewModelScope)
    val manga = FeedPane(userWorksFeed(userId, UserWorkType.Manga), store, feeds, messages, viewModelScope)
    val likes = FeedPane(bookmarksFeed(userId, false), store, feeds, messages, viewModelScope)

    private val _selectedTab = MutableStateFlow(ILLUSTRATIONS_TAB)
    val selectedTab: StateFlow<Int> = _selectedTab

    private val profile = MutableStateFlow<UserProfile?>(null)
    private val headerLoad = MutableStateFlow<LoadState>(LoadState.Idle)
    private var headerJob: Job? = null

    val header: StateFlow<ProfileHeaderUi> =
        combine(store.users, store.privateFollows, profile, headerLoad) { users, privateFollows, profile, load ->
            toHeader(users[userId], userId in privateFollows, profile, load)
        }.stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            toHeader(store.users.value[userId], store.isPrivateFollow(userId), null, LoadState.Loading),
        )

    private val seriesIds = MutableStateFlow<List<Long>?>(null)
    private val seriesLoad = MutableStateFlow<LoadState>(LoadState.Idle)
    private val seriesAppend = MutableStateFlow<LoadState>(LoadState.Idle)
    private var seriesNextUrl: String? = null
    private var seriesJob: Job? = null

    val series: StateFlow<SeriesTabUi> = combine(seriesIds, store.series, seriesLoad, seriesAppend, ::toSeriesTab)
        .stateIn(viewModelScope, SharingStarted.Eagerly, toSeriesTab(null, emptyMap(), LoadState.Idle, LoadState.Idle))

    init {
        retryHeader()
        selectTab(ILLUSTRATIONS_TAB)
    }

    fun selectTab(index: Int) {
        _selectedTab.value = index
        when {
            index != SERIES_TAB -> pane(index).show()
            seriesJob == null -> loadSeries()
        }
    }

    fun pane(index: Int): FeedPane = when (index) {
        MANGA_TAB -> manga
        LIKES_TAB -> likes
        else -> illustrations
    }

    fun refresh(index: Int) {
        if (index == SERIES_TAB) loadSeries() else pane(index).refresh()
        if (headerLoad.value is LoadState.Failed) retryHeader()
    }

    fun toggleFollow() = mutations.toggleFollow(userId)

    fun followPublicly() = mutations.setFollowed(userId, followed = true, private = false)

    fun followPrivately() = mutations.setFollowed(userId, followed = true, private = true)

    fun unfollow() = mutations.setFollowed(userId, followed = false)

    fun toggleLike(workId: Long) = mutations.toggleLike(workId)

    fun toggleWatch(seriesId: Long) = mutations.toggleWatch(seriesId)

    private fun loadSeries() {
        if (seriesJob?.isActive == true) return
        seriesLoad.value = LoadState.Loading
        seriesJob = viewModelScope.launch {
            try {
                seriesIds.value = fetchSeries { appApi.userSeries(userId) }
                seriesAppend.value = LoadState.Idle
                seriesLoad.value = LoadState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = e.toApiError()
                seriesLoad.value = LoadState.Failed(error)
                if (!seriesIds.value.isNullOrEmpty()) messages.show(error.message())
            }
        }
    }

    fun loadMoreSeries() {
        val url = seriesNextUrl ?: return
        if (seriesJob?.isActive == true) return
        seriesAppend.value = LoadState.Loading
        seriesJob = viewModelScope.launch {
            try {
                seriesIds.value = (seriesIds.value.orEmpty() + fetchSeries { appApi.nextSeries(url) }).distinct()
                seriesAppend.value = LoadState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                seriesAppend.value = LoadState.Failed(e.toApiError())
            }
        }
    }

    private suspend fun fetchSeries(page: suspend () -> SeriesListResult): List<Long> {
        val result = waitingOutRateLimits(awaitGate, page)
        store.merge(emptyList(), result.users)
        store.mergeSeries(result.series)
        seriesNextUrl = result.nextUrl
        return result.series.map { it.id }
    }

    fun retryHeader() {
        if (headerJob?.isActive == true) return
        headerLoad.value = LoadState.Loading
        headerJob = viewModelScope.launch {
            try {
                val result = waitingOutRateLimits(awaitGate) { appApi.userDetail(userId) }
                store.merge(emptyList(), listOf(result.user))
                profile.value = result.profile
                headerLoad.value = LoadState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                headerLoad.value = LoadState.Failed(e.toApiError())
            }
        }
    }

    override fun onCleared() {
        illustrations.release()
        manga.release()
        likes.release()
    }
}

private fun toHeader(user: User?, followPrivate: Boolean, profile: UserProfile?, load: LoadState) = ProfileHeaderUi(
    known = user != null,
    name = user?.name.orEmpty(),
    account = user?.account.orEmpty(),
    avatarUrl = user?.avatarUrl.orEmpty(),
    followed = user?.isFollowed == true,
    followPrivate = followPrivate,
    tabLabels = listOf(
        withCount("Illustrations", profile?.illustCount),
        withCount("Manga", profile?.mangaCount),
        withCount("Series", profile?.seriesCount),
        "Likes",
    ),
    load = load,
)

private fun toSeriesTab(ids: List<Long>?, series: Map<Long, Series>, load: LoadState, append: LoadState): SeriesTabUi {
    val rows = ids.orEmpty().mapNotNull { id ->
        series[id]?.let { SeriesRowUi(it.id, it.title, it.coverUrl, it.workCount, it.watched) }
    }
    return SeriesTabUi(rows, load, append, isEmpty = ids != null && rows.isEmpty() && load == LoadState.Idle)
}

private fun withCount(word: String, count: Int?) =
    if (count == null) word else "$word ${String.format(Locale.ENGLISH, "%,d", count)}"
