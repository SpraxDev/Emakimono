package dev.sprax.emakimono.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import kotlinx.coroutines.flow.filter

fun showsAppendFooter(append: LoadState, stalled: Boolean): Boolean = append != LoadState.Idle || stalled

@Composable
fun AppendFooter(append: LoadState, onLoadMore: () -> Unit) {
    when (append) {
        LoadState.Idle -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            TextButton(onClick = onLoadMore) { Text("Load more") }
        }
        LoadState.Loading -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        is LoadState.Failed -> Column(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Couldn't load more", color = EmakimonoColors.Paper)
            TextButton(onClick = onLoadMore) { Text("Try again") }
        }
    }
}

// Keyed on a finished append, not a failed one, so a failure does not retry in a loop.
@Composable
fun LoadMoreNearEnd(
    itemCount: Int,
    append: LoadState,
    stalled: Boolean,
    isNearEnd: () -> Boolean,
    onLoadMore: () -> Unit,
) {
    val nearEnd by rememberUpdatedState(isNearEnd)
    val loadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(itemCount, append == LoadState.Idle, stalled) {
        if (stalled || itemCount == 0) return@LaunchedEffect
        snapshotFlow { nearEnd() }
            .filter { it }
            .collect { loadMore() }
    }
}

fun reachesLoadMoreThreshold(lastVisibleIndex: Int?, totalItems: Int, threshold: Int): Boolean =
    lastVisibleIndex != null && lastVisibleIndex >= totalItems - 1 - threshold
