package dev.sprax.emakimono.ui.viewer

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.imageLoader
import coil3.request.ImageRequest
import dev.sprax.emakimono.animation.Animations
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.model.Tag
import dev.sprax.emakimono.data.model.WorkType
import dev.sprax.emakimono.data.settings.LocalSettings
import dev.sprax.emakimono.data.settings.Preload
import dev.sprax.emakimono.ui.common.FollowMenu
import dev.sprax.emakimono.ui.common.LocalPreloadAllowed
import dev.sprax.emakimono.ui.common.LoadMoreNearEnd
import dev.sprax.emakimono.ui.common.reachesLoadMoreThreshold
import dev.sprax.emakimono.ui.common.lastVisibleIndex
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val PREFETCH_WORKS = 2
private const val RELATED_LOAD_MORE_THRESHOLD = 3

@Composable
fun ViewerScreen(
    viewModel: ViewerViewModel,
    onBack: () -> Unit,
    onOpenWork: (feedKey: String, workId: Long) -> Unit,
    onOpenArtist: (userId: Long) -> Unit,
    onOpenSeries: (seriesId: Long) -> Unit,
    onOpenTag: (Tag) -> Unit,
    onOpenDownloads: () -> Unit,
    settings: LocalSettings,
    sharer: Sharer,
    animations: Animations,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val details by viewModel.details.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(initialPage = state.startIndex) {
        state.works.size + if (state.endReached) 0 else 1
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sizes by viewModel.sizes.collectAsStateWithLifecycle()
    var sharing by remember { mutableStateOf<Job?>(null) }
    val share = { work: ViewerWork, page: Int, kind: ShareKind ->
        if (sharing?.isActive != true) {
            sharing = scope.launch {
                when (kind) {
                    ShareKind.Link -> shareLink(context, artworkUrl(work.id))
                    ShareKind.Image -> sharer.shareImage(context, work, page)
                    ShareKind.Original -> sharer.shareOriginal(context, work, page)
                    ShareKind.Video -> sharer.shareVideo(context, work)
                }
            }
        }
    }
    val browse = { url: String -> openInBrowser(context, url) { viewModel.showMessage("No app can open this link") } }
    val shownPages = remember { mutableStateMapOf<Long, Int>() }
    val askNotifications = rememberAskNotificationsOnce(settings)
    val download = { work: ViewerWork, pages: List<Int>?, feedback: DownloadFeedback ->
        askNotifications()
        viewModel.download(work.id, pages, again = false, feedback)
    }
    val actionsOf = { work: ViewerWork, page: Int -> workActions(viewModel, work, page, sizes, share, browse, onOpenArtist, download) }
    val downloadActionsOf = { work: ViewerWork ->
        DownloadActions(
            shownPage = { shownPages[work.id] ?: 0 },
            onDownload = { pages -> download(work, pages, DownloadFeedback.Button) },
            onDownloadAgain = {
                askNotifications()
                viewModel.download(work.id, null, again = true, DownloadFeedback.Button)
            },
            onShowInDownloads = onOpenDownloads,
            onOpenSaved = { uri -> openSavedFile(context, uri) { viewModel.showMessage("No app can open this file") } },
            onCheckSaved = { viewModel.refreshSaved(work.id) },
        )
    }
    TrackShownWork(pagerState, state.works, viewModel)
    RefreshSavedOnResume(viewModel)
    Column(modifier.fillMaxSize().background(EmakimonoColors.Wall)) {
        val current = state.works.getOrNull(pagerState.currentPage)
        ViewerTopBar(
            actions = current?.let { actionsOf(it, shownPages[it.id] ?: 0) },
            onBack = onBack,
        ) { titleModifier ->
            SwipedAlong(pagerState, titleModifier) { index ->
                state.works.getOrNull(index)?.let { ViewerTitle(it.title, it.pageLabel(shownPages[it.id] ?: 0)) }
            }
        }
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 0,
            // The append page has no stable key, so the pager stays at its index when works arrive.
            key = { index -> state.works.getOrNull(index)?.id ?: "append-$index" },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { index ->
            val work = state.works.getOrNull(index)
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (work == null) {
                        AppendPage(state.append, viewModel::loadMore)
                    } else {
                        val holder = details[work.id]
                        val detailsUi = holder?.state?.collectAsStateWithLifecycle()?.value
                        WorkView(
                            work = work,
                            details = detailsUi,
                            actions = detailsActions(viewModel, work, holder, onOpenWork, onOpenArtist, onOpenSeries, onOpenTag),
                            pages = PageCallbacks(
                                menu = { page -> actionsOf(work, page) },
                                onOriginalFailed = { viewModel.showMessage("Couldn't load the original") },
                            ),
                            isSettled = index == pagerState.settledPage,
                            animations = animations,
                            onPageShown = { shownPages[work.id] = it },
                        )
                    }
                }
                WorkBottomBar(viewModel, work, actionsOf, downloadActionsOf)
            }
        }
    }
}

