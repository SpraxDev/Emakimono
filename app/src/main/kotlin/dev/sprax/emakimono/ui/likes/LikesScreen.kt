package dev.sprax.emakimono.ui.likes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sprax.emakimono.ui.Nav
import dev.sprax.emakimono.ui.common.TwoWaySwitch
import dev.sprax.emakimono.ui.common.WorkGrid
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import kotlinx.coroutines.flow.Flow

@Composable
fun LikesScreen(
    viewModel: LikesViewModel,
    nav: Nav,
    savedStateHandle: SavedStateHandle,
    scrollToTop: Flow<Unit>,
    modifier: Modifier = Modifier,
) {
    val showPrivate by viewModel.showPrivate.collectAsStateWithLifecycle()
    val grids = rememberSaveableStateHolder()
    Scaffold(modifier = modifier) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(60.dp).padding(start = 16.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Likes",
                    color = EmakimonoColors.Paper,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.weight(1f),
                )
                TwoWaySwitch("Public", "Private", showPrivate, viewModel::setShowPrivate)
            }
            grids.SaveableStateProvider(showPrivate) {
                val pane = viewModel.pane(showPrivate)
                val state by pane.state.collectAsStateWithLifecycle()
                WorkGrid(
                    state = state,
                    onRefresh = pane::refresh,
                    onLoadMore = pane::loadMore,
                    onOpen = { nav.openWork(pane.feedKey, it) },
                    onToggleLike = viewModel::toggleLike,
                    savedStateHandle = savedStateHandle,
                    scrollToTop = scrollToTop,
                    emptyText = if (showPrivate) "No private likes" else "No likes yet",
                )
            }
        }
    }
}
