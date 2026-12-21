package dev.sprax.emakimono.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sprax.emakimono.ui.common.icon
import dev.sprax.emakimono.ui.theme.EmakimonoColors

val BOTTOM_BAR_HEIGHT = 64.dp

private class BarItem(val route: Any, val label: String, val icon: ImageVector)

@Composable
fun BottomBar(selected: Any, downloadsBadge: String?, updateDot: Boolean, onSelect: (Any) -> Unit) {
    Column(Modifier.fillMaxWidth().background(EmakimonoColors.Bar).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(EmakimonoColors.Line))
        Row(Modifier.fillMaxWidth().height(BOTTOM_BAR_HEIGHT - 1.dp)) {
            barItems.forEach { item ->
                val badge = if (item.route == Downloads) downloadsBadge else null
                val dot = item.route == You && updateDot
                BarButton(item, badge, dot, item.route == selected, { onSelect(item.route) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun BarButton(item: BarItem, badge: String?, dot: Boolean, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val color = if (selected) EmakimonoColors.Paper else EmakimonoColors.Dim
    val description = when {
        badge != null -> "${item.label}, $badge unfinished"
        dot -> "${item.label}, update available"
        else -> item.label
    }
    Column(
        modifier
            .fillMaxHeight()
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = description },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(24.dp)) {
            Icon(item.icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
            if (badge != null) Badge(badge)
            if (dot) Dot()
        }
        Text(
            text = item.label,
            color = color,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(top = 2.dp).clearAndSetSemantics {},
        )
    }
}

@Composable
private fun BoxScope.Badge(text: String) {
    Text(
        text = text,
        color = EmakimonoColors.Paper,
        fontSize = 10.sp,
        lineHeight = 10.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .align(Alignment.TopStart)
            .offset(x = 22.dp, y = (-3).dp)
            .wrapContentSize(Alignment.TopStart, unbounded = true)
            .clearAndSetSemantics {},
    )
}

@Composable
private fun BoxScope.Dot() {
    Box(Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp).size(8.dp).background(EmakimonoColors.Paper, CircleShape))
}

private val HomeIcon = icon("Home", "M12,5.69l5,4.5V18h-2v-6H9v6H7v-7.81l5,-4.5M12,3L2,12h3v8h6v-6h2v6h6v-8h3L12,3z")

private val SearchIcon = icon(
    "Search",
    "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16" +
        "c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5" +
        "S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z",
)

private val LikesIcon = icon(
    "Likes",
    "M16.5,3c-1.74,0 -3.41,0.81 -4.5,2.09C10.91,3.81 9.24,3 7.5,3 4.42,3 2,5.42 2,8.5c0,3.78 3.4,6.86 8.55,11.54" +
        "L12,21.35l1.45,-1.32C18.6,15.36 22,12.28 22,8.5 22,5.42 19.58,3 16.5,3zM12.1,18.55l-0.1,0.1 -0.1,-0.1" +
        "C7.14,14.24 4,11.39 4,8.5 4,6.5 5.5,5 7.5,5c1.54,0 3.04,0.99 3.57,2.36h1.87C13.46,5.99 14.96,5 16.5,5" +
        "c2,0 3.5,1.5 3.5,3.5 0,2.89 -3.14,5.74 -7.9,10.05z",
)

private val DownloadsIcon = icon(
    "Downloads",
    "M18,15v3H6v-3H4v3c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2v-3H18zM17,11l-1.41,-1.41L13,12.17V4h-2v8.17" +
        "L8.41,9.59L7,11l5,5L17,11z",
)

private val YouIcon = icon(
    "You",
    "M12,6c1.1,0 2,0.9 2,2s-0.9,2 -2,2 -2,-0.9 -2,-2 0.9,-2 2,-2m0,10c2.7,0 5.8,1.29 6,2H6c0.23,-0.72 3.31,-2 6,-2" +
        "m0,-12C9.79,4 8,5.79 8,8s1.79,4 4,4 4,-1.79 4,-4 -1.79,-4 -4,-4zm0,10c-2.67,0 -8,1.34 -8,4v2h16v-2" +
        "c0,-2.66 -5.33,-4 -8,-4z",
)

private val barItems = listOf(
    BarItem(Home, "Home", HomeIcon),
    BarItem(Search, "Search", SearchIcon),
    BarItem(Likes, "Likes", LikesIcon),
    BarItem(Downloads, "Downloads", DownloadsIcon),
    BarItem(You, "You", YouIcon),
)
