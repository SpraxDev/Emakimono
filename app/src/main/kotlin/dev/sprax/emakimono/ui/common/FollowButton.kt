package dev.sprax.emakimono.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sprax.emakimono.ui.theme.EmakimonoColors

class FollowMenu(val onFollowPublicly: () -> Unit, val onFollowPrivately: () -> Unit, val onUnfollow: () -> Unit)

@Composable
fun FollowButton(followed: Boolean, private: Boolean, onClick: () -> Unit, menu: FollowMenu? = null) {
    val label = followLabel(followed, private)
    if (menu == null) return ToggleButton(followed, label, onClick)
    var open by remember { mutableStateOf(false) }
    Box {
        ToggleButton(followed, label, onClick, onLongClick = { open = true }, onLongClickLabel = "Follow options")
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = EmakimonoColors.Bar) {
            MenuItem("Follow publicly", PersonIcon, { open = false }, menu.onFollowPublicly)
            MenuItem("Follow privately", LockIcon, { open = false }, menu.onFollowPrivately)
            if (followed) MenuItem("Unfollow", CloseIcon, { open = false }, menu.onUnfollow)
        }
    }
}

fun followLabel(followed: Boolean, private: Boolean): String = when {
    !followed -> "Follow"
    private -> "Following privately"
    else -> "Following"
}

@Composable
fun WatchButton(watched: Boolean?, onClick: () -> Unit) =
    ToggleButton(watched == true, if (watched == true) "Watching" else "Watch series", onClick)

@Composable
private fun ToggleButton(
    on: Boolean,
    text: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    Surface(
        shape = CircleShape,
        color = if (on) EmakimonoColors.Paper else Color.Transparent,
        contentColor = if (on) EmakimonoColors.Bar else EmakimonoColors.Paper,
        border = if (on) null else BorderStroke(1.dp, EmakimonoColors.Paper),
        modifier = Modifier.height(34.dp).minimumInteractiveComponentSize(),
    ) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Row(
                Modifier
                    .combinedClickable(
                        role = Role.Button,
                        onLongClickLabel = onLongClickLabel,
                        onLongClick = onLongClick,
                        onClick = onClick,
                    )
                    .defaultMinSize(ButtonDefaults.MinWidth, ButtonDefaults.MinHeight)
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text, fontSize = 13.sp)
            }
        }
    }
}
