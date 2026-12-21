package dev.sprax.emakimono.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.ui.common.RetryImage
import dev.sprax.emakimono.ui.common.WatchButton
import dev.sprax.emakimono.ui.common.message
import dev.sprax.emakimono.ui.common.AppendFooter
import dev.sprax.emakimono.ui.common.LoadMoreNearEnd
import dev.sprax.emakimono.ui.common.lastVisibleIndex
import dev.sprax.emakimono.ui.common.reachesLoadMoreThreshold
import dev.sprax.emakimono.ui.theme.EmakimonoColors

private const val LOAD_MORE_THRESHOLD = 3
private const val COVER_ASPECT_RATIO = 782f / 410f

@Composable
fun SeriesStrip(
    state: SeriesTabUi,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (seriesId: Long) -> Unit,
    onToggleWatch: (seriesId: Long) -> Unit,
    header: @Composable () -> Unit,
) {
    val listState = rememberLazyListState()
    LoadMoreNearEnd(
        itemCount = state.rows.size,
        append = state.append,
        stalled = false,
        isNearEnd = { reachesLoadMoreThreshold(listState.lastVisibleIndex(), listState.layoutInfo.totalItemsCount, LOAD_MORE_THRESHOLD) },
        onLoadMore = onLoadMore,
    )
    PullToRefreshBox(
        isRefreshing = state.load == LoadState.Loading && state.rows.isNotEmpty(),
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(Modifier.fillMaxSize(), listState, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "profile-header") { header() }
            if (state.rows.isEmpty()) item(key = "series-status") { SeriesStatus(state, onRefresh) }
            items(state.rows, key = { it.id }) { row ->
                SeriesEntry(row, onOpen = { onOpen(row.id) }, onToggleWatch = { onToggleWatch(row.id) })
            }
            if (state.append != LoadState.Idle) item(key = "series-footer") { AppendFooter(state.append, onLoadMore) }
        }
    }
}

@Composable
private fun SeriesEntry(row: SeriesRowUi, onOpen: () -> Unit, onToggleWatch: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        RetryImage(
            url = row.coverUrl,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(COVER_ASPECT_RATIO).background(EmakimonoColors.Bar),
        )
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = row.title,
                    color = EmakimonoColors.Paper,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(partCount(row.partCount), color = EmakimonoColors.Dim, fontSize = 13.sp)
            }
            WatchButton(row.watched, onToggleWatch)
        }
    }
}

fun partCount(count: Int) = if (count == 1) "1 part" else "$count parts"

@Composable
private fun SeriesStatus(state: SeriesTabUi, onRefresh: () -> Unit) {
    val load = state.load
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            state.isEmpty -> {
                Text("No series", color = EmakimonoColors.Paper)
                TextButton(onClick = onRefresh) { Text("Refresh") }
            }
            load is LoadState.Failed -> {
                Text(load.error.message(), color = EmakimonoColors.Paper)
                TextButton(onClick = onRefresh) { Text("Try again") }
            }
            else -> CircularProgressIndicator()
        }
    }
}
