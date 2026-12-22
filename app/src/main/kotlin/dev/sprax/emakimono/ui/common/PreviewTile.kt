package dev.sprax.emakimono.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.ui.theme.EmakimonoColors

data class PreviewUi(val id: Long, val imageUrl: String, val liked: Boolean)

fun Work.toPreview(): PreviewUi? = pages.firstOrNull()?.let { PreviewUi(id, it.squareUrl, isBookmarked) }

@Composable
fun PreviewTile(
    imageUrl: String,
    liked: Boolean,
    onOpen: () -> Unit,
    onToggleLike: () -> Unit,
    modifier: Modifier = Modifier,
    shownNow: Boolean = false,
) {
    val outline = if (shownNow) Modifier.border(2.dp, EmakimonoColors.Paper) else Modifier
    Box(modifier.aspectRatio(1f).background(EmakimonoColors.Bar).then(outline)) {
        RetryImage(
            url = imageUrl,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().clickable(enabled = !shownNow, onClick = onOpen),
        )
        HeartButton(liked, onToggleLike, Modifier.align(Alignment.BottomEnd))
    }
}
