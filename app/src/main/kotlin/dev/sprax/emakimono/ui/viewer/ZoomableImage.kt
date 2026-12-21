package dev.sprax.emakimono.ui.viewer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.toSize
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import dev.sprax.emakimono.ui.common.RetryImage
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import kotlin.math.abs

private const val MAX_SCALE = 5f
private const val DOUBLE_TAP_SCALE = 2.5f
private const val SNAP_TO_UNZOOMED = 1.01f
private const val EDGE_TOLERANCE = 0.5f

@Stable
class ZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    val isZoomed: Boolean get() = scale > 1f

    fun onGesture(centroid: Offset, pan: Offset, zoom: Float, size: Size): Offset {
        val newScale = (scale * zoom).coerceIn(1f, MAX_SCALE).let { if (it < SNAP_TO_UNZOOMED) 1f else it }
        val fromCenter = centroid - size.center
        val contentUnderFingers = (fromCenter - offset) / scale
        val wanted = fromCenter + pan - contentUnderFingers * newScale
        moveTo(newScale, wanted, size)
        return wanted - offset
    }

    fun onDoubleTap(position: Offset, size: Size) {
        if (isZoomed) {
            moveTo(1f, Offset.Zero, size)
        } else {
            moveTo(DOUBLE_TAP_SCALE, (position - size.center) * (1f - DOUBLE_TAP_SCALE), size)
        }
    }

    fun isAtEdgeToward(pan: Offset, size: Size): Boolean {
        if (!isZoomed || abs(pan.x) <= abs(pan.y)) return false
        val maxX = (scale - 1f) * size.width / 2f
        return if (pan.x < 0f) offset.x <= -maxX + EDGE_TOLERANCE else offset.x >= maxX - EDGE_TOLERANCE
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    private fun moveTo(newScale: Float, newOffset: Offset, size: Size) {
        val maxX = (newScale - 1f) * size.width / 2f
        val maxY = (newScale - 1f) * size.height / 2f
        scale = newScale
        offset = Offset(newOffset.x.coerceIn(-maxX, maxX), newOffset.y.coerceIn(-maxY, maxY))
    }
}

enum class DragOwner { Undecided, Image, Pager }

class OneFingerDrag(private val zoom: ZoomState, private val slop: Float, private val size: Size) {
    var owner = DragOwner.Undecided
        private set
    private var moved = Offset.Zero

    fun claim() {
        owner = DragOwner.Image
    }

    fun onMove(position: Offset, pan: Offset): Offset = when (owner) {
        DragOwner.Image -> zoom.onGesture(position, pan, 1f, size)
        DragOwner.Pager -> Offset.Zero
        DragOwner.Undecided -> decide(position, pan)
    }

    private fun decide(position: Offset, pan: Offset): Offset {
        moved += pan
        owner = when {
            moved.getDistance() < slop -> DragOwner.Undecided
            zoom.isAtEdgeToward(moved, size) -> DragOwner.Pager
            else -> DragOwner.Image
        }
        return if (owner == DragOwner.Image) zoom.onGesture(position, moved, 1f, size) else Offset.Zero
    }
}

