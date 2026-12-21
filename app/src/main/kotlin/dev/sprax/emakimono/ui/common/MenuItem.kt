package dev.sprax.emakimono.ui.common

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import dev.sprax.emakimono.ui.theme.EmakimonoColors

@Composable
fun MenuItem(text: String, onDismiss: () -> Unit, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, color = EmakimonoColors.Paper) },
        onClick = {
            onDismiss()
            onClick()
        },
    )
}
