package dev.sprax.emakimono.ui.common

import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.WorkType

data class TileUi(
    val id: Long,
    val imageUrl: String,
    val aspectRatio: Float,
    val badge: String?,
    val animated: Boolean,
    val liked: Boolean,
)

fun Work.toTile(): TileUi? {
    val firstPage = pages.firstOrNull() ?: return null
    return TileUi(id, firstPage.mediumUrl, aspectRatio(), badge(), type == WorkType.Ugoira, isBookmarked)
}

private fun Work.aspectRatio(): Float =
    if (width <= 0 || height <= 0) 1f else (width.toFloat() / height).coerceIn(0.5f, 2f)

private fun Work.badge(): String? = when {
    seriesId != null -> "Series"
    pages.size > 1 -> "${pages.size} images"
    else -> null
}
