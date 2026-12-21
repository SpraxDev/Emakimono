package dev.sprax.emakimono.ui.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sprax.emakimono.data.model.SearchSort
import dev.sprax.emakimono.data.model.SearchTarget
import dev.sprax.emakimono.ui.Nav
import dev.sprax.emakimono.ui.common.ArtistList
import dev.sprax.emakimono.ui.common.ConsumeViewedWork
import dev.sprax.emakimono.ui.common.TopBar
import dev.sprax.emakimono.ui.common.WordTabs
import dev.sprax.emakimono.ui.common.WorkGrid
import dev.sprax.emakimono.ui.common.DropDownIcon
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

private val tabWords = listOf("Works", "Artists")

@Composable
fun ResultsScreen(
    viewModel: ResultsViewModel,
    word: String,
    nav: Nav,
    savedStateHandle: SavedStateHandle,
    modifier: Modifier = Modifier,
) {
    val selected by viewModel.selectedTab.collectAsStateWithLifecycle()
    val tabs = rememberSaveableStateHolder()
    val scrollToTop = remember { List(tabWords.size) { MutableSharedFlow<Unit>(extraBufferCapacity = 1) } }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopBar(word, onBack = nav::back, onTitleClick = { nav.backToSearch(word) })
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            WordTabs(tabWords, selected) { index ->
                if (index == selected) scrollToTop[index].tryEmit(Unit) else viewModel.selectTab(index)
            }
            tabs.SaveableStateProvider(selected) {
                if (selected == ARTISTS_TAB) {
                    ArtistsTab(viewModel, nav, savedStateHandle, scrollToTop[ARTISTS_TAB])
                } else {
                    WorksTab(viewModel, nav, savedStateHandle, scrollToTop[WORKS_TAB])
                }
            }
        }
    }
}

@Composable
private fun WorksTab(viewModel: ResultsViewModel, nav: Nav, savedStateHandle: SavedStateHandle, scrollToTop: Flow<Unit>) {
    val options by viewModel.options.collectAsStateWithLifecycle()
    val pane by viewModel.works.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 4.dp)) {
            OptionMenu(options.sort, viewModel.sorts, SearchSort::label, viewModel::setSort)
            OptionMenu(options.target, SearchTarget.entries, SearchTarget::label, viewModel::setTarget)
        }
        key(pane.feedKey) {
            val state by pane.state.collectAsStateWithLifecycle()
            WorkGrid(
                state = state,
                onRefresh = pane::refresh,
                onLoadMore = pane::loadMore,
                onOpen = { nav.openWork(pane.feedKey, it) },
                onToggleLike = viewModel::toggleLike,
                savedStateHandle = savedStateHandle,
                scrollToTop = scrollToTop,
                emptyText = "No works found",
            )
        }
    }
}

@Composable
private fun ArtistsTab(viewModel: ResultsViewModel, nav: Nav, savedStateHandle: SavedStateHandle, scrollToTop: Flow<Unit>) {
    val pane = viewModel.artists
    val state by pane.state.collectAsStateWithLifecycle()
    ConsumeViewedWork(savedStateHandle)
    ArtistList(
        state = state,
        onRefresh = pane::refresh,
        onLoadMore = pane::loadMore,
        onOpenArtist = nav::openProfile,
        onToggleFollow = pane::toggleFollow,
        onOpenPreview = { userId, workId -> nav.openWork(pane.openPreview(userId), workId) },
        onToggleLike = pane::toggleLike,
        scrollToTop = scrollToTop,
        emptyText = "No artists found",
    )
}

@Composable
private fun <T> OptionMenu(current: T, choices: List<T>, label: (T) -> String, onChoose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(label(current), color = EmakimonoColors.Paper, fontWeight = FontWeight.Bold)
            Icon(DropDownIcon, contentDescription = null, tint = EmakimonoColors.Dim, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = EmakimonoColors.Bar) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = label(choice),
                            color = EmakimonoColors.Paper,
                            fontWeight = if (choice == current) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        open = false
                        onChoose(choice)
                    },
                )
            }
        }
    }
}

private fun SearchSort.label() = when (this) {
    SearchSort.Newest -> "Newest"
    SearchSort.Oldest -> "Oldest"
    SearchSort.Popular -> "Popular"
}

private fun SearchTarget.label() = when (this) {
    SearchTarget.PartialTag -> "Tags, partial"
    SearchTarget.ExactTag -> "Tags, exact"
    SearchTarget.TitleAndCaption -> "Title and caption"
}

