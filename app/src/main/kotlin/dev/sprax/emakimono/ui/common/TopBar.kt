package dev.sprax.emakimono.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sprax.emakimono.ui.theme.EmakimonoColors

@Composable
fun TopBar(
    title: String,
    onBack: () -> Unit,
    onTitleClick: (() -> Unit)? = null,
) {
    TopBar(onBack, title = {
        TopBarTitle(title, Modifier.weight(1f).then(if (onTitleClick == null) Modifier else Modifier.clickable(onClick = onTitleClick)))
    })
}

@Composable
fun TopBar(onBack: () -> Unit, title: @Composable RowScope.() -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(EmakimonoColors.Bar)
            .statusBarsPadding()
            .height(56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(BackArrow, contentDescription = "Back", tint = EmakimonoColors.Paper)
        }
        title()
        actions()
    }
}

@Composable
fun TopBarTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        color = EmakimonoColors.Paper,
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 12.dp),
    )
}

private val BackArrow = icon("BackArrow", "M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20v-2z")
