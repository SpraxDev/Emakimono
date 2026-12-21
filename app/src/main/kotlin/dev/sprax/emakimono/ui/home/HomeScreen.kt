package dev.sprax.emakimono.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sprax.emakimono.data.model.RankingMode
import dev.sprax.emakimono.ui.Nav
import dev.sprax.emakimono.ui.common.ArtistList
import dev.sprax.emakimono.ui.common.ConsumeViewedWork
import dev.sprax.emakimono.ui.common.WordTabs
import dev.sprax.emakimono.ui.common.WorkGrid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

private val tabWords = listOf("For you", "Following", "Rankings", "Artists")
private val rankingWords = listOf("Daily", "Weekly", "Monthly")

private class HomeTabsContext(
    val viewModel: HomeViewModel,
    val nav: Nav,
    val savedStateHandle: SavedStateHandle,
    val scrollToTop: List<MutableSharedFlow<Unit>>,
    val openTab: (Int) -> Unit,
)

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    nav: Nav,
    savedStateHandle: SavedStateHandle,
    scrollToTop: Flow<Unit>,
    modifier: Modifier = Modifier,
) {
    val restoredTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    Scaffold(modifier = modifier) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            restoredTab?.let { HomeTabs(viewModel, nav, savedStateHandle, scrollToTop, initialTab = it) }
        }
    }
}

@Composable
private fun HomeTabs(
    viewModel: HomeViewModel,
    nav: Nav,
    savedStateHandle: SavedStateHandle,
    scrollToTop: Flow<Unit>,
    initialTab: Int,
) {
    val pagerState = rememberPagerState(initialPage = initialTab) { tabWords.size }
    val scope = rememberCoroutineScope()
    val tabScrollToTop = remember { List(tabWords.size) { MutableSharedFlow<Unit>(extraBufferCapacity = 1) } }
    LaunchedEffect(pagerState) { snapshotFlow { pagerState.settledPage }.collect(viewModel::selectTab) }
    LaunchedEffect(scrollToTop) { scrollToTop.collect { tabScrollToTop[pagerState.currentPage].tryEmit(Unit) } }
    val context = HomeTabsContext(viewModel, nav, savedStateHandle, tabScrollToTop) { index ->
        openTab(pagerState, scope, tabScrollToTop, index)
    }
    Box(Modifier.fillMaxWidth().height(60.dp), contentAlignment = Alignment.CenterStart) {
        WordTabs(tabWords, pagerState.currentPage, context.openTab)
    }
    HorizontalPager(pagerState, beyondViewportPageCount = 0) { page ->
        when (page) {
            FOR_YOU_TAB -> ForYouTab(context)
            FOLLOWING_TAB -> FollowingTab(context)
            RANKINGS_TAB -> RankingsTab(context)
            ARTISTS_TAB -> ArtistsTab(context)
        }
    }
}

private fun openTab(pagerState: PagerState, scope: CoroutineScope, scrollToTop: List<MutableSharedFlow<Unit>>, index: Int) {
    if (index == pagerState.currentPage) {
        scrollToTop[index].tryEmit(Unit)
    } else {
        scope.launch { pagerState.animateScrollToPage(index) }
    }
}

@Composable
private fun ForYouTab(context: HomeTabsContext) {
    val viewModel = context.viewModel
    val pane = viewModel.forYou
    val state by pane.state.collectAsStateWithLifecycle()
    val ranking by viewModel.ranking.collectAsStateWithLifecycle()
    WorkGrid(
        state = state,
        onRefresh = pane::refresh,
        onLoadMore = pane::loadMore,
        onOpen = { context.nav.openWork(pane.feedKey, it) },
        onToggleLike = viewModel::toggleLike,
        savedStateHandle = context.savedStateHandle,
        scrollToTop = context.scrollToTop[FOR_YOU_TAB],
        headerCount = if (ranking.isEmpty()) 0 else 1,
        header = if (ranking.isEmpty()) null else {
            {
                item(key = "rankings", span = StaggeredGridItemSpan.FullLine) {
                    RankingsRow(
                        works = ranking,
                        onSeeAll = { context.openTab(RANKINGS_TAB) },
                        onOpen = { context.nav.openWork(viewModel.openRanking(), it) },
                        onToggleLike = viewModel::toggleLike,
                    )
                }
            }
        },
    )
}

@Composable
private fun FollowingTab(context: HomeTabsContext) {
    val pane = context.viewModel.following
    val state by pane.state.collectAsStateWithLifecycle()
    WorkGrid(
        state = state,
        onRefresh = pane::refresh,
        onLoadMore = pane::loadMore,
        onOpen = { context.nav.openWork(pane.feedKey, it) },
        onToggleLike = context.viewModel::toggleLike,
        savedStateHandle = context.savedStateHandle,
        scrollToTop = context.scrollToTop[FOLLOWING_TAB],
    )
}

@Composable
private fun RankingsTab(context: HomeTabsContext) {
    val viewModel = context.viewModel
    val mode by viewModel.rankingMode.collectAsStateWithLifecycle()
    val grids = rememberSaveableStateHolder()
    val scrollToTop = context.scrollToTop[RANKINGS_TAB]
    Column(Modifier.fillMaxSize()) {
        WordTabs(rankingWords, mode.ordinal) { index ->
            val selected = RankingMode.entries[index]
            if (selected == mode) scrollToTop.tryEmit(Unit) else viewModel.setRankingMode(selected)
        }
        grids.SaveableStateProvider(mode.name) {
            val pane = viewModel.rankingPane(mode)
            val state by pane.state.collectAsStateWithLifecycle()
            WorkGrid(
                state = state,
                onRefresh = pane::refresh,
                onLoadMore = pane::loadMore,
                onOpen = { context.nav.openWork(pane.feedKey, it) },
                onToggleLike = viewModel::toggleLike,
                savedStateHandle = context.savedStateHandle,
                scrollToTop = scrollToTop,
            )
        }
    }
}

@Composable
private fun ArtistsTab(context: HomeTabsContext) {
    val pane = context.viewModel.artists
    val state by pane.state.collectAsStateWithLifecycle()
    ConsumeViewedWork(context.savedStateHandle)
    ArtistList(
        state = state,
        onRefresh = pane::refresh,
        onLoadMore = pane::loadMore,
        onOpenArtist = context.nav::openProfile,
        onToggleFollow = pane::toggleFollow,
        onOpenPreview = { userId, workId -> context.nav.openWork(pane.openPreview(userId), workId) },
        onToggleLike = pane::toggleLike,
        scrollToTop = context.scrollToTop[ARTISTS_TAB],
    )
}
