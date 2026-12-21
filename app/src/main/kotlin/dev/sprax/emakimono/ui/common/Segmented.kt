package dev.sprax.emakimono.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sprax.emakimono.ui.theme.EmakimonoColors

@Composable
fun WordTabs(words: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        words.forEachIndexed { index, word ->
            val isSelected = index == selected
            Text(
                text = word,
                color = if (isSelected) EmakimonoColors.Paper else EmakimonoColors.Dim,
                fontSize = 16.sp,
                fontWeight = if (isSelected) FontWeight.Black else FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier
                    .selectable(selected = isSelected, role = Role.Tab) { onSelect(index) }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
fun TwoWaySwitch(left: String, right: String, rightSelected: Boolean, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(Modifier.height(36.dp).clip(shape).background(EmakimonoColors.Bar, shape).padding(3.dp)) {
        SwitchSide(left, selected = !rightSelected) { onChange(false) }
        SwitchSide(right, selected = rightSelected) { onChange(true) }
    }
}

@Composable
private fun SwitchSide(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Text(
        text = text,
        color = if (selected) EmakimonoColors.Paper else EmakimonoColors.Dim,
        fontSize = 14.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) EmakimonoColors.Line else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 5.dp),
    )
}
