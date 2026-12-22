package dev.sprax.emakimono.ui.common

import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

val LocalTileDownload = staticCompositionLocalOf<(workId: Long) -> Unit> { {} }

class TileDownloads(
    private val store: EntityStore,
    private val enqueue: suspend (work: Work, artistName: String, pages: List<Int>, again: Boolean) -> Int,
    private val savedPages: suspend (workId: Long) -> Map<Int, String>,
    private val messages: Messages,
    private val scope: CoroutineScope,
) {
    fun download(workId: Long) {
        val work = store.works.value[workId] ?: return
        val pages = work.pages.indices.toList()
        val artistName = store.users.value[work.userId]?.name.orEmpty()
        scope.launch {
            val queued = enqueue(work, artistName, pages, false)
            messages.show(
                when {
                    queued > 0 -> "Added to downloads"
                    savedPages(workId).keys.containsAll(pages) -> "Already saved"
                    else -> "Already in downloads"
                },
            )
        }
    }
}

// A tap opens the work (unless onOpen is null), holding offers its download.
@Composable
fun TileImage(workId: Long, url: String, onOpen: (() -> Unit)?, modifier: Modifier = Modifier) {
    val download = LocalTileDownload.current
    var open by remember { mutableStateOf(false) }
    RetryImage(
        url = url,
        contentScale = ContentScale.Crop,
        modifier = modifier.combinedClickable(
            onLongClickLabel = "Download options",
            onLongClick = { open = true },
            onClick = { onOpen?.invoke() },
        ),
    )
    DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = EmakimonoColors.Bar) {
        MenuItem("Download", DownloadIcon, { open = false }) { download(workId) }
    }
}
