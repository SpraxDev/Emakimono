package dev.sprax.emakimono.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.model.Tag
import dev.sprax.emakimono.ui.common.PreloadAhead
import dev.sprax.emakimono.ui.common.PreviewTile
import dev.sprax.emakimono.ui.common.TileUi
import dev.sprax.emakimono.ui.common.WorkTile
import dev.sprax.emakimono.ui.common.icon
import dev.sprax.emakimono.ui.common.lastVisibleIndex
import dev.sprax.emakimono.ui.common.showsAppendFooter
import dev.sprax.emakimono.ui.common.AppendFooter
import dev.sprax.emakimono.ui.common.RightChevron
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val RELATED_COLUMNS = 2
private const val RELATED_ROW = "related-"

class DetailsActions(
    val onRequest: () -> Unit,
    val onRetryMoreFrom: () -> Unit,
    val onRetryRelated: () -> Unit,
    val onLoadMoreRelated: () -> Unit,
    val onOpen: (feedKey: String, workId: Long) -> Unit,
    val onToggleLike: (workId: Long) -> Unit,
    val onOpenArtist: () -> Unit,
    val onOpenSeries: () -> Unit,
    val onOpenTag: (Tag) -> Unit,
)

private val LineBreak = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
private val HtmlTag = Regex("<[^>]*>")
private val Entity = Regex("&(#[xX][0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos|nbsp);")

fun captionToText(html: String): String = html
    .replace(LineBreak, "\n")
    .replace(HtmlTag, "")
    .replace(Entity) { decodeEntity(it.groupValues[1]) ?: it.value }
    .trim()

private fun decodeEntity(name: String): String? = when (name) {
    "amp" -> "&"
    "lt" -> "<"
    "gt" -> ">"
    "quot" -> "\""
    "apos" -> "'"
    "nbsp" -> " "
    else -> codePoint(name)?.let { String(Character.toChars(it)) }
}

private fun codePoint(name: String): Int? {
    val code = if (name[1] == 'x' || name[1] == 'X') name.drop(2).toIntOrNull(16) else name.drop(1).toIntOrNull()
    return code?.takeIf { Character.isValidCodePoint(it) }
}

private val DateFormat = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

fun formatDate(iso: String): String = runCatching { OffsetDateTime.parse(iso).format(DateFormat) }.getOrDefault("")

fun shouldRequestDetails(
    scrolled: Boolean,
    endVisible: Boolean,
    lastVisibleIndex: Int,
    lastVisibleBottom: Int,
    viewportHeight: Int,
    pageCount: Int,
    averagePageHeight: Int,
): Boolean {
    if (!scrolled) return endVisible
    if (lastVisibleIndex >= pageCount) return true
    val pagesBelow = pageCount - 1 - lastVisibleIndex
    val distanceToDetails = lastVisibleBottom - viewportHeight + pagesBelow * averagePageHeight
    return distanceToDetails < viewportHeight
}

fun tagLineSticks(tagRowIndex: Int, lastVisibleIndex: Int, tagRowBottom: Int?, viewportEnd: Int): Boolean = when {
    lastVisibleIndex < 0 -> false
    tagRowBottom != null -> tagRowBottom > viewportEnd
    else -> lastVisibleIndex < tagRowIndex
}

// Read inside the item: a state read in the list's content block would feed the list's layout back into itself.
fun LazyListScope.tagRow(tags: List<Tag>, covered: () -> Boolean, onClick: () -> Unit) {
    item(key = "tag-row") {
        val hidden = if (covered()) Modifier.clearAndSetSemantics {} else Modifier
        TagLine(tags, onClick, hidden)
    }
}

@Composable
fun FixedTagLine(tags: List<Tag>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TagLine(tags, onClick, modifier.background(EmakimonoColors.Wall))
}

const val DETAILS_PENDING = "details-pending"

fun LazyListScope.workDetails(
    work: ViewerWork,
    details: WorkDetailsUi?,
    actions: DetailsActions,
) {
    item(key = "title") { Title(work.title) }
    if (work.tags.isNotEmpty()) item(key = "tags") { TagCloud(work.tags, actions.onOpenTag) }
    item(key = "description") { Description(work.caption) }
    item(key = "meta") { Meta(work.createDate, work.likeCount) }
    work.seriesTitle?.let { title ->
        item(key = "series") { SeriesRow(title, details?.series, actions) }
    }
    if (details == null) {
        // Keeps the list scrollable up to the point where the details get requested.
        item(key = DETAILS_PENDING) { Spacer(Modifier.fillParentMaxHeight()) }
        return
    }
    moreFromSection(work, details, actions)
    relatedSection(details, actions)
}

private fun LazyListScope.moreFromSection(work: ViewerWork, details: WorkDetailsUi, actions: DetailsActions) {
    val load = details.moreFromLoad
    if (load == LoadState.Idle && details.moreFrom.isEmpty()) return
    item(key = "more-from-heading") { MoreFromHeading(work.artistName, actions.onOpenArtist) }
    item(key = "more-from") {
        when {
            details.moreFrom.isNotEmpty() -> PreviewRow(work.id, details, actions)
            load is LoadState.Failed -> SectionFailure("Couldn't load", actions.onRetryMoreFrom)
            else -> SectionSpinner()
        }
    }
}

private fun LazyListScope.relatedSection(details: WorkDetailsUi, actions: DetailsActions) {
    val load = details.relatedLoad
    if (load == LoadState.Idle && details.related.isEmpty()) return
    item(key = "related-heading") { SectionHeading("Related works") }
    when {
        details.related.isNotEmpty() -> {
            relatedRows(details, actions)
            relatedFooter(details, actions.onLoadMoreRelated)
        }
        load is LoadState.Failed -> item(key = "related-status") { SectionFailure("Couldn't load", actions.onRetryRelated) }
        else -> item(key = "related-status") { SectionSpinner() }
    }
}

