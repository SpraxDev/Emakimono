package dev.sprax.emakimono.ui.downloads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.sprax.emakimono.ui.Nav
import dev.sprax.emakimono.ui.common.ConsumeViewedWork
import dev.sprax.emakimono.ui.common.MoreVertical
import dev.sprax.emakimono.ui.common.WordTabs
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import dev.sprax.emakimono.ui.viewer.openSavedFile
import kotlinx.coroutines.flow.Flow

const val DOWNLOADS_ENTERED = "downloadsEntered"

@Composable
fun DownloadsScreen(
    viewModel: DownloadsViewModel,
    nav: Nav,
    savedStateHandle: SavedStateHandle,
    scrollToTop: Flow<Unit>,
    modifier: Modifier = Modifier,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val opening by viewModel.opening.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    ConsumeViewedWork(savedStateHandle)
    HandleOpenRequests(viewModel, nav)
    JumpToFirstUnfinishedOnEntry(viewModel, ui, listState, savedStateHandle)
    LaunchedEffect(scrollToTop) { scrollToTop.collect { listState.animateScrollToItem(0) } }
    val commands = remember(viewModel) { RowCommands(viewModel::open, viewModel::retry, viewModel::cancel) }
    Scaffold(modifier = modifier) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Header(ui, viewModel)
            StatusLine(ui.statusLine)
            WordTabs(JobFilter.entries.map { "${it.name} ${ui.counts[it] ?: 0}" }, ui.filter.ordinal) {
                viewModel.setFilter(JobFilter.entries[it])
            }
            if (ui.rows.isEmpty()) {
                EmptyText(emptyText(ui.filter))
            } else {
                LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    items(ui.rows, key = { it.id }) { JobRow(it, opening == it.id, commands) }
                }
            }
        }
    }
}

@Composable
private fun HandleOpenRequests(viewModel: DownloadsViewModel, nav: Nav) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.opens.collect { target ->
                when (target) {
                    is OpenTarget.File -> openSavedFile(context, target.uri) { viewModel.showMessage("No app can open this file") }
                    is OpenTarget.Work -> nav.openWork(target.feedKey, target.workId)
                }
            }
        }
    }
}

@Composable
private fun JumpToFirstUnfinishedOnEntry(
    viewModel: DownloadsViewModel,
    ui: DownloadsUi,
    listState: LazyListState,
    savedStateHandle: SavedStateHandle,
) {
    val entered by savedStateHandle.getStateFlow(DOWNLOADS_ENTERED, false).collectAsStateWithLifecycle()
    var entryGeneration by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(entered) {
        if (!entered) return@LaunchedEffect
        entryGeneration = viewModel.enter()
        savedStateHandle[DOWNLOADS_ENTERED] = false
    }
    val generation = entryGeneration
    val ready = generation != null && ui.generation >= generation && ui.rows.isNotEmpty()
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        ui.firstUnfinished?.let { listState.scrollToItem(it) }
        entryGeneration = null
    }
}

@Composable
private fun Header(ui: DownloadsUi, viewModel: DownloadsViewModel) {
    Row(
        Modifier.fillMaxWidth().height(60.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Downloads",
            color = EmakimonoColors.Paper,
            fontSize = 16.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.weight(1f),
        )
        DownloadsMenu(ui, viewModel)
    }
}

@Composable
private fun StatusLine(text: String?) {
    Text(
        text = text.orEmpty(),
        color = EmakimonoColors.Dim,
        fontSize = 13.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().height(20.dp).padding(horizontal = 16.dp),
    )
}

@Composable
private fun DownloadsMenu(ui: DownloadsUi, viewModel: DownloadsViewModel) {
    var open by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val close = {
        open = false
        asking = false
    }
    val active = ui.counts[JobFilter.Active] ?: 0
    LaunchedEffect(active) { if (active == 0) asking = false }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(MoreVertical, contentDescription = "More", tint = EmakimonoColors.Paper)
        }
        DropdownMenu(expanded = open, onDismissRequest = close, containerColor = EmakimonoColors.Bar) {
            if (asking && active > 0) {
                CancelAllQuestion(active, close, viewModel::cancelAllActive)
                return@DropdownMenu
            }
            Item("Retry all failed", (ui.counts[JobFilter.Failed] ?: 0) > 0, close, viewModel::retryAllFailed)
            if (ui.canResumeAll) Item("Resume all", true, close, viewModel::resumeAll)
            if (ui.canPauseAll || !ui.canResumeAll) Item("Pause all", ui.canPauseAll, close, viewModel::pauseAll)
            Item("Cancel all active", active > 0, onDismiss = {}) { asking = true }
            Item("Clear finished", (ui.counts[JobFilter.Done] ?: 0) > 0, close, viewModel::clearFinished)
        }
    }
}

@Composable
private fun CancelAllQuestion(count: Int, onDismiss: () -> Unit, onCancelAll: () -> Unit) {
    Text(
        text = "Cancel $count ${if (count == 1) "download" else "downloads"}? Saved files are kept.",
        color = EmakimonoColors.Dim,
        fontSize = 14.sp,
        modifier = Modifier.widthIn(max = 240.dp).padding(horizontal = 16.dp, vertical = 8.dp),
    )
    Item("Cancel downloads", true, onDismiss, onCancelAll)
    Item("Keep", true, onDismiss) {}
}

@Composable
private fun Item(text: String, enabled: Boolean, onDismiss: () -> Unit, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text) },
        enabled = enabled,
        colors = MenuDefaults.itemColors(textColor = EmakimonoColors.Paper, disabledTextColor = EmakimonoColors.Dim.copy(alpha = 0.5f)),
        onClick = {
            onDismiss()
            onClick()
        },
    )
}

@Composable
private fun EmptyText(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = EmakimonoColors.Paper)
    }
}

private fun emptyText(filter: JobFilter) = when (filter) {
    JobFilter.All -> "Nothing downloaded yet"
    JobFilter.Active -> "No active downloads"
    JobFilter.Failed -> "No failed downloads"
    JobFilter.Done -> "Nothing finished yet"
}
