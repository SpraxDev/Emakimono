package dev.sprax.emakimono.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.model.Tag
import dev.sprax.emakimono.ui.Nav
import dev.sprax.emakimono.ui.common.PreloadAhead
import dev.sprax.emakimono.ui.common.RetryImage
import dev.sprax.emakimono.ui.common.message
import dev.sprax.emakimono.ui.common.CloseIcon
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import kotlinx.coroutines.flow.Flow

const val SEARCH_WORD = "searchWord"

private const val TRENDING_COLUMNS = 3

@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    nav: Nav,
    savedStateHandle: SavedStateHandle,
    scrollToTop: Flow<Unit>,
    modifier: Modifier = Modifier,
) {
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(viewModel.query.value.atEnd()) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    fun edit(value: TextFieldValue) {
        field = value
        viewModel.setQuery(value.text)
    }
    fun search(word: String, exactTag: Boolean = false) {
        val submitted = viewModel.submit(word) ?: return
        keyboard?.hide()
        focus.clearFocus()
        edit(submitted.atEnd())
        nav.openResults(submitted, exactTag)
    }
    LaunchedEffect(viewModel) {
        viewModel.setQuery(field.text)
        viewModel.load()
    }
    ReturnedWord(savedStateHandle) {
        viewModel.showSubmitted(it)
        edit(it.atEnd())
    }
    val showsStart by viewModel.showsStart.collectAsStateWithLifecycle()
    Scaffold(modifier = modifier) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            SearchField(field, ::edit, onSearch = { search(field.text) })
            if (showsStart) {
                StartContent(viewModel, { search(it) }, { search(it.name, exactTag = true) }, scrollToTop)
            } else {
                Suggestions(viewModel) { search(it.name) }
            }
        }
    }
}

private fun String.atEnd() = TextFieldValue(this, TextRange(length))

@Composable
private fun ReturnedWord(savedStateHandle: SavedStateHandle, onWord: (String) -> Unit) {
    val word by savedStateHandle.getStateFlow<String?>(SEARCH_WORD, null).collectAsStateWithLifecycle()
    LaunchedEffect(word) {
        val returned = word ?: return@LaunchedEffect
        onWord(returned)
        savedStateHandle[SEARCH_WORD] = null
    }
}

@Composable
private fun SearchField(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, onSearch: () -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text("Search works and artists") },
        trailingIcon = if (value.text.isEmpty()) null else {
            {
                IconButton(onClick = { onChange(TextFieldValue()) }) {
                    Icon(CloseIcon, contentDescription = "Clear", tint = EmakimonoColors.Dim)
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun StartContent(
    viewModel: SearchViewModel,
    onSearch: (String) -> Unit,
    onOpenTag: (Tag) -> Unit,
    scrollToTop: Flow<Unit>,
) {
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val trending by viewModel.trending.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()
    LaunchedEffect(gridState, scrollToTop) { scrollToTop.collect { gridState.animateScrollToItem(0) } }
    val itemsBeforeTrending = (if (recent.isNotEmpty()) recent.size + 1 else 0) + 1
    PreloadAhead(trending.tiles, TRENDING_COLUMNS, { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.minus(itemsBeforeTrending) }) {
        listOf(it.imageUrl)
    }
    PullToRefreshBox(
        isRefreshing = trending.load == LoadState.Loading && trending.tiles.isNotEmpty(),
        onRefresh = viewModel::refreshTrending,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(TRENDING_COLUMNS),
            state = gridState,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (recent.isNotEmpty()) {
                fullLine("recent-heading") { Heading("Recent") }
                recent.forEach { word ->
                    fullLine("recent-$word") { RecentRow(word, { onSearch(word) }, { viewModel.removeRecent(word) }) }
                }
            }
            fullLine("trending-heading") { Heading("Trending") }
            trendingTiles(trending, onOpenTag, viewModel::load)
        }
    }
}

private fun LazyGridScope.fullLine(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

private fun LazyGridScope.trendingTiles(trending: TrendingUi, onOpenTag: (Tag) -> Unit, onRetry: () -> Unit) {
    val load = trending.load
    when {
        trending.tiles.isNotEmpty() -> items(trending.tiles, key = { "trend-${it.tag.name}" }) { tile ->
            TrendingTile(tile) { onOpenTag(tile.tag) }
        }
        trending.isEmpty -> fullLine("trending-status") { StatusText("No trending tags") }
        load is LoadState.Failed -> fullLine("trending-status") {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                StatusText(load.error.message())
                TextButton(onClick = onRetry) { Text("Try again") }
            }
        }
        else -> fullLine("trending-status") {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text = text,
        color = EmakimonoColors.Paper,
        fontSize = 16.sp,
        fontWeight = FontWeight.Black,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
    )
}

@Composable
private fun StatusText(text: String) {
    Text(text, color = EmakimonoColors.Paper, modifier = Modifier.fillMaxWidth().padding(16.dp))
}

@Composable
private fun RecentRow(word: String, onSearch: () -> Unit, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onSearch), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = word,
            color = EmakimonoColors.Paper,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 16.dp),
        )
        IconButton(onClick = onRemove) {
            Icon(CloseIcon, contentDescription = "Remove $word", tint = EmakimonoColors.Dim)
        }
    }
}

@Composable
private fun TrendingTile(tile: TrendingTileUi, onOpen: () -> Unit) {
    Column(Modifier.clickable(onClick = onOpen)) {
        RetryImage(url = tile.imageUrl, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
        Text(
            text = tile.tag.display,
            color = EmakimonoColors.Paper,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun Suggestions(viewModel: SearchViewModel, onPick: (Tag) -> Unit) {
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize()) {
        items(suggestions, key = { it.name }) { tag -> SuggestionRow(tag) { onPick(tag) } }
    }
}

@Composable
private fun SuggestionRow(tag: Tag, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = tag.display,
            color = EmakimonoColors.Paper,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (tag.display != tag.name) {
            Text(
                text = tag.name,
                color = EmakimonoColors.Dim,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
    }
}
