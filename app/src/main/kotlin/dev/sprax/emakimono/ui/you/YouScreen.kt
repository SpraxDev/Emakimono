package dev.sprax.emakimono.ui.you

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sprax.emakimono.ui.common.OutwardGlyph
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import dev.sprax.emakimono.ui.viewer.openInBrowser
import dev.sprax.emakimono.update.REPOSITORY_URL
import dev.sprax.emakimono.update.releasePageUrl

@Composable
fun YouScreen(
    viewModel: YouViewModel,
    name: String,
    onOpenFollowing: () -> Unit,
    onOpenSettings: () -> Unit,
    onLogOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val availableVersion by viewModel.availableVersion.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val browse = { url: String -> openInBrowser(context, url) { viewModel.showMessage("No app can open this link") } }
    LaunchedEffect(availableVersion) { viewModel.markUpdateSeen() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshUpdateStatus() }
    Scaffold(modifier = modifier) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                Text("You", color = EmakimonoColors.Paper, fontSize = 16.sp, fontWeight = FontWeight.Black)
            }
            Text(
                text = name,
                color = EmakimonoColors.Paper,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            )
            availableVersion?.let { version -> UpdateBanner(version) { browse(releasePageUrl(version)) } }
            PageRow("Following", onOpenFollowing)
            PageRow("Settings", onOpenSettings)
            LogOutRow(name, onLogOut)
            Spacer(Modifier.height(16.dp))
            Hairline()
            About(viewModel, onOpenSource = { browse(REPOSITORY_URL) })
        }
    }
}

@Composable
private fun UpdateBanner(version: String, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(EmakimonoColors.Paper, shape)
            .clickable(onClickLabel = "Open the release page", role = Role.Button, onClick = onOpen)
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Version $version is available",
            color = EmakimonoColors.Bar,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        Icon(OutwardGlyph, contentDescription = null, tint = EmakimonoColors.Bar, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun LogOutRow(name: String, onLogOut: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    Box {
        RowContent("Log out", "", null, Modifier.clickable(role = Role.Button) { asking = true }, glyph = null)
        DropdownMenu(
            expanded = asking,
            onDismissRequest = { asking = false },
            offset = DpOffset(16.dp, 0.dp),
            containerColor = EmakimonoColors.Bar,
        ) {
            Text(
                text = "Log out of $name?",
                color = EmakimonoColors.Dim,
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            DropdownMenuItem(
                text = { Text("Log out", color = EmakimonoColors.Paper) },
                onClick = {
                    asking = false
                    onLogOut()
                },
            )
            DropdownMenuItem(text = { Text("Cancel", color = EmakimonoColors.Paper) }, onClick = { asking = false })
        }
    }
}

@Composable
private fun About(viewModel: YouViewModel, onOpenSource: () -> Unit) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).semantics(mergeDescendants = true) {}) {
        Text("Emakimono ${viewModel.version}", color = EmakimonoColors.Dim, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text("Unofficial app for Pixiv.", color = EmakimonoColors.Dim, fontSize = 13.sp)
    }
    UpdatesRow(viewModel)
    RowContent(
        "Source code",
        "",
        null,
        Modifier.clickable(onClickLabel = "Open in the browser", role = Role.Button, onClick = onOpenSource),
        OutwardGlyph,
        labelColor = EmakimonoColors.Dim,
        fontSize = 14.sp,
        minHeight = 48.dp,
    )
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun UpdatesRow(viewModel: YouViewModel) {
    val status by viewModel.updateStatusLine.collectAsStateWithLifecycle()
    val checking by viewModel.checkingForUpdates.collectAsStateWithLifecycle()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text("Updates", color = EmakimonoColors.Dim, fontSize = 14.sp)
            Text(status, color = EmakimonoColors.Dim, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2)
        }
        Spacer(Modifier.width(12.dp))
        ActionButton("Check now", enabled = !checking, onClick = viewModel::checkForUpdates)
    }
}
