package dev.sprax.emakimono.ui.common

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import coil3.compose.LocalPlatformContext
import coil3.imageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

const val CALM_MILLIS = 100L
private const val LOOK_AHEAD_ROWS = 2

val LocalPreloadAllowed = staticCompositionLocalOf<suspend () -> Boolean> { { false } }

fun lookAheadIndices(lastVisible: Int?, itemCount: Int, columns: Int): IntRange {
    if (lastVisible == null) return IntRange.EMPTY
    val first = maxOf(lastVisible + 1, 0)
    return first..minOf(first + LOOK_AHEAD_ROWS * columns - 1, itemCount - 1)
}

fun LazyListState.lastVisibleIndex(): Int? = layoutInfo.visibleItemsInfo.lastOrNull()?.index

@OptIn(FlowPreview::class)
fun Flow<IntRange>.whenCalm(): Flow<IntRange> = debounce(CALM_MILLIS).distinctUntilChanged()

@Composable
fun <T> PreloadAhead(items: List<T>, columns: Int, lastVisible: () -> Int?, urlsOf: (T) -> List<String>) {
    val context = LocalPlatformContext.current
    val allowed = LocalPreloadAllowed.current
    val currentItems by rememberUpdatedState(items)
    val currentLastVisible by rememberUpdatedState(lastVisible)
    val currentUrlsOf by rememberUpdatedState(urlsOf)
    LaunchedEffect(columns) {
        val started = mutableSetOf<String>()
        snapshotFlow { lookAheadIndices(currentLastVisible(), currentItems.size, columns) }
            .whenCalm()
            .collect { range ->
                if (!allowed()) return@collect
                // Never cancelled one by one: a tile that appears mid-download shares the look-ahead's request.
                range.mapNotNull(currentItems::getOrNull).flatMap(currentUrlsOf).filter(started::add).forEach { url ->
                    launch { context.imageLoader.execute(ImageRequest.Builder(context).data(url).build()) }
                }
            }
    }
}