@Composable
private fun WorkBottomBar(
    viewModel: ViewerViewModel,
    work: ViewerWork?,
    actionsOf: (ViewerWork, page: Int) -> WorkActions,
    downloadActionsOf: (ViewerWork) -> DownloadActions,
) {
    if (work == null) {
        ViewerBottomBar(null, null, WorkDownload.None, null)
        return
    }
    val download by remember(viewModel, work.id) { viewModel.downloadState(work.id) }.collectAsStateWithLifecycle()
    ViewerBottomBar(work, actionsOf(work, 0), download, downloadActionsOf(work))
}

// Shows what belongs to each work at the place the pager has swiped it to.
@Composable
private fun SwipedAlong(pagerState: PagerState, modifier: Modifier, content: @Composable (index: Int) -> Unit) {
    Box(modifier.clipToBounds()) {
        val current = pagerState.currentPage
        for (index in current - 1..current + 1) {
            key(index) {
                Box(
                    Modifier.fillMaxWidth().graphicsLayer {
                        translationX = (index - pagerState.currentPage - pagerState.currentPageOffsetFraction) * size.width
                    },
                ) { content(index) }
            }
        }
    }
}

private fun ViewerWork.pageLabel(shown: Int): String? {
    if (pages.size <= 1) return null
    return "Image ${shown + 1} of ${pages.size}"
}

enum class ShareKind { Link, Image, Original, Video }

internal fun workActions(
    viewModel: ViewerViewModel,
    work: ViewerWork,
    page: Int,
    sizes: Map<String, Long>,
    share: (ViewerWork, page: Int, ShareKind) -> Unit,
    openInBrowser: (url: String) -> Unit,
    onOpenArtist: (userId: Long) -> Unit,
    download: (ViewerWork, pages: List<Int>?, DownloadFeedback) -> Unit,
): WorkActions {
    val animated = work.type == WorkType.Ugoira
    return WorkActions(
        onShareLink = { share(work, page, ShareKind.Link) },
        onShareImage = if (animated) null else ({ share(work, page, ShareKind.Image) }),
        onShareOriginal = if (animated) null else ({ share(work, page, ShareKind.Original) }),
        onShareVideo = if (animated) ({ share(work, page, ShareKind.Video) }) else null,
        imageSize = work.pages.getOrNull(page)?.viewerUrl?.let(sizes::get),
        originalSize = work.pages.getOrNull(page)?.originalUrl?.let(sizes::get),
        onMenuOpened = {
            val shown = work.pages.getOrNull(page)
            if (!animated && shown != null) viewModel.requestSizes(listOf(shown.viewerUrl, shown.originalUrl))
        },
        downloadPageLabel = when {
            animated -> "Download animation"
            work.pages.size > 1 -> "Download this image"
            else -> "Download image"
        },
        onDownloadPage = { download(work, listOf(page), DownloadFeedback.Message) },
        onDownloadAll = if (work.pages.size <= 1) null else ({ download(work, null, DownloadFeedback.Message) }),
        onOpenInBrowser = { openInBrowser(artworkUrl(work.id)) },
        onToggleLike = { viewModel.toggleLike(work.id) },
        onLikePublicly = { viewModel.likePublicly(work.id) },
        onLikePrivately = { viewModel.likePrivately(work.id) },
        onRemoveLike = { viewModel.removeLike(work.id) },
        onToggleFollow = { viewModel.toggleFollow(work.artistId) },
        followMenu = FollowMenu(
            onFollowPublicly = { viewModel.followPublicly(work.artistId) },
            onFollowPrivately = { viewModel.followPrivately(work.artistId) },
            onUnfollow = { viewModel.unfollow(work.artistId) },
        ),
        onOpenArtist = { onOpenArtist(work.artistId) },
    )
}

