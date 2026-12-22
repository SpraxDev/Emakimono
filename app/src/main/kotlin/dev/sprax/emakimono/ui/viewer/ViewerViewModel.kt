package dev.sprax.emakimono.ui.viewer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sprax.emakimono.animation.ExportStep
import dev.sprax.emakimono.data.api.SeriesPlaceResult
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.FeedState
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.feed.waitingOutRateLimits
import dev.sprax.emakimono.data.model.Tag
import dev.sprax.emakimono.data.model.User
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.WorkType
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.download.JobState
import dev.sprax.emakimono.download.JobWithPages
import dev.sprax.emakimono.download.Progress
import dev.sprax.emakimono.ui.common.FixedFeedKeys
import dev.sprax.emakimono.ui.common.Messages
import dev.sprax.emakimono.ui.common.PreviewUi
import dev.sprax.emakimono.ui.common.TileUi
import dev.sprax.emakimono.ui.common.toPreview
import dev.sprax.emakimono.ui.common.toTile
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val LOAD_MORE_THRESHOLD = 5
private const val MAX_DETAILS = 10
private const val MORE_FROM_COUNT = 10
private const val SERIES_NEIGHBOURS = "series-neighbours"

data class ViewerUiState(
    val works: List<ViewerWork>,
    val startIndex: Int,
    val append: LoadState,
    val endReached: Boolean,
)

data class ViewerPage(
    val viewerUrl: String,
    val fallbackUrl: String,
    val originalUrl: String,
    val aspectRatio: Float,
)

data class ViewerWork(
    val id: Long,
    val title: String,
    val pages: List<ViewerPage>,
    val artistId: Long,
    val artistName: String,
    val artistAvatarUrl: String,
    val followed: Boolean,
    val followPrivate: Boolean,
    val liked: Boolean,
    val likePrivate: Boolean,
    val likeCount: Int,
    val tags: List<Tag>,
    val caption: String,
    val createDate: String,
    val type: WorkType,
    val seriesId: Long?,
    val seriesTitle: String?,
)

// The download button shows the outcome itself.
enum class DownloadFeedback { Button, Message }