@Composable
fun PreloadRelated(listState: LazyListState, related: List<TileUi>) {
    PreloadAhead(related, RELATED_COLUMNS, { listState.lastVisibleRelated(related) }) { listOf(it.imageUrl) }
}

private fun LazyListState.lastVisibleRelated(related: List<TileUi>): Int? {
    val keys = layoutInfo.visibleItemsInfo.map { it.key }
    val lastRowId = keys.mapNotNull { (it as? String)?.removePrefix(RELATED_ROW)?.toLongOrNull() }.lastOrNull()
    return when {
        lastRowId != null -> related.indexOfFirst { it.id == lastRowId } + RELATED_COLUMNS - 1
        "related-heading" in keys -> -1
        else -> null
    }
}

private fun LazyListScope.relatedRows(details: WorkDetailsUi, actions: DetailsActions) {
    items(details.related.chunked(RELATED_COLUMNS), key = { "$RELATED_ROW${it.first().id}" }) { row ->
        Row(
            Modifier.fillMaxWidth().padding(bottom = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Top,
        ) {
            row.forEach { tile ->
                WorkTile(
                    tile,
                    onOpen = { actions.onOpen(details.relatedFeedKey, tile.id) },
                    onToggleLike = { actions.onToggleLike(tile.id) },
                    modifier = Modifier.weight(1f),
                )
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

private fun LazyListScope.relatedFooter(details: WorkDetailsUi, onLoadMore: () -> Unit) {
    if (showsAppendFooter(details.relatedAppend, details.relatedStalled)) {
        item(key = "related-footer") { AppendFooter(details.relatedAppend, onLoadMore) }
    }
}

@Composable
private fun TagLine(tags: List<Tag>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Show details", onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = tags.joinToString("   ") { it.display },
            color = EmakimonoColors.Dim,
            fontSize = 13.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            modifier = Modifier.weight(1f),
        )
        Icon(DownChevron, contentDescription = "Show details", tint = EmakimonoColors.Paper, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun Title(title: String) {
    Text(
        text = title,
        color = EmakimonoColors.Paper,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

@Composable
private fun TagCloud(tags: List<Tag>, onOpenTag: (Tag) -> Unit) {
    val shape = RoundedCornerShape(4.dp)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        tags.forEach { tag ->
            Text(
                text = tag.display,
                color = EmakimonoColors.Paper,
                fontSize = 13.sp,
                modifier = Modifier
                    .clip(shape)
                    .background(EmakimonoColors.Bar, shape)
                    .clickable(onClickLabel = "Search tag") { onOpenTag(tag) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun Description(caption: String) {
    val text = captionToText(caption)
    if (text.isEmpty()) return
    Text(
        text = text,
        color = EmakimonoColors.Paper,
        fontSize = 14.sp,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun Meta(createDate: String, likeCount: Int) {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(formatDate(createDate), color = EmakimonoColors.Dim, fontSize = 13.sp)
        Text(if (likeCount == 1) "1 like" else "$likeCount likes", color = EmakimonoColors.Dim, fontSize = 13.sp)
    }
}

@Composable
private fun SeriesRow(title: String, place: SeriesPlaceUi?, actions: DetailsActions) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = "Open series", onClick = actions.onOpenSeries)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Series", color = EmakimonoColors.Dim, fontSize = 12.sp)
                Text(
                    text = title,
                    color = EmakimonoColors.Paper,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(RightChevron, contentDescription = null, tint = EmakimonoColors.Paper, modifier = Modifier.padding(start = 8.dp))
        }
        if (place != null) SeriesNeighbours(place, actions)
    }
}

@Composable
private fun SeriesNeighbours(place: SeriesPlaceUi, actions: DetailsActions) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Part ${place.part}", color = EmakimonoColors.Dim, fontSize = 13.sp, modifier = Modifier.weight(1f))
        place.previousId?.let { id -> TextButton(onClick = { actions.onOpen(place.feedKey, id) }) { Text("Previous") } }
        place.nextId?.let { id -> TextButton(onClick = { actions.onOpen(place.feedKey, id) }) { Text("Next") } }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        color = EmakimonoColors.Paper,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun MoreFromHeading(artistName: String, onSeeAll: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SectionHeading("More from $artistName") }
        TextButton(onClick = onSeeAll, modifier = Modifier.padding(top = 12.dp, end = 4.dp)) { Text("See all") }
    }
}

@Composable
private fun PreviewRow(shownWorkId: Long, details: WorkDetailsUi, actions: DetailsActions) {
    val rowState = rememberLazyListState()
    PreloadAhead(details.moreFrom, columns = 1, rowState::lastVisibleIndex) { listOf(it.imageUrl) }
    LazyRow(
        state = rowState,
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(details.moreFrom, key = { it.id }) { preview ->
            PreviewTile(
                imageUrl = preview.imageUrl,
                liked = preview.liked,
                onOpen = { actions.onOpen(details.moreFromFeedKey, preview.id) },
                onToggleLike = { actions.onToggleLike(preview.id) },
                modifier = Modifier.size(112.dp),
                shownNow = preview.id == shownWorkId,
            )
        }
    }
}

@Composable
private fun SectionSpinner() {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun SectionFailure(text: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = EmakimonoColors.Paper)
        TextButton(onClick = onRetry) { Text("Try again") }
    }
}

private val DownChevron = icon("DownChevron", "M7.41,8.59L12,13.17l4.59,-4.58L18,10l-6,6 -6,-6 1.41,-1.41z")
