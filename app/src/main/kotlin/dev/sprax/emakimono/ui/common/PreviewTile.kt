package dev.sprax.emakimono.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.WorkType
import dev.sprax.emakimono.ui.theme.EmakimonoColors

data class PreviewUi(val id: Long, val imageUrl: String, val animated: Boolean, val liked: Boolean)

fun Work.toPreview(): PreviewUi? = pages.firstOrNull()?.let { PreviewUi(id, it.squareUrl, type == WorkType.Ugoira, isBookmarked) }

@Composable
fun PreviewTile(
    preview: PreviewUi,
    onOpen: () -> Unit,
    onToggleLike: () -> Unit,
    modifier: Modifier = Modifier,
    shownNow: Boolean = false,
) {
    val outline = if (shownNow) Modifier.border(2.dp, EmakimonoColors.Paper) else Modifier
    Box(modifier.aspectRatio(1f).background(EmakimonoColors.Bar).then(outline)) {
        TileImage(preview.id, preview.imageUrl, onOpen.takeUnless { shownNow }, Modifier.fillMaxSize())
        if (preview.animated) AnimatedMark(Modifier.align(Alignment.BottomStart).padding(6.dp))
        HeartButton(preview.liked, onToggleLike, Modifier.align(Alignment.BottomEnd))
    }
}