class ViewerViewModel(
    private val feed: Feed?,
    private val startWorkId: Long,
    private val store: EntityStore,
    private val mutations: Mutations,
    private val messages: Messages,
    private val feeds: FeedRegistry,
    private val relatedFeed: (workId: Long) -> Feed,
    private val userWorksFeed: (userId: Long) -> Feed,
    private val seriesPlace: suspend (workId: Long) -> SeriesPlaceResult,
    private val enqueue: suspend (work: Work, artistName: String, pages: List<Int>, again: Boolean) -> Int,
    private val downloadJobs: StateFlow<List<JobWithPages>>,
    private val transfers: StateFlow<Map<String, Progress>>,
    private val savedPages: suspend (workId: Long) -> Map<Int, String>,
    private val awaitGate: suspend () -> Unit = {},
    private val cachedFile: suspend (url: String) -> File? = { null },
    private val headSize: suspend (url: String) -> Long? = { null },
    private val exports: StateFlow<Map<Long, ExportStep>> = MutableStateFlow(emptyMap()),
    private val loadMoreFrom: suspend (userId: Long, feed: Feed) -> Unit = { _, feed -> feed.refresh() },
) : ViewModel() {
    private val feedState: StateFlow<FeedState> =
        feed?.state ?: MutableStateFlow(FeedState(ids = listOf(startWorkId), endReached = true))

    val state: StateFlow<ViewerUiState> =
        combine(feedState, store.works, store.users, store.privateLikes, store.privateFollows, ::toUiState)
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                toUiState(feedState.value, store.works.value, store.users.value, store.privateLikes.value, store.privateFollows.value),
            )

    private val _currentWorkId = MutableStateFlow(startWorkId)
    val currentWorkId: StateFlow<Long> = _currentWorkId

    fun onWorkShown(index: Int) {
        val works = state.value.works
        _currentWorkId.value = works.getOrNull(index)?.id ?: return
        lookUpSavedAround(works, index)
        if (index >= works.size - LOAD_MORE_THRESHOLD && !feedState.value.stalled) loadMore()
    }

    private val saved = MutableStateFlow<Map<Long, Map<Int, String>>>(emptyMap())
    private val savedLookups = mutableMapOf<Long, Job>()
    private val downloadStates = mutableMapOf<Long, StateFlow<WorkDownload>>()
    private var doneJobIds = emptySet<Long>()

    init {
        viewModelScope.launch { downloadJobs.collect(::lookUpSavedOfFinishedJobs) }
    }

    fun downloadState(workId: Long): StateFlow<WorkDownload> = downloadStates.getOrPut(workId) {
        combine(store.works, downloadJobs, saved, transfers, exports) { works, jobs, saved, transfers, exports ->
            downloadOf(workId, works, jobs, saved, transfers, exports)
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(),
            downloadOf(workId, store.works.value, downloadJobs.value, saved.value, transfers.value, exports.value),
        )
    }

    fun refreshSaved(workId: Long) {
        savedLookups[workId]?.cancel()
        savedLookups[workId] = viewModelScope.launch { lookUpSaved(workId) }
    }

    fun download(workId: Long, pages: List<Int>?, again: Boolean, feedback: DownloadFeedback) {
        val work = store.works.value[workId] ?: return
        val requested = pages ?: work.pages.indices.toList()
        val artistName = store.users.value[work.userId]?.name.orEmpty()
        viewModelScope.launch {
            val queued = enqueue(work, artistName, requested, again)
            savedLookups.remove(workId)?.cancel()
            val files = lookUpSaved(workId)
            if (feedback == DownloadFeedback.Message) messages.show(
                when {
                    queued > 0 -> "Added to downloads"
                    requested.all { it in files } -> "Already saved"
                    else -> "Already in downloads"
                },
            )
        }
    }

    private fun lookUpSavedAround(works: List<ViewerWork>, index: Int) {
        val near = (index - 1..index + 1).mapNotNull { works.getOrNull(it)?.id }
        saved.update { it.filterKeys { id -> id in near } }
        savedLookups.keys.filter { it !in near }.forEach { savedLookups.remove(it)?.cancel() }
        downloadStates.keys.retainAll(near.toSet())
        refreshSaved(works[index].id)
        near.filter { it !in saved.value && savedLookups[it]?.isActive != true }.forEach(::refreshSaved)
    }

    private suspend fun lookUpSaved(workId: Long): Map<Int, String> {
        val files = try {
            savedPages(workId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return saved.value[workId].orEmpty()
        }
        saved.update { it + (workId to files) }
        return files
    }

    private fun lookUpSavedOfFinishedJobs(jobs: List<JobWithPages>) {
        val done = jobs.filter { it.job.state == JobState.Done }
        val newlyDone = done.filter { it.job.id !in doneJobIds }
        doneJobIds = done.map { it.job.id }.toSet()
        newlyDone.map { it.job.workId }.distinct().filter { it in saved.value || it in savedLookups }.forEach(::refreshSaved)
    }

    private val _sizes = MutableStateFlow<Map<String, Long>>(emptyMap())
    val sizes: StateFlow<Map<String, Long>> = _sizes
    private val sizesRequested = mutableSetOf<String>()

    fun requestSizes(urls: List<String>) {
        urls.filter { sizesRequested.add(it) }.forEach { url ->
            viewModelScope.launch { sizeOf(url)?.let { size -> _sizes.update { it + (url to size) } } }
        }
    }

    suspend fun sizeOf(url: String): Long? = cachedFile(url)?.length()?.takeIf { it > 0 } ?: headSize(url)

    fun loadMore() {
        val feed = feed ?: return
        viewModelScope.launch { feed.loadMore() }
    }

    private val _details = MutableStateFlow<Map<Long, WorkDetails>>(emptyMap())
    val details: StateFlow<Map<Long, WorkDetails>> = _details

    private val detailsByRecency = LinkedHashSet<Long>()
    private val openedFeedKeys = mutableSetOf<String>()

    fun requestDetails(workId: Long) {
        if (workId in _details.value) {
            detailsByRecency.remove(workId)
            detailsByRecency.add(workId)
            return
        }
        val work = store.works.value[workId] ?: return
        val moreFromFeed = userWorksFeed(work.userId)
        val details = WorkDetails(
            workId = workId,
            moreFromFeed = moreFromFeed,
            loadMoreFrom = { loadMoreFrom(work.userId, moreFromFeed) },
            relatedFeed = relatedFeed(workId),
            fetchSeriesPlace = work.seriesId?.let { { waitingOutRateLimits(awaitGate) { seriesPlace(workId) } } },
            feeds = feeds,
            store = store,
            scope = CoroutineScope(viewModelScope.coroutineContext + Job(viewModelScope.coroutineContext[Job])),
        )
        _details.value += workId to details
        detailsByRecency.add(workId)
        details.refreshMoreFrom()
        details.refreshRelated()
        details.loadSeriesPlace()
        evictOldDetails()
    }

    fun markOpened(feedKey: String) {
        openedFeedKeys += feedKey
    }

    fun toggleLike(workId: Long) = mutations.toggleLike(workId)

    fun likePublicly(workId: Long) = mutations.setLiked(workId, liked = true, private = false)

    fun likePrivately(workId: Long) = mutations.setLiked(workId, liked = true, private = true)

    fun removeLike(workId: Long) = mutations.setLiked(workId, liked = false)

    fun toggleFollow(artistId: Long) = mutations.toggleFollow(artistId)

    fun followPublicly(artistId: Long) = mutations.setFollowed(artistId, followed = true, private = false)

    fun followPrivately(artistId: Long) = mutations.setFollowed(artistId, followed = true, private = true)

    fun unfollow(artistId: Long) = mutations.setFollowed(artistId, followed = false)

    fun showMessage(text: String) = messages.show(text)

    override fun onCleared() = _details.value.values.forEach { it.release() }

    private fun evictOldDetails() {
        val excess = detailsByRecency.size - MAX_DETAILS
        if (excess <= 0) return
        val evicted = detailsByRecency
            .map { _details.value.getValue(it) }
            .filter { details -> details.feedKeys().none { it in openedFeedKeys } }
            .take(excess)
        evicted.forEach { it.release() }
        detailsByRecency.removeAll(evicted.map { it.workId }.toSet())
        _details.value -= evicted.map { it.workId }.toSet()
    }

    private fun toUiState(
        feed: FeedState,
        works: Map<Long, Work>,
        users: Map<Long, User>,
        privateLikes: Set<Long>,
        privateFollows: Set<Long>,
    ): ViewerUiState {
        val shown = feed.ids.mapNotNull { id -> works[id]?.let { it.toViewerWork(users[it.userId], privateLikes, privateFollows) } }
        return ViewerUiState(
            works = shown,
            startIndex = shown.indexOfFirst { it.id == startWorkId }.coerceAtLeast(0),
            append = feed.append,
            endReached = feed.endReached,
        )
    }
}

