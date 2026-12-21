package dev.sprax.emakimono.download

import dev.sprax.emakimono.animation.ExportStep
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.isAnimationUrl
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class DownloadStatus(
    val unfinished: Int,
    val position: Int,
    val batch: Int,
    val saved: Int,
    val failed: Int,
    val bytesPerSecond: Long,
    val hold: Hold?,
    val paused: Boolean,
    val running: Boolean,
    val converting: Boolean,
)

fun statusLine(status: DownloadStatus): String? = when {
    status.unfinished == 0 -> null
    status.hold == Hold.Offline -> "Waiting for a connection"
    status.hold == Hold.RateLimited -> "Waiting for Pixiv"
    status.paused -> "Paused"
    !status.running -> "Waiting"
    status.converting -> "Converting ${status.position} of ${status.batch}"
    status.bytesPerSecond > 0 -> "Downloading ${status.position} of ${status.batch} at ${speed(status.bytesPerSecond)}"
    else -> "Downloading ${status.position} of ${status.batch}"
}

fun onlyConverting(jobs: List<JobWithPages>, exports: Map<Long, ExportStep>, transfers: Map<String, Progress>): Boolean =
    transfers.isEmpty() && jobs.any { it.job.state == JobState.Downloading && exports[it.job.workId] is ExportStep.Converting }

fun jobProgress(job: JobWithPages, transfers: Map<String, Progress>, exports: Map<Long, ExportStep>): Float {
    val pages = job.pages
    if (pages.isEmpty()) return 0f
    val done = pages.count { it.state == PageState.Done }
    val running = pages.filter { it.state != PageState.Done }.sumOf { page ->
        if (isAnimationUrl(page.url)) exports[job.job.workId]?.share() ?: 0.0 else transfers[page.url]?.share() ?: 0.0
    }
    return ((done + running) / pages.size).toFloat().coerceIn(0f, 1f)
}

