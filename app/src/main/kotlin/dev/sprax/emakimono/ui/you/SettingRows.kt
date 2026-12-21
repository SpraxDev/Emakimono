package dev.sprax.emakimono.ui.you

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.sprax.emakimono.download.formatSize
import dev.sprax.emakimono.ui.common.icon
import dev.sprax.emakimono.ui.common.RightChevron
import dev.sprax.emakimono.ui.common.DropDownIcon
import dev.sprax.emakimono.ui.theme.EmakimonoColors


internal val OutwardGlyph = icon("Outward", "M9,5v2h6.59L4,18.59 5.41,20 17,8.41V15h2V5z")


@Composable
fun GroupHeading(text: String, first: Boolean = false) {
    if (!first) Hairline()
    Text(
        text = text,
        color = EmakimonoColors.Dim,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = if (first) 12.dp else 24.dp),
    )
}

@Composable
fun Hairline() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(EmakimonoColors.Line))
}

@Composable
fun PageRow(label: String, onOpen: () -> Unit) {
    RowContent(label, "", null, Modifier.clickable(onClickLabel = "Open", role = Role.Button, onClick = onOpen), RightChevron)
}

@Composable
fun <T> ChoiceSettingRow(
    label: String,
    choices: List<T>,
    selected: T,
    choiceLabel: (T) -> String,
    onChoose: (T) -> Unit,
    note: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        RowContent(label, choiceLabel(selected), note, Modifier.clickable(onClickLabel = "Choose", role = Role.Button) { open = true }, DropDownIcon)
        MenuAtRowEnd(open, onDismiss = { open = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = choiceLabel(choice),
                            color = EmakimonoColors.Paper,
                            fontWeight = if (choice == selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        open = false
                        onChoose(choice)
                    },
                    modifier = Modifier.semantics { this.selected = choice == selected },
                )
            }
        }
    }
}

@Composable
fun CacheInUseRow(use: Long?, available: Boolean, onClear: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(available) { if (!available) asking = false }
    val size = use?.let(::formatSize) ?: "…"
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text("Cache in use", color = EmakimonoColors.Paper, fontSize = 16.sp)
            Text(size, color = EmakimonoColors.Dim, fontSize = 13.sp, lineHeight = 16.sp)
            if (!available) Text("Available when no download is running", color = EmakimonoColors.Dim, fontSize = 13.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(12.dp))
        Box {
            ActionButton("Clear", enabled = available && use != null && use > 0, onClick = { asking = true })
            Box(Modifier.align(Alignment.BottomEnd)) {
                DropdownMenu(expanded = asking && available, onDismissRequest = { asking = false }, containerColor = EmakimonoColors.Bar) {
                    Text(
                        text = "Clear $size of cached images?",
                        color = EmakimonoColors.Dim,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    DropdownMenuItem(
                        text = { Text("Clear cache", color = EmakimonoColors.Paper) },
                        onClick = {
                            asking = false
                            onClear()
                        },
                    )
                    DropdownMenuItem(text = { Text("Cancel", color = EmakimonoColors.Paper) }, onClick = { asking = false })
                }
            }
        }
    }
}

@Composable
fun ActionButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        border = BorderStroke(1.dp, if (enabled) EmakimonoColors.Dim else EmakimonoColors.Line),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = EmakimonoColors.Paper,
            disabledContentColor = EmakimonoColors.Dim.copy(alpha = 0.6f),
        ),
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier.height(36.dp),
    ) {
        Text(text, fontSize = 14.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
fun OpenLinksRow(onNoSettingsPage: () -> Unit) {
    val context = LocalContext.current
    val note = openLinksNote(Build.VERSION.SDK_INT)
    var allowed by remember { mutableStateOf<Boolean?>(null) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = readLinksAllowed(context) }
    }
    RowContent(
        "Open Pixiv links",
        when (allowed) {
            true -> "Allowed"
            false -> "Not allowed"
            null -> ""
        },
        note,
        Modifier.clickable(onClickLabel = "Open Android settings", role = Role.Button) {
            try {
                context.startActivity(linkSettingsIntent(context))
            } catch (_: ActivityNotFoundException) {
                onNoSettingsPage()
            }
        },
        OutwardGlyph,
    )
}

fun openLinksNote(sdk: Int): String = if (sdk >= Build.VERSION_CODES.S) {
    "Android asks you to allow this once: choose Add link, then tick both pixiv.net entries"
} else {
    "Android asks you to allow this once: choose Open by default (under Advanced), then set Open supported links to Open in this app"
}

@RequiresApi(Build.VERSION_CODES.S)
private fun readLinksAllowed(context: Context): Boolean {
    val state = context.getSystemService(DomainVerificationManager::class.java)
        ?.getDomainVerificationUserState(context.packageName) ?: return false
    return linksAllowed(state.isLinkHandlingAllowed, state.hostToStateMap)
}

@SuppressLint("InlinedApi")
fun linksAllowed(linkHandlingAllowed: Boolean, hostStates: Map<String, Int>): Boolean =
    linkHandlingAllowed && hostStates["www.pixiv.net"].let {
        it == DomainVerificationUserState.DOMAIN_STATE_SELECTED || it == DomainVerificationUserState.DOMAIN_STATE_VERIFIED
    }

private fun linkSettingsIntent(context: Context): Intent {
    val app = Uri.fromParts("package", context.packageName, null)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, app)
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)
    }
}

// A zero-size anchor at the row's bottom end: the menu opens under the value instead of over the labels below.
@Composable
private fun BoxScope.MenuAtRowEnd(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp)) {
        DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = EmakimonoColors.Bar, content = content)
    }
}

@Composable
fun RowContent(
    label: String,
    value: String,
    note: String?,
    modifier: Modifier,
    glyph: ImageVector?,
    labelColor: Color = EmakimonoColors.Paper,
    fontSize: TextUnit = 16.sp,
    minHeight: Dp = 56.dp,
) {
    Column(
        modifier.fillMaxWidth().heightIn(min = minHeight).padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = label, color = labelColor, fontSize = fontSize, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(16.dp))
            Text(
                text = value,
                color = EmakimonoColors.Dim,
                fontSize = fontSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
            Box(Modifier.padding(start = 4.dp).size(24.dp), contentAlignment = Alignment.Center) {
                if (glyph != null) Icon(glyph, contentDescription = null, tint = EmakimonoColors.Dim, modifier = Modifier.size(20.dp))
            }
        }
        if (note != null) Text(note, color = EmakimonoColors.Dim, fontSize = 13.sp, lineHeight = 16.sp, modifier = Modifier.padding(end = 28.dp))
    }
}
