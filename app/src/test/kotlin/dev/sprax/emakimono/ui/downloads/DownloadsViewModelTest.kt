package dev.sprax.emakimono.ui.downloads

import dev.sprax.emakimono.animation.ExportStep
import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.api.WorkResult
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import dev.sprax.emakimono.data.store.work as storedWork
import dev.sprax.emakimono.download.DownloadQueue
import dev.sprax.emakimono.download.Downloads
import dev.sprax.emakimono.download.FakeDownloadDao
import dev.sprax.emakimono.download.FakeSavedFiles
import dev.sprax.emakimono.download.JobRow
import dev.sprax.emakimono.download.JobState
import dev.sprax.emakimono.download.JobWithPages
import dev.sprax.emakimono.download.OriginalCache
import dev.sprax.emakimono.download.Originals
import dev.sprax.emakimono.download.PageFetcher
import dev.sprax.emakimono.download.PageRow
import dev.sprax.emakimono.download.PageState
import dev.sprax.emakimono.download.Progress
import dev.sprax.emakimono.ui.common.Messages
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private class WorkApi : UnusedAppApi() {
        val calls = mutableListOf<Long>()
        var gate: CompletableDeferred<Unit>? = null
        var failure: Exception? = null

        override suspend fun work(workId: Long): WorkResult {
            calls += workId
            gate?.await()
            failure?.let { throw it }
            return WorkResult(storedWork(workId), user(10))
        }
    }

    private val dao = FakeDownloadDao()
    private val store = EntityStore()
    private val feeds = FeedRegistry()
    private val messages = Messages()
    private val api = WorkApi()
    private var savedPages = mapOf<Long, Map<Int, String>>()
    private val exports = MutableStateFlow<Map<Long, ExportStep>>(emptyMap())

    private lateinit var downloads: Downloads

    private fun TestScope.viewModel(): DownloadsViewModel {
        val online = MutableStateFlow(true)
        val queue = DownloadQueue(dao, PageFetcher { _, _ -> awaitCancellation() }, FakeSavedFiles(), online, {}, backgroundScope, MutableStateFlow(2))
        val originals = Originals(NoCache, Files.createTempDirectory("parts").toFile(), backgroundScope)
        downloads = Downloads(queue, dao, originals, exports, online, {}, backgroundScope)
        return DownloadsViewModel(downloads, store, api::work, { savedPages[it].orEmpty() }, messages, feeds)
            .also { viewModel -> backgroundScope.launch { viewModel.ui.collect {} } }
    }

    private fun DownloadsViewModel.rows() = ui.value.rows

    private fun DownloadsViewModel.ids() = rows().map { it.id }

    @Test
    fun rows_keep_queue_order_through_state_changes() = runTest {
        val viewModel = viewModel()
        val first = insert(1)
        val second = insert(2)
        val third = insert(3)
        runCurrent()
        assertEquals(listOf(first, second, third), viewModel.ids())

        dao.setJobState(second, JobState.Done)
        dao.setJobState(first, JobState.Failed, "Download failed")
        dao.setJobState(third, JobState.Downloading)
        runCurrent()
        assertEquals(listOf(first, second, third), viewModel.ids())

        viewModel.setFilter(JobFilter.Active)
        runCurrent()
        assertEquals(listOf(third), viewModel.ids())
        dao.setJobState(third, JobState.Done)
        runCurrent()
        assertEquals(listOf(third), viewModel.ids())
        assertEquals(0, viewModel.ui.value.counts[JobFilter.Active])

        viewModel.setFilter(JobFilter.All)
        viewModel.setFilter(JobFilter.Active)
        runCurrent()
        assertEquals(emptyList<Long>(), viewModel.ids())
    }

    @Test
    fun pause_all_and_resume_all_are_offered_while_jobs_can_use_them() = runTest {
        val viewModel = viewModel()
        fun offers() = viewModel.ui.value.let { it.canPauseAll to it.canResumeAll }
        runCurrent()
        assertEquals(false to false, offers())

        val paused = insert(1, state = JobState.Paused)
        runCurrent()
        assertEquals(false to true, offers())

        val waiting = insert(2, state = JobState.Waiting)
        runCurrent()
        assertEquals(true to true, offers())

        dao.setJobState(paused, JobState.Done)
        dao.setJobState(waiting, JobState.Downloading)
        runCurrent()
        assertEquals(true to false, offers())
    }

    @Test
    fun filters_count_and_select_jobs() = runTest {
        val viewModel = viewModel()
        val states = listOf(JobState.Waiting, JobState.Downloading, JobState.Paused, JobState.Failed, JobState.Done, JobState.Done)
        val ids = states.mapIndexed { index, state -> insert(index + 1L, state = state, error = "Download failed".takeIf { state == JobState.Failed }) }
        runCurrent()

        val counts = viewModel.ui.value.counts
        assertEquals(mapOf(JobFilter.All to 6, JobFilter.Active to 3, JobFilter.Failed to 1, JobFilter.Done to 2), counts)
        assertEquals(ids, viewModel.ids())

        viewModel.setFilter(JobFilter.Active)
        runCurrent()
        assertEquals(ids.take(3), viewModel.ids())
        assertEquals(JobFilter.Active, viewModel.ui.value.filter)
        viewModel.setFilter(JobFilter.Failed)
        runCurrent()
        assertEquals(listOf(ids[3]), viewModel.ids())
        viewModel.setFilter(JobFilter.Done)
        runCurrent()
        assertEquals(ids.drop(4), viewModel.ids())
    }

    @Test
    fun row_lines_name_the_state() = runTest {
        val viewModel = viewModel()
        insert(1)
        insert(2, pages = 12, donePages = 2, state = JobState.Downloading)
        dao.insertJob(jobRow(3, pageCount = 12), listOf(page(3, 4, PageState.Done), page(3, 5, PageState.Waiting)))
        dao.setJobState(3, JobState.Downloading)
        insert(4, state = JobState.Downloading)
        insert(5, state = JobState.Paused)
        insert(6, state = JobState.Failed, error = "Pixiv no longer has this work")
        insert(7, donePages = 1, state = JobState.Done)
        insert(8, pages = 12, donePages = 12, state = JobState.Done)
        runCurrent()

        val rows = viewModel.rows()
        assertEquals(
            listOf("Waiting", "Image 3 of 12", "Image 6 of 12", "Downloading", "Paused", "Pixiv no longer has this work", "Saved", "Saved, 12 images"),
            rows.map { it.line },
        )
        assertEquals(listOf(false, false, false, false, false, true, false, false), rows.map { it.failed })
        assertEquals(listOf(false, false, false, false, false, false, true, true), rows.map { it.done })
        assertEquals(listOf(null, 2f / 12, 0.5f, 0f, null, null, null, null), rows.map { it.progress })
        assertEquals("Title 1", rows[0].title)
        assertEquals("Artist 1", rows[0].artistName)
        assertEquals(thumb(1), rows[0].thumbUrl)
    }

    @Test
    fun a_converting_job_says_converting() = runTest {
        val viewModel = viewModel()
        insertAnimation(1, JobState.Downloading)
        exports.value = mapOf(1L to ExportStep.Converting(5, 10))
        runCurrent()

        assertEquals("Converting", viewModel.rows().single().line)
        assertEquals(0.75f, viewModel.rows().single().progress)
    }

    @Test
    fun the_status_line_has_no_speed_while_only_converting() = runTest {
        val viewModel = viewModel()
        insertAnimation(1, JobState.Waiting)
        insertAnimation(2, JobState.Waiting)
        insertAnimation(3, JobState.Waiting)
        backgroundScope.launch { downloads.run() }
        runCurrent()
        assertEquals("Downloading 1 of 3", viewModel.ui.value.statusLine)

        exports.value = mapOf(1L to ExportStep.Converting(5, 10))
        runCurrent()
        assertEquals("Converting 1 of 3", viewModel.ui.value.statusLine)

        exports.value = mapOf(1L to ExportStep.Loading(Progress(50, 100)))
        runCurrent()
        assertEquals("Downloading 1 of 3", viewModel.ui.value.statusLine)
    }

    @Test
    fun an_animation_loading_its_zip_says_downloading() = runTest {
        val viewModel = viewModel()
        val job = insertAnimation(1, JobState.Downloading)
        runCurrent()
        assertEquals("Downloading", viewModel.rows().single().line)

        exports.value = mapOf(1L to ExportStep.Loading(Progress(50, 100)))
        runCurrent()
        assertEquals("Downloading", viewModel.rows().single().line)
        assertEquals(0.25f, viewModel.rows().single().progress)

        exports.value = mapOf(1L to ExportStep.Loading(Progress(100, 100)))
        runCurrent()
        assertEquals("Downloading", viewModel.rows().single().line)

        exports.value = mapOf(1L to ExportStep.Converting(5, 10))
        dao.setJobState(job, JobState.Paused)
        runCurrent()
        assertEquals("Paused", viewModel.rows().single().line)
    }

    @Test
    fun an_animation_fetching_original_frames_counts_frames() = runTest {
        val viewModel = viewModel()
        insertAnimation(1, JobState.Downloading)
        exports.value = mapOf(1L to ExportStep.Fetching(12, 86))
        runCurrent()

        assertEquals("12 of 86 frames", viewModel.rows().single().line)
        assertEquals(12f / 86 / 2, viewModel.rows().single().progress!!, 1e-6f)
    }

    @Test
    fun an_animation_saved_from_the_zip_instead_says_so() = runTest {
        val viewModel = viewModel()
        val job = insertAnimation(1, JobState.Downloading)
        dao.setJobNote(job, "Saved at 1920×1080: this device can't encode the original size")
        dao.setJobState(job, JobState.Done)
        runCurrent()

        val row = viewModel.rows().single()
        assertEquals("Saved at 1920×1080: this device can't encode the original size", row.line)
        assertTrue(row.done)
        assertEquals(false, row.failed)
    }

    @Test
    fun a_failed_row_offers_retry_and_an_active_row_cancel() = runTest {
        val viewModel = viewModel()
        val waiting = insert(1)
        val failed = insert(2, state = JobState.Failed, error = "Download failed")
        insert(3, state = JobState.Paused)
        insert(4, donePages = 1, state = JobState.Done)
        runCurrent()
        assertEquals(listOf(false to false, true to false, false to false, false to true), viewModel.rows().map { it.failed to it.done })

        viewModel.retry(failed)
        runCurrent()
        assertEquals("Waiting", viewModel.rows()[1].line)
        assertEquals(failed, viewModel.rows()[1].id)

        viewModel.cancel(waiting)
        runCurrent()
        assertEquals(listOf(failed, 3L, 4L), viewModel.ids())
    }

    @Test
    fun first_unfinished_is_the_first_row_not_done() = runTest {
        val viewModel = viewModel()
        insert(1, donePages = 1, state = JobState.Done)
        insert(2, donePages = 1, state = JobState.Done)
        val failed = insert(3, state = JobState.Failed, error = "Download failed")
        insert(4)
        runCurrent()
        assertEquals(2, viewModel.ui.value.firstUnfinished)

        viewModel.cancel(failed)
        viewModel.cancel(4)
        runCurrent()
        assertNull(viewModel.ui.value.firstUnfinished)
    }

    @Test
    fun entering_drops_rows_retained_under_a_filter_and_reports_the_first_unfinished_of_the_new_list() = runTest {
        val viewModel = viewModel()
        val first = insert(1)
        val second = insert(2)
        val third = insert(3)
        viewModel.setFilter(JobFilter.Active)
        runCurrent()
        dao.setJobState(first, JobState.Done)
        runCurrent()
        assertEquals(listOf(first, second, third), viewModel.ids())
        assertEquals(1, viewModel.ui.value.firstUnfinished)
        val seen = viewModel.ui.value.generation

        viewModel.enter()
        runCurrent()

        val ui = viewModel.ui.value
        assertTrue(ui.generation > seen)
        assertEquals(listOf(second, third), ui.rows.map { it.id })
        assertEquals(0, ui.firstUnfinished)
    }

    @Test
    fun opening_a_done_job_asks_for_its_file() = runTest {
        val viewModel = viewModel()
        val opened = collectOpens(viewModel)
        insert(1, pages = 2, donePages = 2, state = JobState.Done)
        savedPages = mapOf(1L to mapOf(0 to savedUri(1, 0), 1 to savedUri(1, 1)))
        runCurrent()

        viewModel.open(viewModel.rows().single())
        runCurrent()

        assertEquals(listOf(OpenTarget.File(savedUri(1, 0))), opened)
        assertEquals(emptyList<Long>(), api.calls)
    }

    @Test
    fun opening_a_done_job_whose_file_is_gone_opens_the_work() = runTest {
        val viewModel = viewModel()
        val opened = collectOpens(viewModel)
        store.merge(listOf(work(1)), listOf(user(10)))
        insert(1, donePages = 1, state = JobState.Done)
        insert(2)
        store.merge(listOf(work(2)), listOf(user(10)))
        runCurrent()

        viewModel.open(viewModel.rows()[0])
        runCurrent()
        viewModel.open(viewModel.rows()[1])
        runCurrent()

        assertEquals(listOf(1L, 2L), opened.map { (it as OpenTarget.Work).workId })
        val key = (opened.last() as OpenTarget.Work).feedKey
        assertEquals(listOf(2L), feeds.get(key)?.state?.value?.ids)
        assertEquals(emptyList<Long>(), api.calls)
    }

    @Test
    fun opening_an_unknown_work_loads_it_first() = runTest {
        val viewModel = viewModel()
        val opened = collectOpens(viewModel)
        val job = insert(1)
        api.gate = CompletableDeferred()
        runCurrent()

        viewModel.open(viewModel.rows().single())
        runCurrent()
        assertEquals(job, viewModel.opening.value)
        viewModel.open(viewModel.rows().single())
        runCurrent()
        assertEquals(listOf(1L), api.calls)
        assertEquals(emptyList<OpenTarget>(), opened)

        api.gate?.complete(Unit)
        runCurrent()
        assertNull(viewModel.opening.value)
        assertNotNull(store.works.value[1L])
        assertNotNull(store.users.value[10L])
        assertEquals(1L, (opened.single() as OpenTarget.Work).workId)
    }

    @Test
    fun a_failed_load_shows_a_message_and_opens_nothing() = runTest {
        val viewModel = viewModel()
        val opened = collectOpens(viewModel)
        val shown = mutableListOf<String>()
        backgroundScope.launch { messages.events.collect { shown += it } }
        val job = insert(1)
        api.failure = IOException("offline")
        runCurrent()

        viewModel.open(viewModel.rows().single())
        runCurrent()

        assertEquals(listOf("No connection"), shown)
        assertEquals(emptyList<OpenTarget>(), opened)
        assertNull(viewModel.opening.value)
        assertEquals(listOf(job), viewModel.ids())
    }

    @Test
    fun the_tab_count_is_every_job_not_done() {
        val states = listOf(JobState.Waiting, JobState.Downloading, JobState.Paused, JobState.Failed, JobState.Done)
        assertEquals("4", downloadsBadge(states.mapIndexed { index, state -> job(index + 1L, state) }))
        assertNull(downloadsBadge(listOf(job(1, JobState.Done))))
        assertNull(downloadsBadge(emptyList()))
        assertEquals("99", downloadsBadge(List(99) { job(it + 1L, JobState.Waiting) }))
        assertEquals("99+", downloadsBadge(List(100) { job(it + 1L, JobState.Failed) }))
    }

    private fun TestScope.collectOpens(viewModel: DownloadsViewModel): List<OpenTarget> {
        val opened = mutableListOf<OpenTarget>()
        backgroundScope.launch { viewModel.opens.collect { opened += it } }
        return opened
    }

    private suspend fun insert(
        workId: Long,
        pages: Int = 1,
        donePages: Int = 0,
        state: JobState = JobState.Waiting,
        error: String? = null,
    ): Long {
        val rows = List(pages) { page(workId, it, if (it < donePages) PageState.Done else PageState.Waiting) }
        val id = dao.insertJob(jobRow(workId, pageCount = pages), rows)
        if (state != JobState.Waiting) dao.setJobState(id, state, error)
        return id
    }

    private suspend fun insertAnimation(workId: Long, state: JobState): Long {
        val animationUrl = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/${workId}_ugoira0.jpg"
        val id = dao.insertJob(jobRow(workId, pageCount = 1), listOf(PageRow(0, 0, animationUrl, PageState.Waiting, null)))
        dao.setJobState(id, state, null)
        return id
    }

    private fun job(id: Long, state: JobState) = JobWithPages(jobRow(id, 1).copy(id = id, state = state), emptyList())

    private fun jobRow(workId: Long, pageCount: Int) = JobRow(
        workId = workId,
        title = "Title $workId",
        artistName = "Artist $workId",
        thumbUrl = thumb(workId),
        pageCount = pageCount,
        state = JobState.Waiting,
        error = null,
    )

    private fun page(workId: Long, page: Int, state: PageState) =
        PageRow(0, page, url(workId, page), state, savedUri(workId, page).takeIf { state == PageState.Done })

    private fun thumb(workId: Long) = "https://i.pximg.net/c/360x360_70/img-master/img/2026/01/01/00/00/00/${workId}_p0_square1200.jpg"

    private fun url(workId: Long, page: Int) = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/${workId}_p$page.png"

    private fun savedUri(workId: Long, page: Int) = "content://media/external/images/media/${workId * 100 + page}"

    private object NoCache : OriginalCache {
        override fun file(url: String): File? = null
        override fun store(url: String, part: File): File = error("unused")
    }
}