// The first resume comes with opening the viewer, which already looks up the shown work.
@Composable
private fun RefreshSavedOnResume(viewModel: ViewerViewModel) {
    var resumedBefore by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (resumedBefore) viewModel.refreshSaved(viewModel.currentWorkId.value)
        resumedBefore = true
    }
}

@Composable
private fun TrackShownWork(
    pagerState: PagerState,
    works: List<ViewerWork>,
    viewModel: ViewerViewModel,
) {
    val context = LocalContext.current
    val preloadAllowed = LocalPreloadAllowed.current
    val currentWorks by rememberUpdatedState(works)
    LaunchedEffect(viewModel) {
        snapshotFlow { pagerState.settledPage.let { it to currentWorks.getOrNull(it)?.id } }.collect { (page, id) ->
            if (id == null) return@collect
            viewModel.onWorkShown(page)
            if (preloadAllowed()) {
                prefetchFirstPages(context, currentWorks.drop(page + 1).take(PREFETCH_WORKS))
            }
        }
    }
}

fun shouldPreload(setting: Preload, unmetered: Boolean, gateOpen: Boolean): Boolean = gateOpen && when (setting) {
    Preload.Always -> true
    Preload.WifiOnly -> unmetered
    Preload.Never -> false
}

private fun prefetchFirstPages(context: Context, works: List<ViewerWork>) {
    works.mapNotNull { it.pages.firstOrNull()?.viewerUrl }.forEach { url ->
        context.imageLoader.enqueue(ImageRequest.Builder(context).data(url).build())
    }
}

private fun detailsActions(
    viewModel: ViewerViewModel,
    work: ViewerWork,
    holder: WorkDetails?,
    onOpenWork: (feedKey: String, workId: Long) -> Unit,
    onOpenArtist: (userId: Long) -> Unit,
    onOpenSeries: (seriesId: Long) -> Unit,
    onOpenTag: (Tag) -> Unit,
) = DetailsActions(
    onRequest = { viewModel.requestDetails(work.id) },
    onRetryMoreFrom = { holder?.refreshMoreFrom() },
    onRetryRelated = { holder?.refreshRelated() },
    onLoadMoreRelated = { holder?.loadMoreRelated() },
    onOpen = { feedKey, id ->
        viewModel.markOpened(feedKey)
        onOpenWork(feedKey, id)
    },
    onToggleLike = viewModel::toggleLike,
    onOpenArtist = { onOpenArtist(work.artistId) },
    onOpenSeries = { work.seriesId?.let(onOpenSeries) },
    onOpenTag = onOpenTag,
)

@Composable
private fun WorkView(
    work: ViewerWork,
    details: WorkDetailsUi?,
    actions: DetailsActions,
    pages: PageCallbacks,
    isSettled: Boolean,
    animations: Animations,
    onPageShown: (Int) -> Unit,
) {
    val listState = rememberLazyListState()
    val playback = if (work.type == WorkType.Ugoira) playback(animations, work.id, listState, isSettled) else null
    val scope = rememberCoroutineScope()
    val measuredRatios = remember(work.id) { mutableStateMapOf<Int, Float>() }
    val pageCount = work.pages.size
    val currentPage by remember(listState, pageCount) { derivedStateOf { listState.mostVisiblePage(pageCount) } }
    val reportPage by rememberUpdatedState(onPageShown)
    LaunchedEffect(listState, pageCount) {
        snapshotFlow { currentPage }.collect { reportPage(it) }
    }
    RequestDetailsWhenNear(listState, pageCount, isSettled, actions.onRequest)
    LoadMoreRelatedNearEnd(listState, details, actions.onLoadMoreRelated)
    PreloadRelated(listState, details?.related.orEmpty())
    val showDetails: () -> Unit = {
        actions.onRequest()
        scope.launch { listState.animateScrollToItem(work.pageItemCount + 1) }
    }
    val tagLineSticks by remember(listState, work.pageItemCount) {
        derivedStateOf { listState.tagLineSticks(work.pageItemCount) }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            workPages(work, pages, measuredRatios, playback, isSettled) { listState.dispatchRawDelta(-it) }
            tagRow(work.tags, covered = { tagLineSticks }, onClick = showDetails)
            workDetails(work, details, actions)
        }
        if (tagLineSticks) FixedTagLine(work.tags, showDetails, Modifier.align(Alignment.BottomCenter))
    }
}

