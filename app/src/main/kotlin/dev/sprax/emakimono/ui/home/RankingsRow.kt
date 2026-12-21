package dev.sprax.emakimono.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sprax.emakimono.ui.common.PreloadAhead
import dev.sprax.emakimono.ui.common.PreviewTile
import dev.sprax.emakimono.ui.common.PreviewUi
import dev.sprax.emakimono.ui.common.lastVisibleIndex
import dev.sprax.emakimono.ui.theme.EmakimonoColors

@Composable
fun RankingsRow(
    works: List<PreviewUi>,
    onSeeAll: () -> Unit,
    onOpen: (workId: Long) -> Unit,
    onToggleLike: (workId: Long) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Today's rankings",
                color = EmakimonoColors.Paper,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onSeeAll) { Text("See all") }
        }
        val rowState = rememberLazyListState()
        PreloadAhead(works, columns = 1, rowState::lastVisibleIndex) { listOf(it.imageUrl) }
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(works, key = { it.id }) { work ->
                PreviewTile(
                    imageUrl = work.imageUrl,
                    liked = work.liked,
                    onOpen = { onOpen(work.id) },
                    onToggleLike = { onToggleLike(work.id) },
                    modifier = Modifier.size(120.dp),
                )
            }
        }
    }
}
