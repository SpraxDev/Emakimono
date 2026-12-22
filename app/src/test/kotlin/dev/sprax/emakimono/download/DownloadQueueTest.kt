package dev.sprax.emakimono.download

import dev.sprax.emakimono.animation.ConversionFailedException
import dev.sprax.emakimono.data.api.RateGate
import dev.sprax.emakimono.data.api.RateLimitedException
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.model.WorkType
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.HttpException
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadQueueTest {
    private class ScriptedFetcher : PageFetcher {
        val gateOpen = MutableStateFlow(true)
        val calls = mutableListOf<String>()
        val starts = mutableListOf<Pair<String, Long>>()
        var now: () -> Long = { 0 }
        var inFlight = 0
        var maxInFlight = 0
        var cancelled = 0
        val files = mutableMapOf<String, File>()
        val notes = mutableMapOf<String, String>()
        private val steps = mutableMapOf<String, ArrayDeque<suspend () -> Unit>>()

        fun script(url: String, vararg step: suspend () -> Unit) {
            steps.getOrPut(url) { ArrayDeque() }.addAll(step)
        }

        val sizes = mutableListOf<Pair<Int, Int>>()

        override suspend fun fetch(url: String, job: JobRow): FetchedPage {
            calls += url
            sizes += job.width to job.height
            starts += url to now()
            if (!gateOpen.value) throw RateLimitedException(30)
            inFlight++
            maxInFlight = maxOf(maxInFlight, inFlight)
            try {
                steps[url]?.removeFirstOrNull()?.invoke()
                delay(FETCH_MS)
                return FetchedPage(files[url] ?: File(url.substringAfterLast('/')), notes[url])
            } catch (e: CancellationException) {
                cancelled++
                throw e
            } finally {
                inFlight--
            }
        }
    }

    @get:Rule
    val temp = TemporaryFolder()

    private val dao = FakeDownloadDao()
    private val saved = FakeSavedFiles()
    private val fetcher = ScriptedFetcher()
    private val online = MutableStateFlow(true)

    private val discarded = mutableListOf<Long>()

    private fun TestScope.queue(files: SavedFiles = saved, parallel: StateFlow<Int> = MutableStateFlow(2)): DownloadQueue {
        fetcher.now = { testScheduler.currentTime }
        return DownloadQueue(
            dao, fetcher, files, online, { fetcher.gateOpen.first { it } }, backgroundScope, parallel,
        ) { workId -> discarded += workId }
    }

    private suspend fun job(id: Long) = dao.jobs().single { it.job.id == id }

    private suspend fun states() = dao.jobs().map { it.job.state }

    @Test
    fun pages_download_in_order_and_the_job_ends_done() = runTest {
        val queue = queue()

        assertEquals(3, queue.enqueue(work(1, 3), ARTIST, listOf(2, 0, 1)))
        queue.run()

        val job = dao.jobs().single()
        assertEquals(listOf(url(1, 0), url(1, 1), url(1, 2)), fetcher.calls)
        assertEquals(listOf(0, 1, 2), saved.saves.map { it.page })
        assertEquals(FakeSavedFiles.Saved("content://fake/0", ARTIST, "Title 1", 1, 0, 3, url(1, 0)), saved.saves.first())
        assertEquals(JobState.Done, job.job.state)
        assertNull(job.job.error)
        assertEquals("Title 1", job.job.title)
        assertEquals(ARTIST, job.job.artistName)
        assertEquals("https://i.pximg.net/c/250x250/1_p0.jpg", job.job.thumbUrl)
        assertEquals(List(3) { PageState.Done }, job.pages.map { it.state })
        assertEquals(saved.saves.map { it.uri }, job.pages.map { it.savedUri })
    }

    @Test
    fun every_page_is_saved_with_the_work_s_page_count() = runTest {
        val queue = queue()

        queue.enqueue(work(1, 12), ARTIST, listOf(3, 11))
        queue.run()

        assertEquals(listOf(12, 12), saved.saves.map { it.pageCount })
    }

    @Test
    fun at_most_two_jobs_run_at_once_in_the_order_added() = runTest {
        val queue = queue()
        for (id in 1L..4L) queue.enqueue(work(id, 1), ARTIST, listOf(0))

        queue.run()

        assertEquals(
            listOf(url(1, 0) to 0L, url(2, 0) to 0L, url(3, 0) to FETCH_MS, url(4, 0) to FETCH_MS),
            fetcher.starts,
        )
        assertEquals(2, fetcher.maxInFlight)
        assertEquals(List(4) { JobState.Done }, states())
    }

    @Test
    fun a_page_is_tried_three_times_with_growing_waits_then_the_job_fails_with_a_reason() = runTest {
        val queue = queue()
        fetcher.script(url(1, 0), { throw SocketTimeoutException() }, { throw SocketTimeoutException() }, { throw SocketTimeoutException() })
        queue.enqueue(work(1, 2), ARTIST, listOf(0, 1))

        queue.run()

        assertEquals(listOf(url(1, 0) to 0L, url(1, 0) to 2_000L, url(1, 0) to 10_000L), fetcher.starts)
        val job = dao.jobs().single()
        assertEquals(JobState.Failed, job.job.state)
        assertEquals("Image 1 of 2 timed out", job.job.error)
        assertEquals(listOf(PageState.Failed, PageState.Waiting), job.pages.map { it.state })
    }

    @Test
    fun a_failed_job_does_not_stop_the_others() = runTest {
        val queue = queue()
        repeat(3) { fetcher.script(url(1, 0), { throw HttpStatusException(404) }) }
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        queue.enqueue(work(2, 2), ARTIST, listOf(0, 1))
        queue.enqueue(work(3, 1), ARTIST, listOf(0))

        queue.run()

        assertEquals(listOf(JobState.Failed, JobState.Done, JobState.Done), states())
        assertEquals("Pixiv returned 404", job(1).job.error)
        assertEquals(listOf(url(2, 0), url(2, 1), url(3, 0)), saved.saves.map { it.url })
    }

    @Test
    fun retry_continues_with_the_missing_pages_only() = runTest {
        val queue = queue()
        repeat(3) { fetcher.script(url(1, 1), { throw IOException("reset") }) }
        queue.enqueue(work(1, 3), ARTIST, listOf(0, 1, 2))
        queue.run()
        assertEquals(JobState.Failed, job(1).job.state)
        assertEquals("Image 2 of 3 failed", job(1).job.error)
        fetcher.calls.clear()

        queue.retry(1)
        assertEquals(JobState.Waiting, job(1).job.state)
        assertNull(job(1).job.error)
        queue.run()

        assertEquals(listOf(url(1, 1), url(1, 2)), fetcher.calls)
        assertEquals(listOf(0, 1, 2), saved.saves.map { it.page })
        assertEquals(JobState.Done, job(1).job.state)
        assertEquals(List(3) { PageState.Done }, job(1).pages.map { it.state })
    }

    @Test
    fun retry_all_failed_sets_every_failed_job_waiting() = runTest {
        val queue = queue()
        repeat(3) { fetcher.script(url(1, 0), { throw IOException() }) }
        repeat(3) { fetcher.script(url(2, 0), { throw IOException() }) }
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        queue.enqueue(work(2, 1), ARTIST, listOf(0))
        queue.enqueue(work(3, 1), ARTIST, listOf(0))
        queue.run()
        assertEquals(listOf(JobState.Failed, JobState.Failed, JobState.Done), states())

        queue.retryAllFailed()
        assertEquals(listOf(JobState.Waiting, JobState.Waiting, JobState.Done), states())
        queue.run()

        assertEquals(List(3) { JobState.Done }, states())
    }

    @Test
    fun enqueue_skips_saved_and_already_queued_pages() = runTest {
        val queue = queue()
        saved.save(File("x"), ARTIST, "Title 1", 1, 0, 1, url(1, 0))
        assertEquals(1, queue.enqueue(work(1, 4), ARTIST, listOf(1)))

        assertEquals(2, queue.enqueue(work(1, 4), ARTIST, listOf(0, 1, 2, 3)))

        assertEquals(listOf(2, 3), dao.jobs().last().pages.map { it.page })
        assertEquals("https://i.pximg.net/c/250x250/1_p0.jpg", dao.jobs().last().job.thumbUrl)
    }

    @Test
    fun enqueue_again_takes_every_page_asked_for() = runTest {
        val queue = queue()
        saved.save(File("x"), ARTIST, "Title 1", 1, 0, 1, url(1, 0))
        queue.enqueue(work(1, 4), ARTIST, listOf(1))

        assertEquals(4, queue.enqueue(work(1, 4), ARTIST, listOf(0, 1, 2, 3, 7), again = true))

        assertEquals(listOf(0, 1, 2, 3), dao.jobs().last().pages.map { it.page })
        assertEquals((0..3).map { url(1, it) }, dao.jobs().last().pages.map { it.url })
    }

    @Test
    fun enqueue_of_nothing_new_creates_no_job() = runTest {
        val queue = queue()
        saved.save(File("x"), ARTIST, "Title 1", 1, 0, 1, url(1, 0))
        queue.enqueue(work(1, 2), ARTIST, listOf(1))

        assertEquals(0, queue.enqueue(work(1, 2), ARTIST, listOf(0, 1)))
        assertEquals(0, queue.enqueue(work(1, 2), ARTIST, listOf(5)))

        assertEquals(1, dao.jobs().size)
    }

    @Test
    fun a_page_of_a_finished_job_is_queued_again_when_its_file_is_gone() = runTest {
        val queue = queue()
        queue.enqueue(work(1, 2), ARTIST, listOf(0, 1))
        queue.run()
        saved.delete(saved.saves.first().uri)

        assertEquals(1, queue.enqueue(work(1, 2), ARTIST, listOf(0, 1)))
        assertEquals(listOf(0), dao.jobs().last().pages.map { it.page })
    }

    @Test
    fun going_offline_holds_the_queue_and_counts_no_attempt() = runTest {
        val queue = queue()
        val lost = CompletableDeferred<Unit>()
        fetcher.script(
            url(1, 0),
            { online.value = false; throw ConnectException() },
            { online.value = false; throw UnknownHostException("i.pximg.net") },
            { online.value = false; throw IOException("reset") },
            { lost.await(); throw IOException("reset") },
        )
        online.value = false
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        val running = launch { queue.run() }
        runCurrent()
        assertEquals(Hold.Offline, queue.hold.value)
        assertTrue(fetcher.calls.isEmpty())

        repeat(3) { attempt ->
            online.value = true
            runCurrent()
            assertEquals(attempt + 1, fetcher.calls.size)
            assertEquals(Hold.Offline, queue.hold.value)
            advanceTimeBy(600_000)
            assertEquals(attempt + 1, fetcher.calls.size)
        }
        online.value = true
        runCurrent()
        assertNull(queue.hold.value)
        online.value = false
        runCurrent()
        online.value = true
        runCurrent()
        lost.complete(Unit)
        runCurrent()
        assertEquals(5, fetcher.calls.size)
        running.join()

        assertEquals(JobState.Done, job(1).job.state)
        assertNull(job(1).job.error)
        assertNull(queue.hold.value)
    }

    @Test
    fun going_offline_during_a_wait_between_attempts_holds_at_once() = runTest {
        val queue = queue()
        fetcher.script(url(1, 0), { throw IOException("reset") }, { throw IOException("reset") })
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        val running = launch { queue.run() }
        runCurrent()
        advanceTimeBy(500)

        online.value = false
        runCurrent()
        assertEquals(Hold.Offline, queue.hold.value)
        advanceTimeBy(600_000)
        online.value = true
        runCurrent()

        assertEquals(2, fetcher.calls.size)
        running.join()
        assertEquals(JobState.Done, job(1).job.state)
    }

    @Test
    fun a_rate_limit_holds_the_queue_counts_no_attempt_and_restarts_with_one_job() = runTest {
        val queue = queue()
        queue.enqueue(work(1, 4), ARTIST, (0..3).toList())
        queue.enqueue(work(2, 4), ARTIST, (0..3).toList())
        val running = launch { queue.run() }
        advanceTimeBy(500)
        fetcher.gateOpen.value = false
        advanceTimeBy(600_000)
        runCurrent()

        assertEquals(Hold.RateLimited, queue.hold.value)
        assertEquals(setOf(url(1, 0), url(2, 0), url(1, 1), url(2, 1)), fetcher.calls.toSet())
        assertEquals(4, fetcher.calls.size)
        assertEquals(listOf(JobState.Downloading, JobState.Downloading), states())

        fetcher.maxInFlight = 0
        fetcher.gateOpen.value = true
        runCurrent()
        assertNull(queue.hold.value)
        advanceTimeBy(2_900)
        assertEquals(1, fetcher.maxInFlight)
        assertEquals(listOf(url(1, 1), url(1, 2), url(1, 3)), fetcher.calls.drop(4))
        running.join()

        assertEquals(listOf(JobState.Done, JobState.Done), states())
        assertEquals(8, saved.saves.size)
    }

    @Test
    fun an_http_error_while_the_image_gate_is_closed_is_a_rate_limit() = runTest {
        val gate = RateGate("i.pximg.net", { testScheduler.currentTime }, {})
        val fetcher = gatedPageFetcher(gate) { _, _ -> throw HttpStatusException(403) }
        val job = JobRow(workId = 1, title = "", artistName = "", thumbUrl = "", pageCount = 1, width = 1, height = 1, state = JobState.Waiting, error = null)

        assertTrue(runCatching { fetcher.fetch(url(1, 0), job) }.exceptionOrNull() is HttpStatusException)
        gate.onRateLimited(20, "test")
        assertTrue(runCatching { fetcher.fetch(url(1, 0), job) }.exceptionOrNull() is RateLimitedException)
    }

    @Test
    fun after_three_successes_the_queue_is_back_to_two_jobs() = runTest {
        val queue = queue()
        queue.enqueue(work(1, 6), ARTIST, (0..5).toList())
        queue.enqueue(work(2, 6), ARTIST, (0..5).toList())
        val running = launch { queue.run() }
        advanceTimeBy(500)
        fetcher.gateOpen.value = false
        advanceTimeBy(600_000)
        fetcher.maxInFlight = 0
        fetcher.gateOpen.value = true
        advanceTimeBy(2_900)
        assertEquals(1, fetcher.maxInFlight)

        advanceTimeBy(200)

        assertEquals(2, fetcher.maxInFlight)
        assertEquals(listOf(url(1, 4), url(2, 1)), fetcher.calls.takeLast(2).sorted())
        running.join()
        assertEquals(listOf(JobState.Done, JobState.Done), states())
    }

    @Test
    fun the_limit_follows_the_setting() = runTest {
        val parallel = MutableStateFlow(1)
        val queue = queue(parallel = parallel)
        for (id in 1L..3L) queue.enqueue(work(id, 3), ARTIST, listOf(0, 1, 2))
        val running = launch { queue.run() }
        advanceTimeBy(500)
        assertEquals(listOf(url(1, 0)), fetcher.calls)

        parallel.value = 3
        runCurrent()

        assertEquals(listOf(url(1, 0) to 0L, url(2, 0) to 500L, url(3, 0) to 500L), fetcher.starts)
        assertEquals(3, fetcher.inFlight)
        running.join()
        assertEquals(List(3) { JobState.Done }, states())
    }

    @Test
    fun lowering_the_limit_lets_running_jobs_finish() = runTest {
        val parallel = MutableStateFlow(4)
        val queue = queue(parallel = parallel)
        for (id in 1L..5L) queue.enqueue(work(id, 2), ARTIST, listOf(0, 1))
        val running = launch { queue.run() }
        advanceTimeBy(500)
        assertEquals(4, fetcher.inFlight)

        parallel.value = 1
        running.join()

        assertEquals(0, fetcher.cancelled)
        assertEquals(List(5) { JobState.Done }, states())
        assertEquals((1L..4L).map { url(it, 1) to FETCH_MS }, fetcher.starts.filter { it.first in (1L..4L).map { id -> url(id, 1) } })
        assertEquals(listOf(url(5, 0) to 2 * FETCH_MS, url(5, 1) to 3 * FETCH_MS), fetcher.starts.takeLast(2))
    }

    @Test
    fun the_ramp_after_a_rate_limit_still_starts_at_one() = runTest {
        val queue = queue(parallel = MutableStateFlow(4))
        for (id in 1L..4L) queue.enqueue(work(id, 6), ARTIST, (0..5).toList())
        val running = launch { queue.run() }
        advanceTimeBy(500)
        fetcher.gateOpen.value = false
        advanceTimeBy(600_000)
        fetcher.maxInFlight = 0
        fetcher.gateOpen.value = true
        advanceTimeBy(2_900)
        assertEquals(1, fetcher.maxInFlight)

        advanceTimeBy(200)

        assertEquals(4, fetcher.maxInFlight)
        running.join()
        assertEquals(List(4) { JobState.Done }, states())
    }

    @Test
    fun pause_all_stops_running_jobs_and_resume_all_continues_them() = runTest {
        val queue = queue()
        queue.enqueue(work(1, 3), ARTIST, listOf(0, 1, 2))
        queue.enqueue(work(2, 3), ARTIST, listOf(0, 1, 2))
        queue.enqueue(work(3, 1), ARTIST, listOf(0))
        val running = launch { queue.run() }
        advanceTimeBy(1_500)

        queue.pauseAll()
        runCurrent()

        assertTrue(running.isCompleted)
        assertEquals(2, fetcher.cancelled)
        assertEquals(List(3) { JobState.Paused }, states())
        assertEquals(listOf(url(1, 0), url(2, 0)), saved.saves.map { it.url })

        queue.resumeAll()
        assertEquals(List(3) { JobState.Waiting }, states())
        queue.run()

        assertEquals(List(3) { JobState.Done }, states())
        assertEquals(1, fetcher.calls.count { it == url(1, 0) })
        assertEquals(7, saved.saves.size)
    }

    @Test
    fun pausing_during_a_wait_between_attempts_takes_effect_at_once() = runTest {
        val queue = queue()
        fetcher.script(url(1, 0), { throw IOException("reset") })
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        val running = launch { queue.run() }
        advanceTimeBy(500)

        queue.pauseAll()
        runCurrent()

        assertTrue(running.isCompleted)
        assertEquals(500L, testScheduler.currentTime)
        assertEquals(JobState.Paused, job(1).job.state)
    }

    @Test
    fun cancel_removes_the_row_and_keeps_saved_pages() = runTest {
        val queue = queue()
        queue.enqueue(work(1, 3), ARTIST, listOf(0, 1, 2))
        val running = launch { queue.run() }
        advanceTimeBy(1_500)

        queue.cancel(1)
        runCurrent()

        assertTrue(running.isCompleted)
        assertTrue(dao.jobs().isEmpty())
        assertEquals(1, fetcher.cancelled)
        assertEquals(listOf(url(1, 0)), saved.saves.map { it.url })
        assertTrue(saved.deleted.isEmpty())
    }

    @Test
    fun cancel_all_active_leaves_done_and_failed_rows() = runTest {
        val queue = queue()
        repeat(3) { fetcher.script(url(2, 0), { throw IOException() }) }
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        queue.enqueue(work(2, 1), ARTIST, listOf(0))
        queue.run()
        queue.enqueue(work(3, 1), ARTIST, listOf(0))
        queue.pauseAll()
        queue.enqueue(work(4, 1), ARTIST, listOf(0))

        queue.cancelAllActive()

        assertEquals(listOf(1L to JobState.Done, 2L to JobState.Failed), dao.jobs().map { it.job.id to it.job.state })
    }

    @Test
    fun clear_finished_removes_only_done_rows() = runTest {
        val queue = queue()
        repeat(3) { fetcher.script(url(2, 0), { throw IOException() }) }
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        queue.enqueue(work(2, 1), ARTIST, listOf(0))
        queue.run()
        queue.enqueue(work(3, 1), ARTIST, listOf(0))

        queue.clearFinished()

        assertEquals(listOf(2L to JobState.Failed, 3L to JobState.Waiting), dao.jobs().map { it.job.id to it.job.state })
    }

    @Test
    fun jobs_left_downloading_by_a_kill_start_again() = runTest {
        val queue = queue()
        val row = JobRow(workId = 1, title = "Title 1", artistName = ARTIST, thumbUrl = "t", pageCount = 2, state = JobState.Downloading, error = null)
        dao.insertJob(
            row,
            listOf(
                PageRow(0, 0, url(1, 0), PageState.Done, "content://old/0"),
                PageRow(0, 1, url(1, 1), PageState.Waiting, null),
            ),
        )

        queue.run()

        assertEquals(listOf(url(1, 1)), fetcher.calls)
        assertEquals(JobState.Done, job(1).job.state)
        assertEquals(listOf("content://old/0", "content://fake/0"), job(1).pages.map { it.savedUri })
    }

    @Test
    fun a_failed_save_fails_the_job_with_its_own_reason() = runTest {
        val failing = object : SavedFiles by saved {
            override suspend fun save(file: File, artistName: String, title: String, workId: Long, page: Int, pageCount: Int, url: String): String =
                throw IOException("disk full")
        }
        val queue = queue(failing)
        queue.enqueue(work(1, 2), ARTIST, listOf(0, 1))
        queue.enqueue(work(2, 1), ARTIST, listOf(0))

        queue.run()

        assertEquals(listOf(url(1, 0), url(1, 0), url(1, 0)), fetcher.calls.filter { it == url(1, 0) })
        assertEquals("Couldn't save image 1 of 2", job(1).job.error)
        assertEquals("Couldn't save the file", job(2).job.error)
        assertEquals(listOf(JobState.Failed, JobState.Failed), states())
    }

    @Test
    fun any_exception_from_a_fetch_fails_only_that_job() = runTest {
        val queue = queue()
        repeat(3) { fetcher.script(url(1, 0), { throw IllegalStateException("odd") }) }
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        queue.enqueue(work(2, 1), ARTIST, listOf(0))

        queue.run()

        assertEquals("Download failed", job(1).job.error)
        assertEquals(listOf(JobState.Failed, JobState.Done), states())
    }

    @Test
    fun run_twice_does_not_double_the_work() = runTest {
        val queue = queue()
        queue.enqueue(work(1, 3), ARTIST, listOf(0, 1, 2))
        val first = launch { queue.run() }
        runCurrent()

        val second = launch { queue.run() }
        runCurrent()

        assertTrue(second.isCompleted)
        assertFalse(first.isCompleted)
        first.join()
        assertEquals((0..2).map { url(1, it) }, fetcher.calls)
        assertEquals(3, saved.saves.size)

        queue.enqueue(work(2, 1), ARTIST, listOf(0))
        queue.run()
        assertEquals(JobState.Done, job(2).job.state)
    }

    @Test
    fun jobs_added_while_running_are_picked_up() = runTest {
        val queue = queue()
        queue.enqueue(work(1, 3), ARTIST, listOf(0, 1, 2))
        val running = launch { queue.run() }
        advanceTimeBy(500)

        queue.enqueue(work(2, 1), ARTIST, listOf(0))
        runCurrent()

        assertEquals(url(2, 0) to 500L, fetcher.starts.last())
        running.join()
        assertEquals(listOf(JobState.Done, JobState.Done), states())
    }

    @Test
    fun cancellation_of_run_is_not_recorded_as_a_failure() = runTest {
        val queue = queue()
        queue.enqueue(work(1, 2), ARTIST, listOf(0, 1))
        val running = launch { queue.run() }
        advanceTimeBy(1_500)

        running.cancelAndJoin()

        assertEquals(JobState.Waiting, job(1).job.state)
        assertNull(job(1).job.error)
        assertEquals(listOf(PageState.Done, PageState.Waiting), job(1).pages.map { it.state })

        queue.run()
        assertEquals(JobState.Done, job(1).job.state)
        assertEquals(1, fetcher.calls.count { it == url(1, 0) })
    }

    @Test
    fun a_job_enqueued_as_the_queue_goes_idle_is_not_left_waiting() = runTest {
        val queue = queue()
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        var firstDone = false
        var late: Job? = null
        dao.onCall = { call ->
            if (call == "setJobState 1 Done") firstDone = true
            if (call == "jobs" && firstDone && late == null) {
                // Unconfined: resumes inside the scheduler's unlock, before run() has returned.
                late = launch(UnconfinedTestDispatcher(testScheduler)) {
                    queue.enqueue(work(2, 1), ARTIST, listOf(0))
                    queue.run()
                }
            }
        }

        queue.run()
        late!!.join()

        assertEquals(listOf(JobState.Done, JobState.Done), states())
    }

    @Test
    fun a_subset_job_names_the_real_page_of_the_work() = runTest {
        val queue = queue()
        fetcher.script(url(1, 7), { throw SocketTimeoutException() }, { throw SocketTimeoutException() }, { throw SocketTimeoutException() })
        queue.enqueue(work(1, 12), ARTIST, listOf(6, 7))

        queue.run()

        assertEquals(12, job(1).job.pageCount)
        assertEquals("Image 8 of 12 timed out", job(1).job.error)
    }

    @Test
    fun one_page_of_a_larger_work_names_that_page() = runTest {
        val failing = object : SavedFiles by saved {
            override suspend fun save(file: File, artistName: String, title: String, workId: Long, page: Int, pageCount: Int, url: String): String =
                throw IOException("disk full")
        }
        val queue = queue(failing)
        queue.enqueue(work(1, 12), ARTIST, listOf(7))

        queue.run()

        assertEquals("Couldn't save image 8 of 12", job(1).job.error)
    }

    @Test
    fun a_cancellation_thrown_by_a_fetch_counts_as_a_failed_attempt() = runTest {
        val queue = queue()
        repeat(3) { fetcher.script(url(1, 0), { throw CancellationException("odd") }) }
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        queue.enqueue(work(2, 1), ARTIST, listOf(0))

        queue.run()

        assertEquals(listOf(url(1, 0) to 0L, url(1, 0) to 2_000L, url(1, 0) to 10_000L), fetcher.starts.filter { it.first == url(1, 0) })
        assertEquals(listOf(JobState.Failed, JobState.Done), states())
        assertEquals("Download failed", job(1).job.error)
    }

    @Test
    fun a_failed_database_write_does_not_save_the_page_twice() = runTest {
        val queue = queue()
        var failed = false
        dao.onCall = { call ->
            if (call == "setPageState 1 0 Done" && !failed) {
                failed = true
                throw IllegalStateException("database is locked")
            }
        }
        queue.enqueue(work(1, 1), ARTIST, listOf(0))

        queue.run()

        assertTrue(failed)
        assertEquals(listOf(url(1, 0)), fetcher.calls)
        assertEquals(listOf(url(1, 0)), saved.saves.map { it.url })
        assertEquals(JobState.Done, job(1).job.state)
        assertEquals(listOf("content://fake/0"), job(1).pages.map { it.savedUri })
    }

    @Test
    fun a_database_error_in_one_job_does_not_stop_the_others() = runTest {
        val queue = queue()
        var failed = false
        dao.onCall = { call ->
            if (call == "setJobState 1 Done" && !failed) {
                failed = true
                throw IllegalStateException("database is locked")
            }
        }
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        queue.enqueue(work(2, 1), ARTIST, listOf(0))
        queue.enqueue(work(3, 1), ARTIST, listOf(0))

        queue.run()

        assertTrue(failed)
        assertEquals(listOf(JobState.Downloading, JobState.Done, JobState.Done), states())
        queue.run()
        assertEquals(List(3) { JobState.Done }, states())
        assertEquals(1, fetcher.calls.count { it == url(1, 0) })
    }

    @Test
    fun enqueue_on_a_failed_work_retries_it() = runTest {
        val queue = queue()
        repeat(3) { fetcher.script(url(1, 1), { throw IOException("reset") }) }
        queue.enqueue(work(1, 3), ARTIST, listOf(0, 1, 2))
        queue.run()
        assertEquals(JobState.Failed, job(1).job.state)
        queue.enqueue(work(2, 2), ARTIST, listOf(0, 1))
        queue.pauseAll()

        assertEquals(2, queue.enqueue(work(1, 3), ARTIST, listOf(0, 1, 2)))
        assertEquals(0, queue.enqueue(work(2, 2), ARTIST, listOf(0, 1)))

        assertEquals(listOf(JobState.Waiting, JobState.Paused), states())
        assertNull(job(1).job.error)
        queue.run()
        assertEquals(JobState.Done, job(1).job.state)
        assertEquals(listOf(0, 1, 2), saved.saves.map { it.page })
    }

    @Test
    fun cancelling_run_returns_its_jobs_to_waiting() = runTest {
        val queue = queue()
        queue.enqueue(work(1, 3), ARTIST, listOf(0, 1, 2))
        queue.enqueue(work(2, 3), ARTIST, listOf(0, 1, 2))
        queue.enqueue(work(3, 1), ARTIST, listOf(0))
        val running = launch { queue.run() }
        advanceTimeBy(1_500)
        assertEquals(listOf(JobState.Downloading, JobState.Downloading, JobState.Waiting), states())

        running.cancelAndJoin()

        assertEquals(List(3) { JobState.Waiting }, states())
    }

    @Test
    fun pausing_during_a_save_leaves_the_job_paused_and_resume_finishes_it() = runTest {
        val release = CompletableDeferred<Unit>()
        val slow = slowSave(release)
        val queue = queue(slow)
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        val running = launch { queue.run() }
        advanceTimeBy(1_500)

        queue.pauseAll()
        runCurrent()
        assertEquals(JobState.Paused, job(1).job.state)
        release.complete(Unit)
        runCurrent()

        assertTrue(running.isCompleted)
        assertEquals(JobState.Paused, job(1).job.state)
        assertEquals(PageState.Done, job(1).pages.single().state)
        queue.resumeAll()
        queue.run()
        assertEquals(JobState.Done, job(1).job.state)
        assertEquals(listOf(url(1, 0)), fetcher.calls)
        assertEquals(1, saved.saves.size)
    }

    @Test
    fun resuming_while_the_paused_save_runs_starts_the_job_once() = runTest {
        val release = CompletableDeferred<Unit>()
        val queue = queue(slowSave(release))
        queue.enqueue(work(1, 2), ARTIST, listOf(0, 1))
        val running = launch { queue.run() }
        advanceTimeBy(1_500)

        queue.pauseAll()
        queue.resumeAll()
        runCurrent()
        val callsDuringTheSave = fetcher.calls.toList()
        release.complete(Unit)
        advanceTimeBy(10_000)

        assertEquals(listOf(url(1, 0)), callsDuringTheSave)
        assertEquals(listOf(url(1, 0), url(1, 1)), fetcher.calls)
        assertEquals(listOf(url(1, 0), url(1, 1)), saved.saves.map { it.url })
        assertEquals(JobState.Done, job(1).job.state)
        assertTrue(running.isCompleted)
    }

    @Test
    fun cancelling_during_a_save_does_not_bring_the_row_back() = runTest {
        val release = CompletableDeferred<Unit>()
        val queue = queue(slowSave(release))
        queue.enqueue(work(1, 2), ARTIST, listOf(0, 1))
        val running = launch { queue.run() }
        advanceTimeBy(1_500)

        queue.cancel(1)
        release.complete(Unit)
        runCurrent()

        assertTrue(running.isCompleted)
        assertTrue(dao.jobs().isEmpty())
        assertEquals(listOf(url(1, 0)), fetcher.calls)
        assertEquals(listOf(url(1, 0)), saved.saves.map { it.url })
    }

    @Test
    fun a_counted_failure_during_the_ramp_starts_the_three_again() = runTest {
        val queue = queue()
        fetcher.script(url(1, 2), { throw IOException("reset") })
        queue.enqueue(work(1, 6), ARTIST, (0..5).toList())
        queue.enqueue(work(2, 6), ARTIST, (0..5).toList())
        val running = launch { queue.run() }
        advanceTimeBy(500)
        fetcher.gateOpen.value = false
        advanceTimeBy(600_000)
        fetcher.maxInFlight = 0
        fetcher.gateOpen.value = true

        advanceTimeBy(5_900)
        assertEquals(1, fetcher.maxInFlight)
        advanceTimeBy(200)

        assertEquals(2, fetcher.maxInFlight)
        running.join()
        assertEquals(listOf(JobState.Done, JobState.Done), states())
    }

    @Test
    fun a_hold_clears_when_its_job_is_cancelled() = runTest {
        val queue = queue()
        online.value = false
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        val running = launch { queue.run() }
        runCurrent()
        assertEquals(Hold.Offline, queue.hold.value)

        queue.cancel(1)
        runCurrent()

        assertTrue(running.isCompleted)
        assertNull(queue.hold.value)
    }

    @Test
    fun retry_while_the_old_worker_winds_down_starts_once() = runTest {
        val queue = queue()
        repeat(3) { fetcher.script(url(1, 0), { throw IOException("reset") }) }
        queue.enqueue(work(1, 1), ARTIST, listOf(0))
        var retry: Job? = null
        dao.onCall = { call ->
            if (call == "setJobState 1 Failed" && retry == null) {
                retry = launch(UnconfinedTestDispatcher(testScheduler)) { queue.retry(1) }
            }
        }

        queue.run()

        assertTrue(retry!!.isCompleted)
        assertEquals(4, fetcher.calls.size)
        assertEquals(1, fetcher.maxInFlight)
        assertEquals(1, saved.saves.size)
        assertEquals(JobState.Done, job(1).job.state)
    }

    @Test
    fun an_animation_job_is_one_page_saved_as_video() = runTest {
        val queue = queue()

        assertEquals(1, queue.enqueue(animatedWork(5), ARTIST, listOf(0)))
        queue.run()

        val job = dao.jobs().single()
        assertEquals(listOf(animationUrl(5)), job.pages.map { it.url })
        assertEquals(listOf(animationUrl(5)), fetcher.calls)
        assertEquals(listOf(FakeSavedFiles.Saved("content://fake/0", ARTIST, "Title 5", 5, 0, 1, animationUrl(5))), saved.saves)
        assertEquals(JobState.Done, job.job.state)
    }

    @Test
    fun a_saved_animation_s_converted_file_is_deleted_but_an_image_s_cached_file_is_kept() = runTest {
        val video = temp.newFile("5.mp4")
        val image = temp.newFile("1_p0.png")
        fetcher.files[animationUrl(5)] = video
        fetcher.files[url(1, 0)] = image
        val queue = queue()
        queue.enqueue(animatedWork(5), ARTIST, listOf(0))
        queue.enqueue(work(1, 1), ARTIST, listOf(0))

        queue.run()

        assertEquals(2, saved.saves.size)
        assertFalse(video.exists())
        assertTrue(image.exists())
    }

    @Test
    fun a_note_from_the_fetch_stays_on_the_saved_job() = runTest {
        fetcher.notes[animationUrl(5)] = "Saved at 1920×1080: this device can't encode the original size"
        val queue = queue()
        queue.enqueue(animatedWork(5), ARTIST, listOf(0))
        queue.enqueue(work(1, 1), ARTIST, listOf(0))

        queue.run()

        assertEquals(listOf(JobState.Done, JobState.Done), states())
        assertEquals("Saved at 1920×1080: this device can't encode the original size", job(1).job.note)
        assertNull(job(1).job.error)
        assertNull(job(2).job.note)
    }

    @Test
    fun a_job_keeps_the_work_s_size_and_hands_it_to_the_fetch() = runTest {
        val queue = queue()
        queue.enqueue(animatedWork(5).copy(width = 2000, height = 1016), ARTIST, listOf(0))

        queue.run()

        assertEquals(2000 to 1016, job(1).job.let { it.width to it.height })
        assertEquals(listOf(2000 to 1016), fetcher.sizes)
    }

    @Test
    fun cancelling_a_job_discards_its_work_s_temporary_files_after_its_worker_stopped() = runTest {
        val queue = queue()
        val stopped = CompletableDeferred<Unit>()
        fetcher.script(animationUrl(5), {
            try {
                delay(60_000)
            } finally {
                stopped.complete(Unit)
            }
        })
        queue.enqueue(animatedWork(5), ARTIST, listOf(0))
        launch { queue.run() }
        advanceTimeBy(500)

        queue.cancel(1)
        runCurrent()

        assertTrue(stopped.isCompleted)
        assertEquals(listOf(5L), discarded)
    }

    @Test
    fun a_finished_job_discards_its_work_s_temporary_files_unless_another_job_of_the_work_is_unfinished() = runTest {
        val queue = queue()
        queue.enqueue(animatedWork(5), ARTIST, listOf(0))
        queue.run()
        assertEquals(listOf(5L), discarded)

        discarded.clear()
        queue.enqueue(animatedWork(6), ARTIST, listOf(0), again = true)
        queue.enqueue(animatedWork(6), ARTIST, listOf(0), again = true)
        dao.setJobState(3, JobState.Paused)
        queue.run()
        assertEquals(JobState.Done, job(2).job.state)
        assertTrue(discarded.isEmpty())
    }

    @Test
    fun pausing_keeps_the_temporary_files_and_cancelling_one_of_two_jobs_of_a_work_keeps_them_too() = runTest {
        val queue = queue()
        queue.enqueue(animatedWork(5), ARTIST, listOf(0))
        queue.enqueue(animatedWork(5), ARTIST, listOf(0), again = true)
        launch { queue.run() }
        advanceTimeBy(500)

        queue.pauseAll()
        runCurrent()
        assertTrue(discarded.isEmpty())

        queue.cancel(1)
        runCurrent()
        assertTrue(discarded.isEmpty())

        queue.cancel(2)
        runCurrent()
        assertEquals(listOf(5L), discarded)
    }

    @Test
    fun a_failed_conversion_fails_the_job_with_its_reason() = runTest {
        val queue = queue()
        repeat(3) { fetcher.script(animationUrl(5), { throw ConversionFailedException("This device can't encode this animation") }) }
        queue.enqueue(animatedWork(5), ARTIST, listOf(0))

        queue.run()

        assertEquals(3, fetcher.calls.size)
        assertEquals(JobState.Failed, job(1).job.state)
        assertEquals("This device can't encode this animation", job(1).job.error)
        assertTrue(saved.saves.isEmpty())
    }

    @Test
    fun a_deleted_animation_fails_the_job_with_the_metadata_status() = runTest {
        val queue = queue()
        repeat(3) { fetcher.script(animationUrl(5), { throw HttpException(Response.error<Unit>(404, "".toResponseBody())) }) }
        queue.enqueue(animatedWork(5), ARTIST, listOf(0))

        queue.run()

        assertEquals(JobState.Failed, job(1).job.state)
        assertEquals("Pixiv returned 404", job(1).job.error)
    }

    private fun slowSave(release: CompletableDeferred<Unit>) = object : SavedFiles by saved {
        override suspend fun save(file: File, artistName: String, title: String, workId: Long, page: Int, pageCount: Int, url: String): String {
            release.await()
            return saved.save(file, artistName, title, workId, page, pageCount, url)
        }
    }

    private companion object {
        const val ARTIST = "Invented artist"
        const val FETCH_MS = 1_000L

        fun url(id: Long, page: Int) = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/${id}_p$page.png"

        fun animationUrl(id: Long) = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/${id}_ugoira0.jpg"

        fun animatedWork(id: Long) = work(id, 1).copy(
            type = WorkType.Ugoira,
            pages = listOf(WorkPage("https://i.pximg.net/c/250x250/${id}_square.jpg", "m", "l", animationUrl(id))),
        )

        fun work(id: Long, pages: Int) = Work(
            id = id,
            title = "Title $id",
            type = WorkType.Illust,
            userId = 7,
            pages = List(pages) {
                WorkPage("https://i.pximg.net/c/250x250/${id}_p$it.jpg", "m", "l", url(id, it))
            },
            width = 1000,
            height = 1000,
            tags = emptyList(),
            caption = "",
            createDate = "2026-01-01T00:00:00+09:00",
            isBookmarked = false,
            totalBookmarks = 0,
            seriesId = null,
            seriesTitle = null,
        )
    }
}