private fun LazyListState.tagLineSticks(tagRowIndex: Int): Boolean {
    val info = layoutInfo
    val row = info.visibleItemsInfo.firstOrNull { it.index == tagRowIndex }
    return tagLineSticks(
        tagRowIndex = tagRowIndex,
        lastVisibleIndex = info.visibleItemsInfo.lastOrNull()?.index ?: -1,
        tagRowBottom = row?.let { it.offset + it.size },
        viewportEnd = info.viewportEndOffset,
    )
}

@Composable
private fun playback(animations: Animations, workId: Long, listState: LazyListState, isSettled: Boolean): Playback {
    var state by remember(workId) { mutableStateOf<AnimationState?>(null) }
    var attempt by remember(workId) { mutableIntStateOf(0) }
    val pageVisible by remember(listState) { derivedStateOf { listState.layoutInfo.visibleItemsInfo.any { it.index == 0 } } }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val playing = isSettled && pageVisible && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    return Playback(animations, workId, playing, attempt, state, { state = it }) {
        state = if (playing) AnimationState.Loading(null) else null
        attempt++
    }
}

@Composable
private fun RequestDetailsWhenNear(listState: LazyListState, pageCount: Int, isSettled: Boolean, onRequest: () -> Unit) {
    val request by rememberUpdatedState(onRequest)
    LaunchedEffect(listState, pageCount, isSettled) {
        snapshotFlow { listState.detailsNear(pageCount, isSettled) }.first { it }
        request()
    }
}

private fun LazyListState.detailsNear(pageCount: Int, isSettled: Boolean): Boolean {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return false
    val visiblePages = info.visibleItemsInfo.filter { it.index < pageCount }
    return shouldRequestDetails(
        scrolled = canScrollBackward,
        endVisible = isSettled && info.visibleItemsInfo.any { it.key == DETAILS_PENDING },
        lastVisibleIndex = last.index,
        lastVisibleBottom = last.offset + last.size - info.viewportStartOffset,
        viewportHeight = info.viewportEndOffset - info.viewportStartOffset,
        pageCount = pageCount,
        averagePageHeight = visiblePages.sumOf { it.size } / visiblePages.size.coerceAtLeast(1),
    )
}

@Composable
private fun LoadMoreRelatedNearEnd(listState: LazyListState, details: WorkDetailsUi?, onLoadMore: () -> Unit) {
    LoadMoreNearEnd(
        itemCount = details?.related.orEmpty().size,
        append = details?.relatedAppend ?: LoadState.Idle,
        stalled = details?.relatedStalled == true,
        isNearEnd = {
            reachesLoadMoreThreshold(listState.lastVisibleIndex(), listState.layoutInfo.totalItemsCount, RELATED_LOAD_MORE_THRESHOLD)
        },
        onLoadMore = onLoadMore,
    )
}

private fun LazyListState.mostVisiblePage(pageCount: Int): Int {
    val info = layoutInfo
    return info.visibleItemsInfo
        .filter { it.index < pageCount }
        .maxByOrNull { it.visibleFraction(info) }
        ?.index
        ?: (pageCount - 1)
}

private fun LazyListItemInfo.visibleFraction(info: LazyListLayoutInfo): Float {
    val visible = minOf(offset + size, info.viewportEndOffset) - maxOf(offset, info.viewportStartOffset)
    return if (size > 0) visible.toFloat() / size else 0f
}

@Composable
private fun AppendPage(append: LoadState, onLoadMore: () -> Unit) {
    LaunchedEffect(Unit) { onLoadMore() }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (append) {
            LoadState.Loading -> CircularProgressIndicator()
            is LoadState.Failed -> {
                Text("Couldn't load more", color = EmakimonoColors.Paper)
                TextButton(onClick = onLoadMore) { Text("Try again") }
            }
            LoadState.Idle -> TextButton(onClick = onLoadMore) { Text("Load more") }
        }
    }
}
