package dev.sprax.emakimono.download

import dev.sprax.emakimono.data.api.RateGate
import dev.sprax.emakimono.data.api.RateLimitedException
import dev.sprax.emakimono.data.api.limitedOr
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.isAnimationUrl
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class FetchedPage(val file: File, val note: String? = null)

fun interface PageFetcher {
    suspend fun fetch(url: String, job: JobRow): FetchedPage
}

// The gate's interceptor closes it on a 429 or a "Rate Limit" 403 before the status reaches the fetcher.
fun gatedPageFetcher(gate: RateGate, fetch: suspend (String, JobRow) -> FetchedPage) = PageFetcher { url, job ->
    try {
        fetch(url, job)
    } catch (e: HttpStatusException) {
        throw gate.limitedOr(e)
    }
}

enum class Hold { Offline, RateLimited }

class DownloadQueue(
    private val dao: DownloadDao,
    private val fetcher: PageFetcher,
    private val saved: SavedFiles,
    private val online: StateFlow<Boolean>,
    private val awaitGate: suspend () -> Unit,
    private val scope: CoroutineScope,
    private val parallel: StateFlow<Int>,
    private val discard: suspend (workId: Long) -> Unit = {},
) {
    private sealed interface Outcome {
        data object Saved : Outcome
        data object ConnectionLost : Outcome
        data object RateLimited : Outcome
        class Failed(val error: Exception) : Outcome
    }

    private data class Slots(val running: Set<Long> = emptySet(), val rampLeft: Int = 0)

    private val mutex = Mutex()
    private val _running = MutableStateFlow(false)
    private val workers = mutableMapOf<Long, Job>()
    private val slots = MutableStateFlow(Slots())
    private val changes = MutableStateFlow(0L)
    private val holds = MutableStateFlow<Map<Long, Hold>>(emptyMap())

    val running: StateFlow<Boolean> = _running

    val hold: StateFlow<Hold?> = holds
        .map { strongest(it.values) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    suspend fun enqueue(work: Work, artistName: String, pages: List<Int>, again: Boolean = false): Int = command {
        val wanted = pages.filter { it in work.pages.indices }.distinct().sorted()
        if (again) return@command insertJob(work, artistName, wanted, wanted)
        val jobs = dao.jobs().filter { it.job.workId == work.id }
        val missing = wanted - saved.pages(work.id).keys
        val retried = jobs.filter { it.job.state == JobState.Failed }.sumOf { retryForPages(it, missing) }
        retried + insertJob(work, artistName, wanted, missing - queuedPages(jobs))
    }

    suspend fun run() {
        if (!mutex.withLock { claimRun() }) return
        var idle = false
        try {
            coroutineScope {
                schedule(this)
                idle = true
            }
        } finally {
            if (!idle) withContext(NonCancellable) { mutex.withLock { endRun() } }
        }
    }

    suspend fun retry(jobId: Long): Unit = command {
        dao.jobs().find { it.job.id == jobId }?.let { retryJob(it) }
    }

    suspend fun retryAllFailed(): Unit = command {
        dao.jobs().forEach { retryJob(it) }
    }

    suspend fun pauseAll(): Unit = command {
        dao.moveJobs(JobState.Waiting, JobState.Paused)
        dao.moveJobs(JobState.Downloading, JobState.Paused)
        workers.values.forEach { it.cancel() }
    }

    suspend fun resumeAll(): Unit = command {
        dao.moveJobs(JobState.Paused, JobState.Waiting)
    }

    suspend fun cancel(jobId: Long): Unit = command {
        cancelJob(jobId)
    }

    suspend fun cancelAllActive(): Unit = command {
        dao.jobs()
            .filter { it.job.state != JobState.Done && it.job.state != JobState.Failed }
            .forEach { cancelJob(it.job.id) }
    }

    suspend fun clearFinished(): Unit = command {
        dao.deleteJobsIn(JobState.Done)
    }

    private suspend fun <T> command(block: suspend () -> T): T =
        mutex.withLock { block() }.also { changed() }

    private fun changed() = changes.update { it + 1 }

    private suspend fun insertJob(work: Work, artistName: String, wanted: List<Int>, chosen: List<Int>): Int {
        if (chosen.isNotEmpty()) dao.insertJob(jobRow(work, artistName, wanted.first()), chosen.map { pageRow(work, it) })
        return chosen.size
    }

    private suspend fun retryForPages(job: JobWithPages, pages: List<Int>): Int {
        val asked = job.notDonePages().filter { it in pages }
        if (asked.isNotEmpty()) retryJob(job)
        return asked.size
    }

    private fun queuedPages(jobs: List<JobWithPages>): List<Int> =
        jobs.filter { it.job.state != JobState.Done }.flatMap { it.notDonePages() }

    private fun JobWithPages.notDonePages() = pages.filter { it.state != PageState.Done }.map { it.page }

    private suspend fun claimRun(): Boolean {
        if (_running.value) return false
        dao.moveJobs(JobState.Downloading, JobState.Waiting)
        _running.value = true
        return true
    }

    private suspend fun endRun() {
        _running.value = false
        dao.moveJobs(JobState.Downloading, JobState.Waiting)
    }

    private fun jobRow(work: Work, artistName: String, thumbPage: Int) = JobRow(
        workId = work.id,
        title = work.title,
        artistName = artistName,
        thumbUrl = work.pages[thumbPage].squareUrl,
        pageCount = work.pages.size,
        width = work.width,
        height = work.height,
        state = JobState.Waiting,
        error = null,
    )

    private fun pageRow(work: Work, page: Int) = PageRow(0, page, work.pages[page].originalUrl, PageState.Waiting, null)

    private suspend fun retryJob(job: JobWithPages) {
        if (job.job.state != JobState.Failed) return
        job.pages.filter { it.state == PageState.Failed }.forEach { dao.setPageState(job.job.id, it.page, PageState.Waiting) }
        dao.setJobState(job.job.id, JobState.Waiting)
    }

    private suspend fun cancelJob(jobId: Long) {
        val workId = dao.jobs().find { it.job.id == jobId }?.job?.workId
        val worker = workers[jobId]
        worker?.cancel()
        dao.deleteJob(jobId)
        if (workId != null) scope.launch { discardWhenStopped(worker, workId) }
    }

    private suspend fun discardWhenStopped(worker: Job?, workId: Long) {
        worker?.join()
        discardIfUnused(workId)
    }

    private suspend fun discardIfUnused(workId: Long) = mutex.withLock {
        if (dao.jobs().none { it.job.workId == workId && it.job.state != JobState.Done }) discard(workId)
    }

    private suspend fun schedule(scope: CoroutineScope) {
        while (true) {
            val seen = changes.value to parallel.value
            val idle = mutex.withLock { startWaitingJobsOrEndRun(scope) }
            if (idle) return
            combine(changes, parallel, ::Pair).first { it != seen }
        }
    }

    private suspend fun startWaitingJobsOrEndRun(scope: CoroutineScope): Boolean {
        val free = (limit(slots.value) - workers.size).coerceAtLeast(0)
        dao.jobs()
            .filter { it.job.state == JobState.Waiting && it.job.id !in workers }
            .take(free)
            .forEach { start(scope, it) }
        if (workers.isNotEmpty()) return false
        _running.value = false
        return true
    }

    private suspend fun start(scope: CoroutineScope, job: JobWithPages) {
        val id = job.job.id
        dao.setJobState(id, JobState.Downloading)
        slots.update { it.copy(running = it.running + id) }
        workers[id] = scope.launch {
            try {
                download(job)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A database error leaves the job Downloading for the next run().
            } finally {
                withContext(NonCancellable) { stopped(id) }
            }
        }
    }

    private suspend fun stopped(jobId: Long) {
        mutex.withLock {
            workers.remove(jobId)
            slots.update { it.copy(running = it.running - jobId) }
        }
        changed()
    }

    private suspend fun download(job: JobWithPages) {
        var note: String? = null
        for (page in job.pages) {
            if (page.state == PageState.Done) continue
            if (!downloadPage(job.job, page) { note = it }) return
        }
        finishJob(job.job.id, note)
        discardIfUnused(job.job.workId)
    }

    private suspend fun downloadPage(job: JobRow, page: PageRow, onNote: (String) -> Unit): Boolean {
        var failures = 0
        var savedUri: String? = null
        while (true) {
            awaitTurn(job.id)
            val uri = savedUri
            val outcome = if (uri != null) {
                record(job.id, page.page, uri)
            } else {
                awaitOnline(job.id)
                attempt(job, page) { saved, note ->
                    savedUri = saved
                    note?.let(onNote)
                }
            }
            when (outcome) {
                Outcome.Saved -> return true.also { pageSaved() }
                Outcome.ConnectionLost -> Unit
                Outcome.RateLimited -> waitForGate(job.id)
                is Outcome.Failed -> {
                    failures++
                    attemptFailed()
                    if (failures > ATTEMPT_WAITS_MS.size) {
                        failJob(job.id, page.page, reason(outcome.error, page.page + 1, job.pageCount))
                        return false
                    }
                    waitBeforeAttempt(ATTEMPT_WAITS_MS[failures - 1])
                }
            }
        }
    }

    private suspend fun attempt(job: JobRow, page: PageRow, onSaved: (String, String?) -> Unit): Outcome = coroutineScope {
        val connectionLost = launch(start = CoroutineStart.UNDISPATCHED) { online.first { !it } }
        try {
            save(job, page, fetcher.fetch(page.url, job), onSaved)
            Outcome.Saved
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            Outcome.Failed(e)
        } catch (_: RateLimitedException) {
            Outcome.RateLimited
        } catch (e: Exception) {
            if (connectionLost.isCompleted || !online.value) Outcome.ConnectionLost else Outcome.Failed(e)
        } finally {
            connectionLost.cancel()
        }
    }

    // A save that has started finishes even when the job is paused or cancelled, so its page is not saved twice.
    private suspend fun save(job: JobRow, page: PageRow, fetched: FetchedPage, onSaved: (String, String?) -> Unit) {
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            val uri = try {
                saved.save(fetched.file, job.artistName, job.title, job.workId, page.page, job.pageCount, page.url)
            } catch (e: IOException) {
                throw SaveFailedException(e)
            }
            if (isAnimationUrl(page.url)) fetched.file.delete()
            onSaved(uri, fetched.note)
            dao.setPageState(job.id, page.page, PageState.Done, uri)
        }
    }

    private suspend fun record(jobId: Long, page: Int, uri: String): Outcome = try {
        dao.setPageState(jobId, page, PageState.Done, uri)
        Outcome.Saved
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Outcome.Failed(e)
    }

    private suspend fun finishJob(jobId: Long, note: String?) = mutex.withLock {
        currentCoroutineContext().ensureActive()
        dao.setJobNote(jobId, note)
        dao.setJobState(jobId, JobState.Done)
    }

    private suspend fun failJob(jobId: Long, page: Int, reason: String) = mutex.withLock {
        currentCoroutineContext().ensureActive()
        dao.setPageState(jobId, page, PageState.Failed)
        dao.setJobState(jobId, JobState.Failed, reason)
    }

    private fun limit(slots: Slots) = if (slots.rampLeft > 0) 1 else parallel.value

    private suspend fun awaitTurn(jobId: Long) {
        slots.first { it.rampLeft == 0 || jobId == it.running.min() }
    }

    private suspend fun awaitOnline(jobId: Long) {
        if (!online.value) holding(jobId, Hold.Offline) { online.first { it } }
    }

    private suspend fun waitForGate(jobId: Long) {
        slots.update { it.copy(rampLeft = RAMP_PAGES) }
        holding(jobId, Hold.RateLimited) { awaitGate() }
    }

    private suspend fun waitBeforeAttempt(millis: Long) {
        withTimeoutOrNull(millis) { online.first { !it } }
    }

    private fun pageSaved() {
        val before = slots.getAndUpdate { it.copy(rampLeft = (it.rampLeft - 1).coerceAtLeast(0)) }
        if (before.rampLeft == 1) changed()
    }

    private fun attemptFailed() = slots.update { if (it.rampLeft > 0) it.copy(rampLeft = RAMP_PAGES) else it }

    private suspend fun holding(jobId: Long, hold: Hold, block: suspend () -> Unit) {
        holds.update { it + (jobId to hold) }
        try {
            block()
        } finally {
            holds.update { it - jobId }
        }
    }

    private fun strongest(holds: Collection<Hold>): Hold? = when {
        Hold.Offline in holds -> Hold.Offline
        Hold.RateLimited in holds -> Hold.RateLimited
        else -> null
    }

    private companion object {
        val ATTEMPT_WAITS_MS = listOf(2_000L, 8_000L)
        const val RAMP_PAGES = 3
    }
}
