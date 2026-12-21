package dev.sprax.emakimono.ui.series

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sprax.emakimono.ui.Nav
import dev.sprax.emakimono.ui.common.TopBar
import dev.sprax.emakimono.ui.common.WatchButton
import dev.sprax.emakimono.ui.common.WorkGrid
import dev.sprax.emakimono.ui.profile.partCount
import dev.sprax.emakimono.ui.theme.EmakimonoColors

@Composable
fun SeriesScreen(viewModel: SeriesViewModel, nav: Nav, savedStateHandle: SavedStateHandle, modifier: Modifier = Modifier) {
    val header by viewModel.header.collectAsStateWithLifecycle()
    val grid by viewModel.grid.collectAsStateWithLifecycle()
    Scaffold(
        modifier = modifier,
        topBar = { TopBar(header.title, onBack = nav::back) },
    ) { padding ->
        WorkGrid(
            state = grid,
            onRefresh = viewModel.pane::refresh,
            onLoadMore = viewModel.pane::loadMore,
            onOpen = { nav.openWork(viewModel.pane.feedKey, it) },
            onToggleLike = viewModel::toggleLike,
            savedStateHandle = savedStateHandle,
            modifier = Modifier.padding(padding).fillMaxSize(),
            headerCount = 1,
            header = {
                item(key = "series-header", span = StaggeredGridItemSpan.FullLine) {
                    SeriesHeader(header, onOpenArtist = { header.artistId?.let(nav::openProfile) }, viewModel::toggleWatch)
                }
            },
        )
    }
}

@Composable
private fun SeriesHeader(header: SeriesHeaderUi, onOpenArtist: () -> Unit, onToggleWatch: () -> Unit) {
    if (!header.known) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp)) {
        Text(header.title, color = EmakimonoColors.Paper, fontSize = 18.sp, fontWeight = FontWeight.Black)
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "by ${header.artistName}",
                    color = EmakimonoColors.Paper,
                    fontSize = 14.sp,
                    modifier = Modifier.clickable(onClick = onOpenArtist).padding(vertical = 6.dp),
                )
                Text(partCount(header.partCount), color = EmakimonoColors.Dim, fontSize = 13.sp)
            }
            WatchButton(header.watched, onToggleWatch)
        }
    }
}
