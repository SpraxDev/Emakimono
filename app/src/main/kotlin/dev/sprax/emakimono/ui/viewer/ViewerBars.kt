package dev.sprax.emakimono.ui.viewer

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import dev.sprax.emakimono.download.formatSize
import dev.sprax.emakimono.ui.common.CloseIcon
import dev.sprax.emakimono.ui.common.DownloadIcon
import dev.sprax.emakimono.ui.common.FilledHeart
import dev.sprax.emakimono.ui.common.FollowButton
import dev.sprax.emakimono.ui.common.FollowMenu
import dev.sprax.emakimono.ui.common.LinkIcon
import dev.sprax.emakimono.ui.common.ListImage
import dev.sprax.emakimono.ui.common.LockIcon
import dev.sprax.emakimono.ui.common.MenuItem
import dev.sprax.emakimono.ui.common.MoreVertical
import dev.sprax.emakimono.ui.common.OutlinedHeart
import dev.sprax.emakimono.ui.common.OutwardGlyph
import dev.sprax.emakimono.ui.common.ShareIcon
import dev.sprax.emakimono.ui.common.TopBar
import dev.sprax.emakimono.ui.common.TopBarTitle
import dev.sprax.emakimono.ui.theme.EmakimonoColors

class WorkActions(
    val onShareLink: () -> Unit,
    val onShareImage: (() -> Unit)?,
    val onShareOriginal: (() -> Unit)?,
    val onShareVideo: (() -> Unit)?,
    val imageSize: Long?,
    val originalSize: Long?,
    val onMenuOpened: () -> Unit,
    val downloadPageLabel: String,
    val onDownloadPage: () -> Unit,
    val onDownloadAll: (() -> Unit)?,
    val onOpenInBrowser: () -> Unit,
    val onToggleLike: () -> Unit,
    val onLikePublicly: () -> Unit,
    val onLikePrivately: () -> Unit,
    val onRemoveLike: () -> Unit,
    val onToggleFollow: () -> Unit,
    val followMenu: FollowMenu,
    val onOpenArtist: () -> Unit,
)

@Composable
fun ViewerTopBar(actions: WorkActions?, onBack: () -> Unit, title: @Composable (Modifier) -> Unit) {
    TopBar(onBack, title = { title(Modifier.weight(1f)) }) {
        if (actions != null) MoreButton(actions)
    }
}

@Composable
fun ViewerTitle(title: String, pageLabel: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TopBarTitle(title, Modifier.weight(1f))
        if (pageLabel != null) {
            Text(pageLabel, color = EmakimonoColors.Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp))
        }
    }
}

@Composable
private fun MoreButton(actions: WorkActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(MoreVertical, contentDescription = "More", tint = EmakimonoColors.Paper)
        }
        WorkMenu(open, { open = false }, actions)
    }
}

@Composable
fun WorkMenu(expanded: Boolean, onDismiss: () -> Unit, actions: WorkActions) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = EmakimonoColors.Bar) {
        MenuItem("Share link", LinkIcon, onDismiss, actions.onShareLink)
        actions.onDownloadAll?.let { MenuItem("Download all images", DownloadIcon, onDismiss, it) }
        MenuItem("Open in browser", OutwardGlyph, onDismiss, actions.onOpenInBrowser)
    }
}

@Composable
fun ImageMenu(expanded: Boolean, onDismiss: () -> Unit, actions: WorkActions) {
    if (expanded) LaunchedEffect(Unit) { actions.onMenuOpened() }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = EmakimonoColors.Bar) {
        actions.onShareImage?.let { MenuItem(withSize("Share image", actions.imageSize), ShareIcon, onDismiss, it) }
        actions.onShareOriginal?.let { MenuItem(withSize("Share original", actions.originalSize), ShareIcon, onDismiss, it) }
        actions.onShareVideo?.let { MenuItem("Share video", ShareIcon, onDismiss, it) }
        MenuItem(actions.downloadPageLabel, DownloadIcon, onDismiss, actions.onDownloadPage)
    }
}

private fun withSize(text: String, bytes: Long?) = if (bytes == null) text else "$text (${formatSize(bytes)})"

val VIEWER_BAR_HEIGHT = 64.dp

@Composable
fun ViewerBottomBar(work: ViewerWork?, actions: WorkActions?, download: WorkDownload, downloadActions: DownloadActions?) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(EmakimonoColors.Bar)
            .navigationBarsPadding()
            .height(VIEWER_BAR_HEIGHT)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (work == null || actions == null || downloadActions == null) return@Row
        Row(
            Modifier.weight(1f).clickable(onClick = actions.onOpenArtist).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ListImage(
                model = work.artistAvatarUrl,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(36.dp).clip(CircleShape).background(EmakimonoColors.Line),
            )
            Text(
                text = work.artistName,
                color = EmakimonoColors.Paper,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp),
            )
        }
        FollowButton(work.followed, work.followPrivate, actions.onToggleFollow, actions.followMenu)
        Spacer(Modifier.size(4.dp))
        DownloadButton(download, work.pages.size, downloadActions)
        LikeButton(work.liked, work.liked && work.likePrivate, actions)
    }
}

@Composable
private fun LikeButton(liked: Boolean, private: Boolean, actions: WorkActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier
                .size(56.dp)
                .clip(CircleShape)
                .combinedClickable(
                    onClickLabel = if (liked) "Remove like" else "Like",
                    onLongClickLabel = "Like options",
                    onLongClick = { open = true },
                    onClick = actions.onToggleLike,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (liked) FilledHeart else OutlinedHeart,
                contentDescription = if (liked) "Liked" else "Like",
                tint = if (liked) EmakimonoColors.Like else EmakimonoColors.Paper,
                modifier = Modifier.size(32.dp),
            )
            if (private) {
                Icon(
                    imageVector = LockIcon,
                    contentDescription = "Private",
                    tint = EmakimonoColors.Paper,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 9.dp, bottom = 10.dp).size(14.dp),
                )
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = EmakimonoColors.Bar) {
            MenuItem("Like publicly", OutlinedHeart, { open = false }, actions.onLikePublicly)
            MenuItem("Like privately", LockIcon, { open = false }, actions.onLikePrivately)
            if (liked) MenuItem("Remove like", CloseIcon, { open = false }, actions.onRemoveLike)
        }
    }
}

fun shareLink(context: Context, url: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
    context.startActivity(Intent.createChooser(send, null))
}

// The selector, a host-less https URI, matches browsers only, not this app's Pixiv link filter.
fun browserIntent(url: String): Intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
    selector = Intent(Intent.ACTION_VIEW, "https://".toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
}

fun openInBrowser(context: Context, url: String, onNoBrowser: () -> Unit) {
    try {
        context.startActivity(browserIntent(url))
    } catch (_: ActivityNotFoundException) {
        onNoBrowser()
    }
}
