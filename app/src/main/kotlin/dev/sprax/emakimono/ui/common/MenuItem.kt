package dev.sprax.emakimono.ui.common

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import dev.sprax.emakimono.ui.theme.EmakimonoColors

@Composable
fun MenuItem(text: String, icon: ImageVector, onDismiss: () -> Unit, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, color = EmakimonoColors.Paper) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = EmakimonoColors.Dim) },
        onClick = {
            onDismiss()
            onClick()
        },
    )
}
