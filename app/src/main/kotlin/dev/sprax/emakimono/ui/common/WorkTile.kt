package dev.sprax.emakimono.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sprax.emakimono.ui.theme.EmakimonoColors

@Composable
fun WorkTile(tile: TileUi, onOpen: () -> Unit, onToggleLike: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(tile.aspectRatio)
            .background(EmakimonoColors.Bar),
    ) {
        TileImage(tile.id, tile.imageUrl, onOpen, Modifier.fillMaxSize())
        Row(Modifier.align(Alignment.BottomStart).padding(6.dp), Arrangement.spacedBy(4.dp)) {
            if (tile.animated) AnimatedMark()
            tile.badge?.let { Badge(it) }
        }
        HeartButton(tile.liked, onToggleLike, Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
fun AnimatedMark(modifier: Modifier = Modifier) {
    Box(modifier.size(20.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(PlayIcon, "Animated", Modifier.size(14.dp), EmakimonoColors.Paper)
    }
}

@Composable
private fun Badge(text: String) {
    Text(
        text = text,
        color = EmakimonoColors.Paper,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .background(Color.Black.copy(alpha = 0.6f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
fun HeartButton(liked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier.size(48.dp)) {
        Box(
            Modifier
                .size(28.dp)
                .background(Color.Black.copy(alpha = 0.5f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (liked) FilledHeart else OutlinedHeart,
                contentDescription = if (liked) "Liked" else "Like",
                tint = if (liked) EmakimonoColors.Like else EmakimonoColors.Paper,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private const val HEART_PATH =
    "M12,21.35l-1.45,-1.32C5.4,15.36 2,12.28 2,8.5 2,5.42 4.42,3 7.5,3c1.74,0 3.41,0.81 4.5,2.09" +
        "C13.09,3.81 14.76,3 16.5,3 19.58,3 22,5.42 22,8.5c0,3.78 -3.4,6.86 -8.55,11.54L12,21.35z"

private fun heart(name: String, filled: Boolean) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(
        pathData = addPathNodes(HEART_PATH),
        fill = if (filled) SolidColor(Color.Black) else null,
        stroke = if (filled) null else SolidColor(Color.Black),
        strokeLineWidth = 2f,
    )
    .build()

internal val FilledHeart = heart("FilledHeart", filled = true)
internal val OutlinedHeart = heart("OutlinedHeart", filled = false)
