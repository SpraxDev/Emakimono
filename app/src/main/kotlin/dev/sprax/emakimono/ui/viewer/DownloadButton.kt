package dev.sprax.emakimono.ui.viewer

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import dev.sprax.emakimono.data.settings.LocalSettings
import dev.sprax.emakimono.ui.common.DownloadIcon
import dev.sprax.emakimono.ui.common.DownloadsIcon
import dev.sprax.emakimono.ui.common.ImageIcon
import dev.sprax.emakimono.ui.common.ImagesIcon
import dev.sprax.emakimono.ui.common.MenuItem
import dev.sprax.emakimono.ui.common.RetryIcon
import dev.sprax.emakimono.ui.common.icon
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import kotlinx.coroutines.launch

class DownloadActions(
    val shownPage: () -> Int,
    val onDownload: (pages: List<Int>?) -> Unit,
    val onDownloadAgain: () -> Unit,
    val onShowInDownloads: () -> Unit,
    val onOpenSaved: (uri: String) -> Unit,
    val onCheckSaved: () -> Unit,
)

@Composable
fun DownloadButton(state: WorkDownload, pageCount: Int, actions: DownloadActions) {
    var open by remember { mutableStateOf(false) }
    var pageAtOpen by remember { mutableIntStateOf(0) }
    var stateAtOpen by remember { mutableStateOf(state) }
    val close = { open = false }
    Box {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable {
                    if (state == WorkDownload.None && pageCount <= 1) {
                        actions.onDownload(null)
                    } else {
                        actions.onCheckSaved()
                        pageAtOpen = actions.shownPage()
                        stateAtOpen = state
                        open = true
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (state is WorkDownload.Active) ProgressRing(state)
            Icon(
                imageVector = if (state is WorkDownload.Saved) CheckIcon else DownloadIcon,
                contentDescription = state.description(),
                tint = EmakimonoColors.Paper,
                modifier = Modifier.size(if (state is WorkDownload.Active) 20.dp else 26.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = close, containerColor = EmakimonoColors.Bar) {
            when (val shown = stateAtOpen) {
                WorkDownload.None -> {
                    MenuItem("This image", ImageIcon, close) { actions.onDownload(listOf(pageAtOpen)) }
                    MenuItem("All $pageCount images", ImagesIcon, close) { actions.onDownload(null) }
                }
                is WorkDownload.Active -> {
                    if (shown.failed) MenuItem("Retry", RetryIcon, close) { actions.onDownload(null) }
                    MenuItem("Show in Downloads", DownloadsIcon, close, actions.onShowInDownloads)
                }
                is WorkDownload.Saved -> {
                    MenuItem("Open saved file", ImageIcon, close) { actions.onOpenSaved(shown.firstUri) }
                    MenuItem("Download again", DownloadIcon, close, actions.onDownloadAgain)
                }
            }
        }
    }
}

private fun WorkDownload.description() = when (this) {
    WorkDownload.None -> "Download"
    is WorkDownload.Active -> when {
        failed -> "Download failed"
        converting -> "Converting"
        else -> "Downloading"
    }
    is WorkDownload.Saved -> "Saved"
}

@Composable
private fun ProgressRing(state: WorkDownload.Active) {
    Canvas(Modifier.size(36.dp)) {
        val stroke = Stroke(width = 2.5.dp.toPx())
        if (state.failed) {
            drawArc(EmakimonoColors.Fault, 0f, 360f, useCenter = false, style = stroke)
        } else {
            drawArc(EmakimonoColors.Line, 0f, 360f, useCenter = false, style = stroke)
            drawArc(EmakimonoColors.Paper, -90f, 360f * state.progress, useCenter = false, style = stroke)
        }
    }
}

@Composable
fun rememberAskNotificationsOnce(settings: LocalSettings): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return remember(settings, launcher) {
        var asking = false
        fun ask() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || asking) return
            if (NotificationManagerCompat.from(context).areNotificationsEnabled()) return
            asking = true
            scope.launch {
                if (settings.notificationAsked()) return@launch
                settings.setNotificationAsked()
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        ::ask
    }
}

fun openSavedFile(context: Context, uri: String, onNoApp: () -> Unit) {
    val content = uri.toUri()
    val view = Intent(Intent.ACTION_VIEW)
        .setDataAndType(content, context.contentResolver.getType(content) ?: "image/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(view)
    } catch (_: ActivityNotFoundException) {
        onNoApp()
    }
}

private val CheckIcon = icon("Check", "M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z")
