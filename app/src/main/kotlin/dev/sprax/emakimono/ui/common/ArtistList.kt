package dev.sprax.emakimono.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

private const val ARTIST_LOAD_MORE_THRESHOLD = 3
private const val PREVIEWS_PER_ARTIST = 3

private class ArtistActions(
    val onRefresh: () -> Unit,
    val onLoadMore: () -> Unit,
    val onOpenArtist: (Long) -> Unit,
    val onToggleFollow: (Long) -> Unit,
    val onOpenPreview: (Long, Long) -> Unit,
    val onToggleLike: (Long) -> Unit,
)

@Composable
fun ArtistList(
    state: ArtistListUiState,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenArtist: (userId: Long) -> Unit,
    onToggleFollow: (userId: Long) -> Unit,
    onOpenPreview: (userId: Long, workId: Long) -> Unit,
    onToggleLike: (workId: Long) -> Unit,
    modifier: Modifier = Modifier,
    scrollToTop: Flow<Unit> = emptyFlow(),
    emptyText: String = "Nothing here yet",
) {
    val actions = ArtistActions(onRefresh, onLoadMore, onOpenArtist, onToggleFollow, onOpenPreview, onToggleLike)
    val refresh = state.refresh
    Box(modifier.fillMaxSize()) {
        when {
            state.rows.isNotEmpty() -> ArtistRows(state, actions, scrollToTop)
            state.isEmpty -> CenteredMessage(emptyText, "Refresh", onRefresh)
            refresh is LoadState.Failed -> CenteredMessage(refresh.error.message(), "Try again", onRefresh)
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
}

@Composable
private fun ArtistRows(state: ArtistListUiState, actions: ArtistActions, scrollToTop: Flow<Unit>) {
    val listState = rememberLazyListState()
    LoadMoreNearEnd(state.rows.size, state.append, state.stalled, listState::isNearEnd, actions.onLoadMore)
    PreloadAhead(state.rows, columns = 1, listState::lastVisibleIndex) { row -> listOf(row.avatarUrl) + row.previews.map { it.imageUrl } }
    LaunchedEffect(listState, scrollToTop) { scrollToTop.collect { listState.animateScrollToItem(0) } }
    PullToRefreshBox(
        isRefreshing = state.refresh == LoadState.Loading,
        onRefresh = actions.onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(state.rows, key = { it.id }) { row -> ArtistEntry(row, actions) }
            artistAppendFooter(state, actions.onLoadMore)
        }
    }
}

@Composable
private fun ArtistEntry(row: ArtistRowUi, actions: ArtistActions) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clickable { actions.onOpenArtist(row.id) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ListImage(
                    model = row.avatarUrl,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(40.dp).clip(CircleShape).background(EmakimonoColors.Line),
                )
                Text(
                    text = row.name,
                    color = EmakimonoColors.Paper,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp),
                )
            }
            FollowButton(row.followed, row.followPrivate, { actions.onToggleFollow(row.id) })
        }
        if (row.previews.isNotEmpty()) {
            Spacer(Modifier.size(8.dp))
            PreviewRow(row, actions)
        }
    }
}

@Composable
private fun PreviewRow(row: ArtistRowUi, actions: ArtistActions) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(PREVIEWS_PER_ARTIST) { index ->
            val preview = row.previews.getOrNull(index)
            if (preview == null) {
                Spacer(Modifier.weight(1f))
            } else {
                PreviewTile(
                    imageUrl = preview.imageUrl,
                    liked = preview.liked,
                    onOpen = { actions.onOpenPreview(row.id, preview.id) },
                    onToggleLike = { actions.onToggleLike(preview.id) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private fun LazyListScope.artistAppendFooter(state: ArtistListUiState, onLoadMore: () -> Unit) {
    if (showsAppendFooter(state.append, state.stalled)) item { AppendFooter(state.append, onLoadMore) }
}

private fun LazyListState.isNearEnd(): Boolean = reachesLoadMoreThreshold(
    lastVisibleIndex(),
    layoutInfo.totalItemsCount,
    ARTIST_LOAD_MORE_THRESHOLD,
)