fun artworkUrl(workId: Long) = "https://www.pixiv.net/artworks/$workId"

private fun downloadOf(
    workId: Long,
    works: Map<Long, Work>,
    jobs: List<JobWithPages>,
    saved: Map<Long, Map<Int, String>>,
    transfers: Map<String, Progress>,
    exports: Map<Long, ExportStep>,
): WorkDownload {
    val work = works[workId] ?: return WorkDownload.None
    return workDownload(work.pages.size, jobs.filter { it.job.workId == workId }, saved[workId].orEmpty(), transfers, exports)
}

private fun Work.toViewerWork(artist: User?, privateLikes: Set<Long>, privateFollows: Set<Long>): ViewerWork {
    val ratio = if (width <= 0 || height <= 0) 1f else width.toFloat() / height
    return ViewerWork(
        id = id,
        title = title,
        pages = pages.map { ViewerPage(it.viewerUrl, it.largeUrl, it.originalUrl, ratio) },
        artistId = userId,
        artistName = artist?.name.orEmpty(),
        artistAvatarUrl = artist?.avatarUrl.orEmpty(),
        followed = artist?.isFollowed == true,
        followPrivate = userId in privateFollows,
        liked = isBookmarked,
        likePrivate = id in privateLikes,
        likeCount = totalBookmarks,
        tags = tags,
        caption = caption,
        createDate = createDate,
        type = type,
        seriesId = seriesId,
        seriesTitle = seriesTitle,
    )
}

