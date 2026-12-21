package dev.sprax.emakimono.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import dev.sprax.emakimono.data.api.RateGate
import dev.sprax.emakimono.data.api.RateLimitedException

val LocalImageGate = staticCompositionLocalOf<RateGate?> { null }

fun retriesWhenGateOpens(failure: Throwable?, gateWasClosed: Boolean): Boolean =
    gateWasClosed || failure is RateLimitedException

fun AsyncImagePainter.State.Error.resumesWhenGateOpens(gate: RateGate?): Boolean =
    gate != null && retriesWhenGateOpens(result.throwable, gate.closedUntil.value != null)

@Composable
fun ListImage(
    model: Any?,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
    onState: ((AsyncImagePainter.State) -> Unit)? = null,
) {
    val gate = LocalImageGate.current
    val context = LocalPlatformContext.current
    val request = remember(model, context) {
        val builder = if (model is ImageRequest) model.newBuilder() else ImageRequest.Builder(context).data(model)
        builder.apply { extras[WaitsWhenUncached] = true }.build()
    }
    // Coil never restarts an AsyncImage a lazy list reuses with the same model.
    key(remember { Any() }) {
        var reloads by remember { mutableIntStateOf(0) }
        var waiting by remember { mutableStateOf(false) }
        key(reloads) {
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = contentScale,
                onState = { state ->
                    if (state is AsyncImagePainter.State.Error && state.resumesWhenGateOpens(gate)) waiting = true
                    onState?.invoke(state)
                },
                modifier = modifier,
            )
        }
        if (waiting && gate != null) {
            LaunchedEffect(gate) {
                gate.awaitOpen()
                waiting = false
                reloads++
            }
        }
    }
}
