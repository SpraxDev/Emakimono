package dev.sprax.emakimono.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import dev.sprax.emakimono.animation.Animations
import dev.sprax.emakimono.data.model.WorkType
import dev.sprax.emakimono.ui.theme.EmakimonoColors

class Playback(
    val animations: Animations,
    val workId: Long,
    val playing: Boolean,
    val attempt: Int,
    val state: AnimationState?,
    val onState: (AnimationState?) -> Unit,
    val onRetry: () -> Unit,
)

class PageCallbacks(
    val menu: (page: Int) -> WorkActions,
    val onOriginalFailed: () -> Unit,
)

fun LazyListScope.workPages(
    work: ViewerWork,
    callbacks: PageCallbacks,
    measuredRatios: MutableMap<Int, Float>,
    playback: Playback?,
    isSettled: Boolean,
    onPanPastEdge: (dy: Float) -> Unit,
) {
    itemsIndexed(work.pages, key = { index, _ -> "page-$index" }) { index, page ->
        PageImage(
            page = page,
            index = index,
            ratio = measuredRatios[index] ?: page.aspectRatio,
            onMeasured = { measuredRatios[index] = it },
            callbacks = callbacks,
            playback = playback.takeIf { index == 0 },
            isSettled = isSettled,
            onPanPastEdge = onPanPastEdge,
        )
    }
    if (work.type == WorkType.Ugoira) item(key = "animated") { AnimationLine(playback?.state, { playback?.onRetry() }) }
}

val ViewerWork.pageItemCount: Int get() = pages.size + if (type == WorkType.Ugoira) 1 else 0

@Composable
private fun PageImage(
    page: ViewerPage,
    index: Int,
    ratio: Float,
    onMeasured: (Float) -> Unit,
    callbacks: PageCallbacks,
    playback: Playback?,
    isSettled: Boolean,
    onPanPastEdge: (dy: Float) -> Unit,
) {
    var menuAt by remember { mutableStateOf<Offset?>(null) }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
            .background(EmakimonoColors.Bar),
    ) {
        ZoomableImage(
            page = page,
            isSettled = isSettled,
            onLongPress = { menuAt = it },
            onOriginalFailed = callbacks.onOriginalFailed,
            onLoaded = { size -> size.aspectRatioOrNull()?.let(onMeasured) },
            onPanPastEdge = onPanPastEdge,
            modifier = Modifier.fillMaxSize(),
            animation = playback?.let { player(it) },
        )
        menuAt?.let { at ->
            Box(Modifier.offset { at.round() }.size(0.dp)) {
                ImageMenu(expanded = true, onDismiss = { menuAt = null }, actions = callbacks.menu(index))
            }
        }
    }
}

private fun Size.aspectRatioOrNull(): Float? =
    if (isSpecified && width > 0 && height > 0) width / height else null

private fun player(playback: Playback): @Composable (still: @Composable () -> Unit) -> Unit = { still ->
    key(playback.attempt) {
        AnimationPlayer(
            animations = playback.animations,
            workId = playback.workId,
            still = still,
            playing = playback.playing,
            onState = playback.onState,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun AnimationLine(state: AnimationState?, onRetry: () -> Unit) {
    Row(Modifier.height(48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val failed = state == AnimationState.Failed
        Text(
            text = animationLineText(state),
            color = if (failed) EmakimonoColors.Fault else EmakimonoColors.Paper,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .background(EmakimonoColors.Bar, CircleShape)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
        if (failed) {
            TextButton(onClick = onRetry) { Text("Retry", color = EmakimonoColors.Paper) }
        }
    }
}

private fun animationLineText(state: AnimationState?): String = when (state) {
    null, AnimationState.Playing -> "Animated"
    is AnimationState.Loading -> "Loading animation" + (state.share?.let { " ${(it * 100).toInt()} %" } ?: "")
    AnimationState.Limited -> "Waiting for Pixiv's rate limit"
    AnimationState.Failed -> "Couldn't load the animation"
}
