package dev.sprax.emakimono.ui.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sprax.emakimono.animation.ExportStep
import dev.sprax.emakimono.data.api.WorkResult
import dev.sprax.emakimono.data.api.toApiError
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.download.DownloadStatus
import dev.sprax.emakimono.download.Downloads
import dev.sprax.emakimono.download.JobRow
import dev.sprax.emakimono.download.JobState
import dev.sprax.emakimono.download.JobWithPages
import dev.sprax.emakimono.download.Progress
import dev.sprax.emakimono.download.statusLine
import dev.sprax.emakimono.ui.common.Messages
import dev.sprax.emakimono.ui.common.OneWorkFeeds
import dev.sprax.emakimono.ui.common.message
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

enum class JobFilter { All, Active, Failed, Done }

data class DownloadsUi(
    val rows: List<JobUi>,
    val counts: Map<JobFilter, Int>,
    val filter: JobFilter,
    val statusLine: String?,
    val firstUnfinished: Int?,
    val canPauseAll: Boolean = false,
    val canResumeAll: Boolean = false,
    val generation: Int = 0,
)

sealed interface OpenTarget {
    data class File(val uri: String) : OpenTarget
    data class Work(val feedKey: String, val workId: Long) : OpenTarget
}

fun downloadsBadge(jobs: List<JobWithPages>): String? {
    val count = jobs.count { it.job.state != JobState.Done }
    return when {
        count == 0 -> null
        count > 99 -> "99+"
        else -> count.toString()
    }
}

class DownloadsViewModel(
    private val downloads: Downloads,
    store: EntityStore,
    loadWork: suspend (Long) -> WorkResult,
    private val savedPages: suspend (Long) -> Map<Int, String>,
    private val messages: Messages,
    feeds: FeedRegistry,
) : ViewModel() {
    private data class Selection(val filter: JobFilter, val generation: Int)

    private class Shown(val selection: Selection, val ids: Set<Long>, val jobs: List<JobWithPages>)

    private val selection = MutableStateFlow(Selection(JobFilter.All, 0))
    private val workFeeds = OneWorkFeeds(loadWork, store, feeds)
    private val openRequests = Channel<OpenTarget>(Channel.UNLIMITED)
    private val _opening = MutableStateFlow<Long?>(null)
    private var busy = false

    val opening: StateFlow<Long?> = _opening
    val opens: Flow<OpenTarget> = openRequests.receiveAsFlow()

    // A job that leaves the selected filter keeps its row until the filter is chosen again.
    private val shown: Flow<Shown> = combine(downloads.jobs, selection, ::Pair)
        .scan(null as Shown?) { previous, (jobs, selection) -> nextShown(previous, jobs, selection) }
        .filterNotNull()

    val ui: StateFlow<DownloadsUi> = combine(shown, downloads.transfers, downloads.exports, downloads.status, ::toUi)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MS), DownloadsUi(emptyList(), countsOf(emptyList()), JobFilter.All, null, null))

    fun enter(): Int = selection.updateAndGet { it.copy(generation = it.generation + 1) }.generation

    fun setFilter(filter: JobFilter) = selection.update { Selection(filter, it.generation + 1) }

    fun retry(id: Long) = command { downloads.retry(id) }

    fun cancel(id: Long) = command { downloads.cancel(id) }

    fun retryAllFailed() = command { downloads.retryAllFailed() }

    fun pauseAll() = command { downloads.pauseAll() }

    fun resumeAll() = command { downloads.resumeAll() }

    fun cancelAllActive() = command { downloads.cancelAllActive() }

    fun clearFinished() = command { downloads.clearFinished() }

    fun showMessage(text: String) = messages.show(text)

    fun open(row: JobUi) {
        if (busy) return
        val job = downloads.jobs.value.firstOrNull { it.job.id == row.id } ?: return
        busy = true
        viewModelScope.launch {
            try {
                val file = savedFile(job)
                if (file != null) openRequests.send(OpenTarget.File(file)) else openWork(job.job)
            } finally {
                busy = false
            }
        }
    }

    override fun onCleared() = workFeeds.releaseAll()

    private fun command(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    private suspend fun savedFile(job: JobWithPages): String? {
        if (job.job.state != JobState.Done) return null
        val uri = job.pages.firstOrNull()?.savedUri ?: return null
        return uri.takeIf { it in savedPages(job.job.workId).values }
    }

    private suspend fun openWork(job: JobRow) {
        if (workFeeds.needsLoad(job.workId)) _opening.value = job.id
        try {
            openRequests.send(OpenTarget.Work(workFeeds.keyFor(job.workId), job.workId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            messages.show(e.toApiError().message())
        } finally {
            _opening.value = null
        }
    }

    private fun nextShown(previous: Shown?, jobs: List<JobWithPages>, selection: Selection): Shown {
        val matching = jobs.filter { selection.filter.matches(it.job.state) }.map { it.job.id }
        val present = jobs.map { it.job.id }.toSet()
        val ids = if (previous?.selection == selection) (previous.ids intersect present) + matching else matching.toSet()
        return Shown(selection, ids, jobs)
    }

    private fun toUi(
        shown: Shown,
        transfers: Map<String, Progress>,
        exports: Map<Long, ExportStep>,
        status: DownloadStatus,
    ): DownloadsUi {
        val rows = shown.jobs.filter { it.job.id in shown.ids }.map { it.toUi(transfers, exports) }
        return DownloadsUi(
            rows = rows,
            counts = countsOf(shown.jobs),
            filter = shown.selection.filter,
            statusLine = statusLine(status),
            firstUnfinished = rows.indexOfFirst { !it.done }.takeIf { it >= 0 },
            canPauseAll = shown.jobs.any { it.job.state == JobState.Waiting || it.job.state == JobState.Downloading },
            canResumeAll = shown.jobs.any { it.job.state == JobState.Paused },
            generation = shown.selection.generation,
        )
    }

    private companion object {
        const val STOP_AFTER_MS = 5_000L
    }
}

private fun countsOf(jobs: List<JobWithPages>): Map<JobFilter, Int> =
    JobFilter.entries.associateWith { filter -> jobs.count { filter.matches(it.job.state) } }

private fun JobFilter.matches(state: JobState): Boolean = when (this) {
    JobFilter.All -> true
    JobFilter.Active -> state == JobState.Waiting || state == JobState.Downloading || state == JobState.Paused
    JobFilter.Failed -> state == JobState.Failed
    JobFilter.Done -> state == JobState.Done
}
