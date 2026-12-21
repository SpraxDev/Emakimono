package dev.sprax.emakimono.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

private const val LOAD_MORE_THRESHOLD = 6
private const val GRID_COLUMNS = 2

const val VIEWED_WORK_ID = "viewedWorkId"

private class GridActions(
    val onRefresh: () -> Unit,
    val onLoadMore: () -> Unit,
    val onOpen: (Long) -> Unit,
    val onToggleLike: (Long) -> Unit,
)

@Composable
fun WorkGrid(
    state: GridUiState,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (workId: Long) -> Unit,
    onToggleLike: (workId: Long) -> Unit,
    savedStateHandle: SavedStateHandle,
    modifier: Modifier = Modifier,
    scrollToTop: Flow<Unit> = emptyFlow(),
    emptyText: String = "Nothing here yet",
    headerCount: Int = 0,
    header: (LazyStaggeredGridScope.() -> Unit)? = null,
) {
    val actions = GridActions(onRefresh, onLoadMore, onOpen, onToggleLike)
    Box(modifier.fillMaxSize()) {
        if (state.tiles.isNotEmpty() || header != null) {
            FeedGrid(state, actions, savedStateHandle, scrollToTop, emptyText, headerCount, header)
        } else {
            ConsumeViewedWork(savedStateHandle)
            GridPlaceholder(state, emptyText, onRefresh)
        }
    }
}

@Composable
private fun GridPlaceholder(state: GridUiState, emptyText: String, onRefresh: () -> Unit) {
    val refresh = state.refresh
    when {
        state.isEmpty -> CenteredMessage(emptyText, "Refresh", onRefresh)
        refresh is LoadState.Failed -> CenteredMessage(refresh.error.message(), "Try again", onRefresh)
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}

@Composable
fun ConsumeViewedWork(savedStateHandle: SavedStateHandle) {
    val viewed by savedStateHandle.getStateFlow<Long?>(VIEWED_WORK_ID, null).collectAsStateWithLifecycle()
    LaunchedEffect(viewed) {
        if (viewed != null) savedStateHandle[VIEWED_WORK_ID] = null
    }
}

@Composable
internal fun CenteredMessage(text: String, action: String, onAction: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = EmakimonoColors.Paper)
        TextButton(onClick = onAction) { Text(action) }
    }
}

private fun LazyStaggeredGridScope.statusBelowHeader(state: GridUiState, emptyText: String, onRefresh: () -> Unit) {
    val refresh = state.refresh
    item(span = StaggeredGridItemSpan.FullLine) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when {
                state.isEmpty -> {
                    Text(emptyText, color = EmakimonoColors.Paper)
                    TextButton(onClick = onRefresh) { Text("Refresh") }
                }
                refresh is LoadState.Failed -> {
                    Text(refresh.error.message(), color = EmakimonoColors.Paper)
                    TextButton(onClick = onRefresh) { Text("Try again") }
                }
                else -> CircularProgressIndicator()
            }
        }
    }
}

@Composable
private fun FeedGrid(
    state: GridUiState,
    actions: GridActions,
    savedStateHandle: SavedStateHandle,
    scrollToTop: Flow<Unit>,
    emptyText: String,
    headerCount: Int,
    header: (LazyStaggeredGridScope.() -> Unit)?,
) {
    val gridState = rememberLazyStaggeredGridState()
    LoadMoreNearEnd(state.tiles.size, state.append, state.stalled, gridState::isNearEnd, actions.onLoadMore)
    ScrollToViewedWork(gridState, state, headerCount, savedStateHandle)
    PreloadAhead(state.tiles, GRID_COLUMNS, { gridState.lastVisibleIndex()?.minus(headerCount) }) { listOf(it.imageUrl) }
    LaunchedEffect(gridState, scrollToTop) { scrollToTop.collect { gridState.animateScrollToItem(0) } }
    PullToRefreshBox(
        isRefreshing = state.refresh == LoadState.Loading && state.tiles.isNotEmpty(),
        onRefresh = actions.onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(GRID_COLUMNS),
            state = gridState,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalItemSpacing = 3.dp,
            modifier = Modifier.fillMaxSize(),
        ) {
            header?.invoke(this)
            if (state.tiles.isEmpty()) statusBelowHeader(state, emptyText, actions.onRefresh)
            items(state.tiles, key = { it.id }) { tile ->
                WorkTile(tile, onOpen = { actions.onOpen(tile.id) }, onToggleLike = { actions.onToggleLike(tile.id) })
            }
            appendFooter(state, actions.onLoadMore)
        }
        if (state.hasNewerHint) NewerHint(Modifier.align(Alignment.TopCenter))
    }
}

private fun LazyStaggeredGridScope.appendFooter(state: GridUiState, onLoadMore: () -> Unit) {
    if (!showsAppendFooter(state.append, state.stalled)) return
    item(span = StaggeredGridItemSpan.FullLine) { AppendFooter(state.append, onLoadMore) }
}

@Composable
private fun ScrollToViewedWork(
    gridState: LazyStaggeredGridState,
    state: GridUiState,
    headerCount: Int,
    savedStateHandle: SavedStateHandle,
) {
    val viewed by savedStateHandle.getStateFlow<Long?>(VIEWED_WORK_ID, null).collectAsStateWithLifecycle()
    val current by rememberUpdatedState(state)
    LaunchedEffect(viewed) {
        val id = viewed ?: return@LaunchedEffect
        val index = current.tiles.indexOfFirst { it.id == id }
        if (index >= 0 && gridState.layoutInfo.visibleItemsInfo.none { it.key == id }) {
            gridState.scrollToItem(index + headerCount)
        }
        savedStateHandle[VIEWED_WORK_ID] = null
    }
}

private fun LazyStaggeredGridState.lastVisibleIndex(): Int? = layoutInfo.visibleItemsInfo.maxOfOrNull { it.index }

private fun LazyStaggeredGridState.isNearEnd(): Boolean =
    reachesLoadMoreThreshold(lastVisibleIndex(), layoutInfo.totalItemsCount, LOAD_MORE_THRESHOLD)

@Composable
private fun NewerHint(modifier: Modifier) {
    Text(
        text = "New works, pull to refresh",
        color = EmakimonoColors.Paper,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .padding(top = 12.dp)
            .background(EmakimonoColors.Bar, CircleShape)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    )
}