data class WorkDetailsUi(
    val moreFromFeedKey: String,
    val moreFrom: List<PreviewUi>,
    val moreFromLoad: LoadState,
    val relatedFeedKey: String,
    val related: List<TileUi>,
    val relatedLoad: LoadState,
    val relatedAppend: LoadState,
    val relatedStalled: Boolean,
    val series: SeriesPlaceUi?,
)

data class SeriesPlaceUi(val part: Int, val previousId: Long?, val nextId: Long?, val feedKey: String)

class WorkDetails(
    val workId: Long,
    private val moreFromFeed: Feed,
    private val loadMoreFrom: suspend () -> Unit,
    private val relatedFeed: Feed,
    private val fetchSeriesPlace: (suspend () -> SeriesPlaceResult)?,
    private val feeds: FeedRegistry,
    private val store: EntityStore,
    private val scope: CoroutineScope,
) {
    val moreFromKey = feeds.register(moreFromFeed)
    val relatedKey = feeds.register(relatedFeed)

    private val seriesKeys = FixedFeedKeys(store, feeds)
    private val seriesPlace = MutableStateFlow<SeriesPlaceUi?>(null)

    val state: StateFlow<WorkDetailsUi> =
        combine(moreFromFeed.state, relatedFeed.state, store.works, seriesPlace, ::toUi).stateIn(
            scope,
            SharingStarted.Eagerly,
            toUi(moreFromFeed.state.value, relatedFeed.state.value, store.works.value, seriesPlace.value),
        )

    fun feedKeys(): List<String> = listOfNotNull(moreFromKey, relatedKey, seriesPlace.value?.feedKey)

    fun refreshMoreFrom() {
        scope.launch { loadMoreFrom() }
    }

    fun refreshRelated() {
        scope.launch { relatedFeed.refresh() }
    }

    fun loadMoreRelated() {
        scope.launch { relatedFeed.loadMore() }
    }

    fun loadSeriesPlace() {
        val load = fetchSeriesPlace ?: return
        scope.launch {
            try {
                showSeriesPlace(load())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Without its place the series row shows only the title the work carries.
            }
        }
    }

    fun release() {
        scope.cancel()
        feeds.release(moreFromKey)
        feeds.release(relatedKey)
        seriesKeys.releaseAll()
    }

    private fun showSeriesPlace(result: SeriesPlaceResult) {
        store.merge(result.works, result.users)
        store.mergeSeries(listOf(result.place.series))
        val place = result.place
        val ids = listOfNotNull(place.previousId, workId, place.nextId)
        seriesPlace.value = SeriesPlaceUi(place.part, place.previousId, place.nextId, seriesKeys.keyFor(SERIES_NEIGHBOURS, ids))
    }

    private fun toUi(moreFrom: FeedState, related: FeedState, works: Map<Long, Work>, series: SeriesPlaceUi?) = WorkDetailsUi(
        moreFromFeedKey = moreFromKey,
        moreFrom = moreFrom.ids
            .mapNotNull { works[it]?.toPreview() }
            .take(MORE_FROM_COUNT),
        moreFromLoad = moreFrom.refresh,
        relatedFeedKey = relatedKey,
        related = related.ids.mapNotNull { works[it]?.toTile()?.copy(aspectRatio = 1f) },
        relatedLoad = related.refresh,
        relatedAppend = related.append,
        relatedStalled = related.stalled,
        series = series,
    )
}