class Downloads(
    private val queue: DownloadQueue,
    private val dao: DownloadDao,
    private val originals: Originals,
    val exports: StateFlow<Map<Long, ExportStep>>,
    online: Flow<Boolean>,
    private val startService: () -> Unit,
    private val scope: CoroutineScope,
) {
    private val runLock = Mutex()

    init {
        // Only changes: at start, MainActivity.onStart resumes if the app is in front.
        scope.launch { online.drop(1).collect { if (it) resumeIfUnfinished() } }
    }

    private data class Batch(val ids: Set<Long> = emptySet(), val jobs: List<JobWithPages> = emptyList())

    val jobs: StateFlow<List<JobWithPages>> =
        dao.observeJobs().stateIn(scope, SharingStarted.WhileSubscribed(STOP_AFTER_MS), emptyList())

    val transfers: StateFlow<Map<String, Progress>> get() = originals.progress

    val status: StateFlow<DownloadStatus> =
        combine(jobs.scan(Batch(), ::nextBatch), bytesPerSecond(), queue.hold, queue.running, onlyConverting()) { batch, speed, hold, running, converting ->
            batch.status(speed, hold, running, converting)
        }.stateIn(scope, SharingStarted.WhileSubscribed(STOP_AFTER_MS), IDLE)

    // The viewer enqueues in its view model scope; leaving it right after the insert must not strand the job.
    suspend fun enqueue(work: Work, artistName: String, pages: List<Int>, again: Boolean = false): Int =
        withContext(NonCancellable) {
            queue.enqueue(work, artistName, pages, again).also { if (it > 0) startService() }
        }

    suspend fun retry(jobId: Long) {
        queue.retry(jobId)
        startService()
    }

    suspend fun retryAllFailed() {
        queue.retryAllFailed()
        startService()
    }

    suspend fun pauseAll() = queue.pauseAll()

    suspend fun resumeAll() {
        queue.resumeAll()
        startService()
    }

    suspend fun cancel(jobId: Long) = queue.cancel(jobId)

    suspend fun cancelAllActive() = queue.cancelAllActive()

    suspend fun clearFinished() = queue.clearFinished()

    // A run cancelled with the last service may still be unwinding; queue.run() would return at once.
    suspend fun run() = runLock.withLock { queue.run() }

    fun resumeIfUnfinished() {
        scope.launch {
            if (dao.jobs().any { it.job.state == JobState.Waiting || it.job.state == JobState.Downloading }) startService()
        }
    }

    private fun nextBatch(previous: Batch, jobs: List<JobWithPages>): Batch {
        val present = jobs.map { it.job.id }.toSet()
        val unfinished = jobs.filter { it.isUnfinished() }.map { it.job.id }.toSet()
        val wasEmpty = previous.jobs.none { it.isUnfinished() }
        val ids = if (wasEmpty && unfinished.isNotEmpty()) unfinished else (previous.ids intersect present) + unfinished
        return Batch(ids, jobs)
    }

    private fun onlyConverting(): Flow<Boolean> = combine(jobs, exports, originals.progress, ::onlyConverting)

    private fun Batch.status(bytesPerSecond: Long, hold: Hold?, running: Boolean, converting: Boolean): DownloadStatus {
        val unfinished = jobs.filter { it.isUnfinished() }
        val inBatch = jobs.filter { it.job.id in ids }
        return DownloadStatus(
            unfinished = unfinished.size,
            position = if (ids.isEmpty()) 0 else (ids.size - unfinished.size + 1).coerceAtMost(ids.size),
            batch = ids.size,
            saved = inBatch.count { it.job.state == JobState.Done },
            failed = inBatch.count { it.job.state == JobState.Failed },
            bytesPerSecond = bytesPerSecond,
            hold = hold,
            paused = unfinished.isNotEmpty() && unfinished.all { it.job.state == JobState.Paused },
            running = running,
            converting = converting,
        )
    }

    private fun bytesPerSecond(): Flow<Long> = channelFlow {
        val transferred = AtomicLong()
        launch { countTransferredBytes(transferred) }
        send(0L)
        while (true) {
            originals.progress.first { it.isNotEmpty() }
            do {
                delay(1_000)
                val bytes = transferred.getAndSet(0)
                send(bytes)
            } while (bytes > 0 || originals.progress.value.isNotEmpty())
        }
    }

    private suspend fun countTransferredBytes(into: AtomicLong) {
        var before = emptyMap<String, Progress>()
        originals.progress.collect { now ->
            into.addAndGet(now.entries.sumOf { (url, progress) -> (progress.bytes - (before[url]?.bytes ?: progress.bytes)).coerceAtLeast(0) })
            before = now
        }
    }

    private companion object {
        const val STOP_AFTER_MS = 5_000L
        val IDLE = DownloadStatus(0, 0, 0, 0, 0, 0, null, false, false, false)
    }
}

private fun JobWithPages.isUnfinished() =
    job.state == JobState.Waiting || job.state == JobState.Downloading || job.state == JobState.Paused

private fun ExportStep.share(): Double = when (this) {
    is ExportStep.Loading -> (progress?.share() ?: 0.0) * 0.5
    is ExportStep.Fetching -> (if (total > 0) done.toDouble() / total else 0.0) * 0.5
    is ExportStep.Converting -> 0.5 + (if (total > 0) done.toDouble() / total else 0.0) * 0.5
}

private fun Progress.share(): Double = total?.takeIf { it > 0 }?.let { bytes.toDouble() / it } ?: 0.0

private fun speed(bytesPerSecond: Long): String = "${formatSize(bytesPerSecond)}/s"

fun formatSize(bytes: Long): String {
    val kibibytes = (bytes / 1024.0).roundToLong()
    if (bytes == 0L) return "0 KiB"
    if (kibibytes < 1024) return "${kibibytes.coerceAtLeast(1)} KiB"
    return String.format(Locale.ROOT, "%.1f MiB", bytes / (1024.0 * 1024))
}
