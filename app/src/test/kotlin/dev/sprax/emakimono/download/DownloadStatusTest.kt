package dev.sprax.emakimono.download

import dev.sprax.emakimono.animation.ExportStep
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.model.WorkType
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadStatusTest {
    @Test fun sizes_are_formatted_in_kib_and_mib() {
        assertEquals("0 KiB", formatSize(0))
        assertEquals("1 KiB", formatSize(300))
        assertEquals("412 KiB", formatSize(412 * 1024))
        assertEquals("1023 KiB", formatSize(1023 * 1024))
        assertEquals("1.0 MiB", formatSize(1024 * 1024))
        assertEquals("3.5 MiB", formatSize(3_670_016))
        assertEquals("12.3 MiB", formatSize(12_897_485))
    }

    private val dao = FakeDownloadDao()
    private var serviceStarts = 0

    private fun status(
        unfinished: Int = 8,
        position: Int = 2,
        batch: Int = 10,
        bytesPerSecond: Long = 1_468_006,
        hold: Hold? = null,
        paused: Boolean = false,
        running: Boolean = true,
        converting: Boolean = false,
    ) = DownloadStatus(unfinished, position, batch, saved = 1, failed = 0, bytesPerSecond, hold, paused, running, converting)

    @Test
    fun status_line_names_position_batch_and_speed() {
        assertEquals("Downloading 2 of 10 at 1.4 MiB/s", statusLine(status()))
        assertEquals("Downloading 2 of 10", statusLine(status(bytesPerSecond = 0)))
    }

    @Test
    fun speed_is_formatted_in_kib_and_mib() {
        assertEquals("Downloading 2 of 10 at 512 KiB/s", statusLine(status(bytesPerSecond = 512 * 1024)))
        assertEquals("Downloading 2 of 10 at 1 KiB/s", statusLine(status(bytesPerSecond = 300)))
        assertEquals("Downloading 2 of 10 at 1023 KiB/s", statusLine(status(bytesPerSecond = 1023 * 1024)))
        assertEquals("Downloading 2 of 10 at 1.0 MiB/s", statusLine(status(bytesPerSecond = 1024 * 1024)))
        assertEquals("Downloading 2 of 10 at 11.8 MiB/s", statusLine(status(bytesPerSecond = 12_345_678)))
    }

    @Test
    fun converting_alone_names_the_position_without_speed() {
        assertEquals("Converting 2 of 10", statusLine(status(bytesPerSecond = 0, converting = true)))
        assertEquals("Waiting for a connection", statusLine(status(hold = Hold.Offline, converting = true)))
        assertEquals("Paused", statusLine(status(paused = true, converting = true)))
    }

    @Test
    fun only_converting_needs_a_running_job_converting_and_no_transfer() {
        val running = JobWithPages(JobRow(1, 1, "Title", "Artist", "thumb", 1, JobState.Downloading, null), emptyList())
        val paused = JobWithPages(JobRow(2, 2, "Title", "Artist", "thumb", 1, JobState.Paused, null), emptyList())
        val converting = mapOf<Long, ExportStep>(1L to ExportStep.Converting(1, 4), 2L to ExportStep.Converting(1, 4))
        val transfer = mapOf("https://i.pximg.net/a.png" to Progress(10, 100))

        assertEquals(true, onlyConverting(listOf(running), converting, emptyMap()))
        assertEquals(false, onlyConverting(listOf(running), converting, transfer))
        assertEquals(false, onlyConverting(listOf(running), mapOf(1L to ExportStep.Loading(null)), emptyMap()))
        assertEquals(false, onlyConverting(listOf(paused), converting, emptyMap()))
    }

    @Test
    fun a_hold_replaces_the_progress_text() {
        assertEquals("Waiting for a connection", statusLine(status(hold = Hold.Offline)))
        assertEquals("Waiting for Pixiv", statusLine(status(hold = Hold.RateLimited)))
    }

    @Test
    fun paused_is_shown_when_only_paused_jobs_remain() {
        assertEquals("Paused", statusLine(status(paused = true, bytesPerSecond = 0)))
    }

    @Test
    fun no_line_when_nothing_is_unfinished() {
        assertNull(statusLine(status(unfinished = 0, position = 0, batch = 0, bytesPerSecond = 0)))
    }

    @Test
    fun batch_grows_when_jobs_are_added_and_resets_when_all_are_finished() = runTest {
        val downloads = downloads()
        backgroundScope.launch { downloads.status.collect {} }
        val first = insertJob(1)
        val second = insertJob(2)
        runCurrent()
        assertEquals(Counts(unfinished = 2, position = 1, batch = 2, saved = 0, failed = 0), counts(downloads))

        dao.setJobState(first, JobState.Done)
        insertJob(3)
        runCurrent()
        assertEquals(Counts(unfinished = 2, position = 2, batch = 3, saved = 1, failed = 0), counts(downloads))

        dao.setJobState(second, JobState.Failed, "Download failed")
        dao.setJobState(3, JobState.Done)
        runCurrent()
        assertEquals(Counts(unfinished = 0, position = 3, batch = 3, saved = 2, failed = 1), counts(downloads))

        val fourth = insertJob(4)
        runCurrent()
        assertEquals(Counts(unfinished = 1, position = 1, batch = 1, saved = 0, failed = 0), counts(downloads))

        dao.setJobState(fourth, JobState.Paused)
        runCurrent()
        assertEquals(true, downloads.status.value.paused)
    }

    @Test
    fun commands_that_can_leave_a_job_waiting_start_the_service() = runTest {
        val downloads = downloads()

        assertEquals(2, downloads.enqueue(work(7, 2), "Artist", listOf(0, 1)))
        assertEquals(1, serviceStarts)
        downloads.pauseAll()
        downloads.cancelAllActive()
        downloads.clearFinished()
        assertEquals(1, serviceStarts)
        downloads.resumeAll()
        downloads.retryAllFailed()
        downloads.retry(1)
        assertEquals(4, serviceStarts)
    }

    @Test
    fun an_enqueue_cancelled_right_after_the_insert_still_starts_the_service() = runTest {
        var caller: Job? = null
        val cancelsAfterInsert = object : DownloadDao by dao {
            override suspend fun insertJob(job: JobRow, pages: List<PageRow>): Long =
                dao.insertJob(job, pages).also {
                    caller!!.cancel()
                    yield()
                }
        }
        val downloads = downloads(dao = cancelsAfterInsert)

        caller = launch { downloads.enqueue(work(7, 1), "Artist", listOf(0)) }
        runCurrent()

        assertEquals(1, dao.jobs().size)
        assertEquals(1, serviceStarts)
    }

    @Test
    fun the_connection_coming_back_with_waiting_jobs_and_no_run_starts_the_service() = runTest {
        val online = MutableStateFlow(false)
        downloads(online = online)
        insertJob(1)
        runCurrent()
        assertEquals(0, serviceStarts)

        online.value = true
        runCurrent()

        assertEquals(1, serviceStarts)
    }

    @Test
    fun waiting_jobs_without_a_run_are_not_called_downloading() = runTest {
        val downloads = downloads()
        backgroundScope.launch { downloads.status.collect {} }
        insertJob(1)
        runCurrent()

        assertEquals("Waiting", statusLine(downloads.status.value))
    }

    @Test
    fun resume_if_unfinished_starts_the_service_only_for_waiting_or_downloading_jobs() = runTest {
        val downloads = downloads()
        val job = insertJob(1)
        dao.setJobState(job, JobState.Paused)
        downloads.resumeIfUnfinished()
        runCurrent()
        assertEquals(0, serviceStarts)

        dao.setJobState(job, JobState.Downloading)
        downloads.resumeIfUnfinished()
        runCurrent()
        assertEquals(1, serviceStarts)
    }

    @Test
    fun a_run_started_while_a_cancelled_run_unwinds_waits_for_it_and_takes_over_its_job() = runTest {
        val fetched = mutableListOf<String>()
        val downloads = downloads { url, _ ->
            fetched += url
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) { delay(1_000) }
            }
        }
        insertJob(1)
        val first = launch { downloads.run() }
        runCurrent()
        assertEquals(1, fetched.size)

        first.cancel()
        val second = launch { downloads.run() }
        runCurrent()
        assertEquals(1, fetched.size)
        advanceTimeBy(1_001)

        assertEquals(2, fetched.size)
        assertEquals(false, second.isCompleted)
        second.cancel()
    }

    @Test
    fun job_progress_counts_done_pages_and_the_running_share() {
        val job = JobWithPages(
            JobRow(1, 7, "Title", "Artist", "thumb", 3, JobState.Downloading, null),
            listOf(page(2, PageState.Waiting), page(0, PageState.Done), page(1, PageState.Waiting)),
        )

        assertEquals(1f / 3, jobProgress(job, emptyMap(), emptyMap()), 0.001f)
        assertEquals(1.5f / 3, jobProgress(job, mapOf(url(1) to Progress(50, 100)), emptyMap()), 0.001f)
        assertEquals(1f / 3, jobProgress(job, mapOf(url(1) to Progress(50, null)), emptyMap()), 0.001f)
        assertEquals(0f, jobProgress(job.copy(unorderedPages = emptyList()), emptyMap(), emptyMap()), 0.001f)
    }

    @Test
    fun an_animation_job_counts_loading_and_converting_as_halves() {
        val animation = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/7_ugoira0.jpg"
        val job = JobWithPages(
            JobRow(1, 7, "Title", "Artist", "thumb", 1, JobState.Downloading, null),
            listOf(PageRow(1, 0, animation, PageState.Waiting, null)),
        )

        assertEquals(0f, jobProgress(job, emptyMap(), emptyMap()), 0.001f)
        assertEquals(0f, jobProgress(job, emptyMap(), mapOf(7L to ExportStep.Loading(null))), 0.001f)
        assertEquals(0.2f, jobProgress(job, emptyMap(), mapOf(7L to ExportStep.Loading(Progress(40, 100)))), 0.001f)
        assertEquals(0.65f, jobProgress(job, emptyMap(), mapOf(7L to ExportStep.Converting(3, 10))), 0.001f)
        assertEquals(0f, jobProgress(job, emptyMap(), mapOf(8L to ExportStep.Converting(3, 10))), 0.001f)
    }

    private data class Counts(val unfinished: Int, val position: Int, val batch: Int, val saved: Int, val failed: Int)

    private fun counts(downloads: Downloads) =
        downloads.status.value.let { Counts(it.unfinished, it.position, it.batch, it.saved, it.failed) }

    private fun TestScope.downloads(
        dao: DownloadDao = this@DownloadStatusTest.dao,
        online: StateFlow<Boolean> = MutableStateFlow(true),
        fetcher: PageFetcher = PageFetcher { _, _ -> error("no transfers") },
    ): Downloads {
        val queue = DownloadQueue(dao, fetcher, FakeSavedFiles(), online, {}, backgroundScope, MutableStateFlow(2))
        val originals = Originals(NoCache, Files.createTempDirectory("parts").toFile(), backgroundScope)
        return Downloads(queue, dao, originals, MutableStateFlow(emptyMap()), online, { serviceStarts++ }, backgroundScope)
    }

    private suspend fun insertJob(workId: Long): Long = dao.insertJob(
        JobRow(workId = workId, title = "Title $workId", artistName = "Artist", thumbUrl = "thumb", pageCount = 1, state = JobState.Waiting, error = null),
        listOf(PageRow(0, 0, "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/${workId}_p0.png", PageState.Waiting, null)),
    )

    private fun page(index: Int, state: PageState) = PageRow(1, index, url(index), state, null)

    private fun url(page: Int) = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/7_p$page.png"

    private fun work(id: Long, pages: Int) = Work(
        id = id,
        title = "Title $id",
        type = WorkType.Illust,
        userId = 1,
        pages = List(pages) { WorkPage("square$it", "medium$it", "large$it", url(it)) },
        width = 1,
        height = 1,
        tags = emptyList(),
        caption = "",
        createDate = "",
        isBookmarked = false,
        totalBookmarks = 0,
        seriesId = null,
        seriesTitle = null,
    )

    private object NoCache : OriginalCache {
        override fun file(url: String): File? = null
        override fun store(url: String, part: File): File = error("unused")
    }
}
