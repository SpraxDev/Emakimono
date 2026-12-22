package dev.sprax.emakimono.ui.viewer

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import dev.sprax.emakimono.animation.Animations
import dev.sprax.emakimono.animation.FrameSource
import dev.sprax.emakimono.animation.LoadedAnimation
import dev.sprax.emakimono.animation.nextFrame
import dev.sprax.emakimono.data.model.Animation
import dev.sprax.emakimono.download.Progress
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface AnimationState {
    data class Playing(val startedAtMs: Long, val loopMs: Long) : AnimationState

    data class Loading(val share: Float?) : AnimationState

    object Limited : AnimationState

    object Failed : AnimationState
}

@Composable
fun AnimationPlayer(
    animations: Animations,
    workId: Long,
    still: @Composable () -> Unit,
    playing: Boolean,
    onState: (AnimationState?) -> Unit,
    modifier: Modifier = Modifier,
) {
    // A lazy list that reuses this item must not carry the previous work's frames over.
    key(workId, remember { Any() }) {
        Player(animations, workId, still, playing, onState, modifier)
    }
}

@Composable
private fun Player(
    animations: Animations,
    workId: Long,
    still: @Composable () -> Unit,
    playing: Boolean,
    onState: (AnimationState?) -> Unit,
    modifier: Modifier,
) {
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    val report by rememberUpdatedState(onState)
    val isPlaying by rememberUpdatedState(playing)
    LaunchedEffect(Unit) {
        var source: FrameSource? = null
        var animation: Animation? = null
        val ring = FrameRing()
        try {
            snapshotFlow { isPlaying }.collectLatest { now ->
                if (!now) return@collectLatest
                try {
                    if (source == null) {
                        animation = open(animations, workId, { source = it }) { report(it) } ?: return@collectLatest
                    }
                    val loopMs = checkNotNull(animation).totalMs
                    play(checkNotNull(source), ring, checkNotNull(animation), { report(AnimationState.Playing(it, loopMs)) }) { frame = it }
                } catch (e: CancellationException) {
                    if (frame == null) report(null)
                    throw e
                }
            }
        } catch (_: IOException) {
            report(AnimationState.Failed)
        } finally {
            frame = null
            source?.close()
            ring.recycle()
        }
    }
    Box(modifier) {
        val shown = frame
        if (shown == null) {
            still()
        } else {
            Image(shown, contentDescription = null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxSize())
        }
    }
}

// Assigned on the IO thread so a cancellation right after opening cannot lose the open ZIP.
private suspend fun open(
    animations: Animations,
    workId: Long,
    onOpened: (FrameSource) -> Unit,
    report: (AnimationState) -> Unit,
): Animation? {
    repeat(OPEN_ATTEMPTS) {
        val loaded = loadShowingProgress(animations, workId, report) ?: return null
        try {
            withContext(Dispatchers.IO) { onOpened(FrameSource(loaded)) }
            return loaded.animation
        } catch (_: IOException) {
        }
    }
    report(AnimationState.Failed)
    return null
}

private suspend fun loadShowingProgress(
    animations: Animations,
    workId: Long,
    report: (AnimationState) -> Unit,
): LoadedAnimation? = coroutineScope {
    report(AnimationState.Loading(null))
    val watcher = launch { animations.progress(workId).filterNotNull().collect { report(AnimationState.Loading(it.share())) } }
    try {
        animations.loadWhenAllowed(workId, { report(AnimationState.Limited) }, { report(AnimationState.Loading(null)) })
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        report(AnimationState.Failed)
        null
    } finally {
        watcher.cancel()
    }
}

private fun Progress.share(): Float? = total?.takeIf { it > 0 }?.let { (bytes.toFloat() / it).coerceIn(0f, 1f) }

private suspend fun play(
    source: FrameSource,
    ring: FrameRing,
    animation: Animation,
    onStarted: (startedAtMs: Long) -> Unit,
    show: (ImageBitmap) -> Unit,
) {
    var image = withContext(Dispatchers.Default) { ring.decodeNext(source, 0) }
    val startedAt = SystemClock.uptimeMillis()
    onStarted(startedAt)
    while (true) {
        show(image)
        ring.shown()
        if (animation.frames.size == 1) awaitCancellation()
        withFrameNanos {}
        val now = SystemClock.uptimeMillis()
        val changeAt = now + nextFrame(animation, startedAt, now).second
        val next = nextFrame(animation, startedAt, changeAt).first
        image = withContext(Dispatchers.Default) { ring.decodeNext(source, next) }
        delay(changeAt - SystemClock.uptimeMillis())
    }
}

// Three slots: the frame on screen, the one RenderThread may still be drawing, and the one being decoded.
private class FrameRing {
    private val bitmaps = arrayOfNulls<Bitmap>(RING_SIZE)
    private val images = arrayOfNulls<ImageBitmap>(RING_SIZE)
    private var shownSlot = 0

    fun decodeNext(source: FrameSource, index: Int): ImageBitmap {
        val slot = (shownSlot + 1) % RING_SIZE
        val old = bitmaps[slot]
        val oldSize = old?.let { it.width to it.height }
        val bitmap = source.decode(index, old)
        if (bitmap !== old) {
            old?.recycle()
            bitmaps[slot] = bitmap
        }
        if (bitmap !== old || bitmap.width to bitmap.height != oldSize) images[slot] = bitmap.asImageBitmap()
        return checkNotNull(images[slot])
    }

    fun shown() {
        shownSlot = (shownSlot + 1) % RING_SIZE
    }

    fun recycle() = bitmaps.forEach { it?.recycle() }
}

private const val RING_SIZE = 3
private const val OPEN_ATTEMPTS = 2
