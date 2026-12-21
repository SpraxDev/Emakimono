package dev.sprax.emakimono.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import dev.sprax.emakimono.ui.theme.EmakimonoColors

@Composable
fun RetryImage(
    url: String,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
    fallbackUrl: String? = null,
    size: coil3.size.Size? = null,
    onLoaded: (Size) -> Unit = {},
) {
    val context = LocalPlatformContext.current
    val gate = LocalImageGate.current
    var attempt by remember(url) { mutableIntStateOf(0) }
    var usingFallback by remember(url) { mutableStateOf(false) }
    var failed by remember(url) { mutableStateOf(false) }
    fun onState(state: AsyncImagePainter.State) {
        if (state is AsyncImagePainter.State.Success) onLoaded(state.painter.intrinsicSize)
        when {
            state !is AsyncImagePainter.State.Error -> failed = false
            state.resumesWhenGateOpens(gate) -> Unit // ListImage loads it again once the gate opens.
            !usingFallback && fallbackUrl != null -> usingFallback = true
            else -> failed = true
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        key(attempt) {
            val data = if (usingFallback) fallbackUrl else url
            val model = remember(data, size) {
                ImageRequest.Builder(context)
                    .data(data)
                    .apply { if (size != null) size(size) }
                    .listener(onCancel = { failed = true })
                    .build()
            }
            ListImage(model, contentScale, Modifier.fillMaxSize(), onState = ::onState)
        }
        if (failed) {
            TextButton(
                onClick = {
                    failed = false
                    usingFallback = false
                    attempt++
                },
                colors = ButtonDefaults.textButtonColors(containerColor = EmakimonoColors.Line),
            ) {
                Text("Retry", color = EmakimonoColors.Paper)
            }
        }
    }
}
