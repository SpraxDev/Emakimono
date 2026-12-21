package dev.sprax.emakimono.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.ui.Nav
import dev.sprax.emakimono.ui.common.FollowButton
import dev.sprax.emakimono.ui.common.FollowMenu
import dev.sprax.emakimono.ui.common.ListImage
import dev.sprax.emakimono.ui.common.TopBar
import dev.sprax.emakimono.ui.common.WordTabs
import dev.sprax.emakimono.ui.common.WorkGrid
import dev.sprax.emakimono.ui.common.message
import dev.sprax.emakimono.ui.theme.EmakimonoColors

@Composable
fun ProfileScreen(viewModel: ProfileViewModel, nav: Nav, savedStateHandle: SavedStateHandle, modifier: Modifier = Modifier) {
    val header by viewModel.header.collectAsStateWithLifecycle()
    val selected by viewModel.selectedTab.collectAsStateWithLifecycle()
    val grids = rememberSaveableStateHolder()
    Scaffold(
        modifier = modifier,
        topBar = { TopBar(header.name, onBack = nav::back) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            WordTabs(header.tabLabels, selected, viewModel::selectTab)
            grids.SaveableStateProvider(selected) {
                val followMenu = FollowMenu(viewModel::followPublicly, viewModel::followPrivately, viewModel::unfollow)
                val profileHeader = @Composable { ProfileHeader(header, viewModel::toggleFollow, followMenu, viewModel::retryHeader) }
                if (selected == SERIES_TAB) {
                    SeriesTab(viewModel, nav, profileHeader)
                } else {
                    WorksTab(viewModel, selected, nav, savedStateHandle, profileHeader)
                }
            }
        }
    }
}

@Composable
private fun SeriesTab(viewModel: ProfileViewModel, nav: Nav, header: @Composable () -> Unit) {
    val state by viewModel.series.collectAsStateWithLifecycle()
    SeriesStrip(
        state = state,
        onRefresh = { viewModel.refresh(SERIES_TAB) },
        onLoadMore = viewModel::loadMoreSeries,
        onOpen = nav::openSeries,
        onToggleWatch = viewModel::toggleWatch,
        header = header,
    )
}

@Composable
private fun WorksTab(
    viewModel: ProfileViewModel,
    selected: Int,
    nav: Nav,
    savedStateHandle: SavedStateHandle,
    header: @Composable () -> Unit,
) {
    val pane = viewModel.pane(selected)
    val state by pane.state.collectAsStateWithLifecycle()
    WorkGrid(
        state = state,
        onRefresh = { viewModel.refresh(selected) },
        onLoadMore = pane::loadMore,
        onOpen = { nav.openWork(pane.feedKey, it) },
        onToggleLike = viewModel::toggleLike,
        savedStateHandle = savedStateHandle,
        emptyText = if (selected == LIKES_TAB) "No public likes" else "Nothing here yet",
        headerCount = 1,
        header = { item(key = "profile-header", span = StaggeredGridItemSpan.FullLine) { header() } },
    )
}

@Composable
private fun ProfileHeader(header: ProfileHeaderUi, onToggleFollow: () -> Unit, followMenu: FollowMenu, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ListImage(
                model = header.avatarUrl,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(64.dp).clip(CircleShape).background(EmakimonoColors.Line),
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    text = header.name,
                    color = EmakimonoColors.Paper,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (header.account.isNotEmpty()) {
                    Text("@${header.account}", color = EmakimonoColors.Dim, fontSize = 13.sp, maxLines = 1)
                }
            }
            if (header.known) FollowButton(header.followed, header.followPrivate, onToggleFollow, followMenu)
        }
        val load = header.load
        if (load is LoadState.Failed) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(load.error.message(), color = EmakimonoColors.Dim, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onRetry) { Text("Try again") }
            }
        }
    }
}