@Composable
fun ZoomableImage(
    page: ViewerPage,
    isSettled: Boolean,
    onLongPress: (Offset) -> Unit,
    onOriginalFailed: () -> Unit,
    onLoaded: (Size) -> Unit,
    onPanPastEdge: (dy: Float) -> Unit,
    modifier: Modifier = Modifier,
    animation: (@Composable (still: @Composable () -> Unit) -> Unit)? = null,
) {
    val zoom = remember { ZoomState() }
    var loadOriginal by remember { mutableStateOf(false) }
    var originalShown by remember { mutableStateOf(false) }
    var originalAttempt by remember { mutableIntStateOf(0) }
    var originalFailed by remember { mutableStateOf(false) }
    val longPress by rememberUpdatedState(onLongPress)
    val panPastEdge by rememberUpdatedState(onPanPastEdge)
    LaunchedEffect(zoom.isZoomed) {
        if (!zoom.isZoomed) return@LaunchedEffect
        loadOriginal = animation == null
        if (originalFailed) {
            originalFailed = false
            originalAttempt++
        }
    }
    LaunchedEffect(isSettled) {
        if (!isSettled) zoom.reset()
    }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val gestures = Modifier.zoomGestures(zoom, { coordinates }, { longPress(it) }, { panPastEdge(it) })
    Box(modifier.clipToBounds().onPlaced { coordinates = it }.then(gestures)) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom.scale
                scaleY = zoom.scale
                translationX = zoom.offset.x
                translationY = zoom.offset.y
            },
        ) {
            val still = @Composable {
                RetryImage(
                    url = page.viewerUrl,
                    fallbackUrl = page.fallbackUrl,
                    contentScale = ContentScale.FillWidth,
                    size = coil3.size.Size.ORIGINAL,
                    onLoaded = onLoaded,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            when {
                originalShown -> Unit
                animation != null -> animation(still)
                else -> still()
            }
            if (loadOriginal) {
                key(originalAttempt) {
                    OriginalImage(page.originalUrl, { originalShown = true }) {
                        originalFailed = true
                        onOriginalFailed()
                    }
                }
            }
        }
        if (originalFailed && zoom.isZoomed) {
            TextButton(
                onClick = {
                    originalFailed = false
                    originalAttempt++
                },
                colors = ButtonDefaults.textButtonColors(containerColor = EmakimonoColors.Line),
                modifier = Modifier.align(Alignment.Center),
            ) {
                Text("Retry", color = EmakimonoColors.Paper)
            }
        }
    }
}

// Coil caps the decoded size at its default maximum bitmap size of 4096 px.
@Composable
private fun OriginalImage(url: String, onSuccess: () -> Unit, onFailed: () -> Unit) {
    val context = LocalContext.current
    val request = remember(url) { ImageRequest.Builder(context).data(url).size(coil3.size.Size.ORIGINAL).build() }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.FillWidth,
        onSuccess = { onSuccess() },
        onError = { onFailed() },
        modifier = Modifier.fillMaxSize(),
    )
}

private fun Modifier.zoomGestures(
    zoom: ZoomState,
    coordinates: () -> LayoutCoordinates?,
    onLongPress: (Offset) -> Unit,
    onPanPastEdge: (dy: Float) -> Unit,
): Modifier = this
    .pointerInput(zoom) {
        detectTapGestures(
            onDoubleTap = { zoom.onDoubleTap(it, size.toSize()) },
            onLongPress = onLongPress,
        )
    }
    .pointerInput(zoom) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            val drag = OneFingerDrag(zoom, viewConfiguration.touchSlop, size.toSize())
            var lastInRoot: Offset? = null
            do {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.size > 1) {
                    lastInRoot = null
                    drag.claim()
                    zoom.onGesture(event.calculateCentroid(), event.calculatePan(), event.calculateZoom(), size.toSize())
                } else if (pressed.size == 1 && zoom.isZoomed) {
                    val finger = pressed.single()
                    // In root coordinates, because scrolling the list moves this box under the finger.
                    val inRoot = coordinates()?.localToRoot(finger.position)
                    val pan = if (inRoot != null && lastInRoot != null) inRoot - lastInRoot else finger.positionChange()
                    lastInRoot = inRoot
                    val rest = drag.onMove(finger.position, pan)
                    if (rest.y != 0f) onPanPastEdge(rest.y)
                }
                // Unconsumed moves belong to the list and the pager: at scale 1, before the slop, or once handed off.
                val handled = pressed.size > 1 || (zoom.isZoomed && drag.owner == DragOwner.Image)
                if (handled) event.changes.forEach { if (it.positionChanged()) it.consume() }
            } while (pressed.isNotEmpty())
        }
    }
