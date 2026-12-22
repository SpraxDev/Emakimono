package dev.sprax.emakimono.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImagePainter
import dev.sprax.emakimono.animation.ExportStep
import dev.sprax.emakimono.animation.framesLine
import dev.sprax.emakimono.download.JobState
import dev.sprax.emakimono.download.JobWithPages
import dev.sprax.emakimono.download.PageState
import dev.sprax.emakimono.download.Progress
import dev.sprax.emakimono.download.jobProgress
import dev.sprax.emakimono.ui.common.ListImage
import dev.sprax.emakimono.ui.common.icon
import dev.sprax.emakimono.ui.common.CloseIcon
import dev.sprax.emakimono.ui.theme.EmakimonoColors

data class JobUi(
    val id: Long,
    val title: String,
    val artistName: String,
    val thumbUrl: String,
    val line: String,
    val failed: Boolean,
    val done: Boolean,
    val progress: Float?,
)

fun JobWithPages.toUi(transfers: Map<String, Progress>, exports: Map<Long, ExportStep>) = JobUi(
    id = job.id,
    title = job.title,
    artistName = job.artistName,
    thumbUrl = job.thumbUrl,
    line = line(exports),
    failed = job.state == JobState.Failed,
    done = job.state == JobState.Done,
    progress = if (job.state == JobState.Downloading) jobProgress(this, transfers, exports) else null,
)

private fun JobWithPages.line(exports: Map<Long, ExportStep>): String = when (job.state) {
    JobState.Waiting -> "Waiting"
    JobState.Downloading -> downloadingLine(exports[job.workId])
    JobState.Paused -> "Paused"
    JobState.Failed -> job.error ?: "Download failed"
    JobState.Done -> job.note ?: if (pages.size > 1) "Saved, ${pages.size} images" else "Saved"
}

private fun JobWithPages.downloadingLine(step: ExportStep?): String = when {
    job.pageCount > 1 -> "Image ${currentPage() + 1} of ${job.pageCount}"
    step is ExportStep.Fetching -> framesLine(step.done, step.total)
    step is ExportStep.Converting -> "Converting"
    else -> "Downloading"
}

private fun JobWithPages.currentPage(): Int =
    (pages.firstOrNull { it.state != PageState.Done } ?: pages.lastOrNull())?.page ?: 0

class RowCommands(val onOpen: (JobUi) -> Unit, val onRetry: (Long) -> Unit, val onCancel: (Long) -> Unit)

@Composable
fun JobRow(job: JobUi, loading: Boolean, commands: RowCommands) {
    Row(
        Modifier.fillMaxWidth().height(80.dp).clickable { commands.onOpen(job) }.padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(job.thumbUrl, job.line, loading)
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 4.dp)) {
            OneLine(job.title, EmakimonoColors.Paper, 15, FontWeight.Bold)
            OneLine(job.artistName, EmakimonoColors.Dim, 13, FontWeight.Medium)
            OneLine(job.line, if (job.failed) EmakimonoColors.Fault else EmakimonoColors.Dim, 13, FontWeight.Medium)
            ProgressLine(job.progress)
        }
        if (job.failed) {
            RowButton(RetryIcon, "Retry ${job.title}") { commands.onRetry(job.id) }
            RowButton(CloseIcon, "Remove ${job.title}") { commands.onCancel(job.id) }
        } else if (!job.done) {
            RowButton(CloseIcon, "Cancel ${job.title}") { commands.onCancel(job.id) }
        }
    }
}

@Composable
private fun Thumbnail(url: String, line: String, loading: Boolean) {
    var attempt by remember(url) { mutableIntStateOf(0) }
    var failed by remember(url) { mutableStateOf(false) }
    LaunchedEffect(line) {
        if (failed) attempt++
    }
    val shape = RoundedCornerShape(4.dp)
    Box(Modifier.size(56.dp).clip(shape).background(EmakimonoColors.Bar), contentAlignment = Alignment.Center) {
        key(attempt) {
            ListImage(url, ContentScale.Crop, Modifier.fillMaxSize(), onState = { failed = it is AsyncImagePainter.State.Error })
        }
        if (loading) {
            Box(Modifier.fillMaxSize().background(EmakimonoColors.Bar.copy(alpha = 0.6f)))
            CircularProgressIndicator(Modifier.size(24.dp), color = EmakimonoColors.Paper, strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun OneLine(text: String, color: Color, size: Int, weight: FontWeight) {
    Text(text, color = color, fontSize = size.sp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ProgressLine(progress: Float?) {
    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(2.dp)) {
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxSize(),
                color = EmakimonoColors.Paper,
                trackColor = EmakimonoColors.Line,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

@Composable
private fun RowButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = label, tint = EmakimonoColors.Paper)
    }
}

private val RetryIcon = icon(
    "Retry",
    "M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08" +
        "c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z",
)
