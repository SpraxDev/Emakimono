package dev.sprax.emakimono.ui.common

import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.WorkType

data class TileUi(
    val id: Long,
    val imageUrl: String,
    val aspectRatio: Float,
    val badge: String?,
    val liked: Boolean,
)

fun Work.toTile(): TileUi? {
    val firstPage = pages.firstOrNull() ?: return null
    return TileUi(id, firstPage.mediumUrl, aspectRatio(), badge(), isBookmarked)
}

private fun Work.aspectRatio(): Float =
    if (width <= 0 || height <= 0) 1f else (width.toFloat() / height).coerceIn(0.5f, 2f)

private fun Work.badge(): String? = when {
    type == WorkType.Ugoira -> "Animated"
    seriesId != null -> "Series"
    pages.size > 1 -> "${pages.size} images"
    else -> null
}
