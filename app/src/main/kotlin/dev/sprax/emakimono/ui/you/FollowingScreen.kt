package dev.sprax.emakimono.ui.you

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sprax.emakimono.ui.Nav
import dev.sprax.emakimono.ui.common.ArtistList
import dev.sprax.emakimono.ui.common.ConsumeViewedWork
import dev.sprax.emakimono.ui.common.TopBar
import dev.sprax.emakimono.ui.common.TwoWaySwitch

@Composable
fun FollowingScreen(viewModel: FollowingViewModel, nav: Nav, savedStateHandle: SavedStateHandle, modifier: Modifier = Modifier) {
    val showPrivate by viewModel.showPrivate.collectAsStateWithLifecycle()
    val lists = rememberSaveableStateHolder()
    ConsumeViewedWork(savedStateHandle)
    Scaffold(
        modifier = modifier,
        topBar = { TopBar("Following", onBack = nav::back) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                TwoWaySwitch("Public", "Private", showPrivate, viewModel::setShowPrivate)
            }
            lists.SaveableStateProvider(showPrivate) {
                val pane = viewModel.pane(showPrivate)
                val state by pane.state.collectAsStateWithLifecycle()
                ArtistList(
                    state = state,
                    onRefresh = pane::refresh,
                    onLoadMore = pane::loadMore,
                    onOpenArtist = nav::openProfile,
                    onToggleFollow = pane::toggleFollow,
                    onOpenPreview = { userId, workId -> nav.openWork(pane.openPreview(userId), workId) },
                    onToggleLike = pane::toggleLike,
                    emptyText = if (showPrivate) "No private follows" else "Not following anyone yet",
                )
            }
        }
    }
}
