package dev.sprax.emakimono

import dev.sprax.emakimono.animation.AnimationExport
import dev.sprax.emakimono.animation.DamagedFrameException
import dev.sprax.emakimono.animation.OriginalExport
import dev.sprax.emakimono.animation.OriginalSizeRefusedException
import dev.sprax.emakimono.animation.SAVED_AT_ZIP_SIZE
import dev.sprax.emakimono.animation.usesOriginalFrames
import dev.sprax.emakimono.data.settings.AnimationFormat
import dev.sprax.emakimono.data.api.HttpClients
import dev.sprax.emakimono.data.api.ImageReferer
import dev.sprax.emakimono.data.api.RateGate
import dev.sprax.emakimono.data.api.RateGateInterceptor
import dev.sprax.emakimono.data.api.appApi
import dev.sprax.emakimono.data.api.gatedApiCall
import dev.sprax.emakimono.data.settings.FileNaming
import dev.sprax.emakimono.data.model.workIdOf
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.model.WorkType
import dev.sprax.emakimono.download.DownloadQueue
import dev.sprax.emakimono.download.Downloads
import dev.sprax.emakimono.download.FakeDownloadDao
import dev.sprax.emakimono.download.FakeSavedFiles
import dev.sprax.emakimono.download.FetchedPage
import dev.sprax.emakimono.download.JobState
import dev.sprax.emakimono.download.JobWithPages
import dev.sprax.emakimono.download.OriginalCache
import dev.sprax.emakimono.download.Originals
import dev.sprax.emakimono.download.downloadTo
import dev.sprax.emakimono.download.fileName
import dev.sprax.emakimono.download.gatedPageFetcher
import dev.sprax.emakimono.download.PageState
import dev.sprax.emakimono.download.statusLine
import java.io.File
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import okio.BufferedSink
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadRehearsalTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val images = ImageServer()
    private val dao = FakeDownloadDao()
    private val saved = FakeSavedFiles()
    private val online = MutableStateFlow(true)
    private val loopback = HttpClients.base().newBuilder().dns { listOf(InetAddress.getLoopbackAddress()) }.build()
    private val transferScopes = mutableListOf<CoroutineScope>()
    private var encodes = 0
    private var format = AnimationFormat.Mp4
    private var refuseOriginalSize = false
    private var originalFrames = emptyList<ByteArray>()
    private lateinit var cache: DirectoryCache
    private lateinit var partsDir: File

    @Before fun setUp() {
        server.dispatcher = images
        server.start(InetAddress.getLoopbackAddress(), 0)
        cache = DirectoryCache(folder.newFolder("images"))
        partsDir = folder.root.resolve("transfers")
    }

    @After fun tearDown() {
        images.release.countDown()
        transferScopes.forEach { it.cancel() }
        server.close()
    }

    private class App(
        val originals: Originals,
        val queue: DownloadQueue,
        val downloads: Downloads,
        val originalExport: OriginalExport,
        val gate: RateGate,
        val apiGate: RateGate,
        private val process: CoroutineScope,
        private val transfers: CoroutineScope,
    ) {
        fun runQueue(): Job = process.launch { downloads.run() }

        fun kill() {
            process.cancel()
            transfers.cancel()
        }
    }

    private fun TestScope.app(): App {
        val process = CoroutineScope(backgroundScope.coroutineContext + Job(backgroundScope.coroutineContext.job))
        val transfers = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { transferScopes += it }
        val gate = RateGate("i.pximg.net", { testScheduler.currentTime }, {})
        val client = HttpClients.download(loopback, ImageReferer(), listOf(gate))
        val apiGate = RateGate("app-api.pixiv.net", { testScheduler.currentTime }, {})
        val api = appApi(loopback.newBuilder().addInterceptor(RateGateInterceptor(apiGate)).build(), "http://app-api.pixiv.net:${server.port}/")
        val originals = Originals(cache, partsDir, transfers)
        val encoding = Mutex()
        val export = AnimationExport(
            { workId -> gatedApiCall(apiGate) { api.animation(workId) } },
            { url -> originals.fetch(url, client) },
            { _, _, out, _ -> encodes++; out.writeText("mp4") },
            folder.root.resolve("animations"),
            originals.progress,
            process,
            encoding,
        )
        val originalExport = OriginalExport(
            { workId -> gatedApiCall(apiGate) { api.animation(workId) } },
            { url, into -> downloadTo(client, url, into) },
            { frames, _, out, _ ->
                if (refuseOriginalSize) throw OriginalSizeRefusedException(IllegalStateException("configure"))
                frames.firstOrNull { it.readText() == DAMAGED }?.let { throw DamagedFrameException(it.path, null) }
                originalFrames = frames.map { it.readBytes() }
                out.writeText("original mp4")
            },
            export::mp4,
            folder.root.resolve("frames"),
            encoding,
        )
        val fetcher = gatedPageFetcher(gate) { url, job ->
            val workId = workIdOf(url)
            when {
                workId == null -> FetchedPage(originals.fetch(url, client))
                usesOriginalFrames(format, job.width, job.height) -> originalExport.mp4(workId, url)
                else -> FetchedPage(export.mp4(workId))
            }
        }
        val queue = DownloadQueue(
            dao, fetcher, saved, online, { apiGate.awaitOpen(); gate.awaitOpen() }, process, MutableStateFlow(2), originalExport::discard,
        )
        val downloads = Downloads(queue, dao, originals, export.steps, online, {}, process)
        return App(originals, queue, downloads, originalExport, gate, apiGate, process, transfers)
    }

    // OkHttp answers on its own threads; poll them briefly while virtual time moves on for the queue's waits.
    private suspend fun TestScope.awaitReal(what: String, condition: suspend () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (true) {
            runCurrent()
            if (condition()) return
            check(System.nanoTime() < deadline) { "timed out waiting for $what" }
            Thread.sleep(2)
            advanceTimeBy(STEP_MS)
        }
    }

    private suspend fun jobs(): List<JobWithPages> = dao.jobs()

    private suspend fun job(workId: Long): JobWithPages = jobs().single { it.job.workId == workId }

    @Test fun a_twelve_page_job_killed_at_page_seven_resumes_there() = runTest {
        val work = work(1, 12)
        images.script(url(1, 6), { held(url(1, 6)) })
        val first = app()
        first.downloads.enqueue(work, ARTIST, work.pages.indices.toList())
        first.runQueue()
        awaitReal("bytes of page 7") { (first.originals.progress.value[url(1, 6)]?.bytes ?: 0) >= HELD_BYTES }

        first.kill()
        awaitReal("the cancelled transfer") { url(1, 6) !in first.originals.progress.value }
        assertEquals(6, saved.saves.size)
        assertEquals(HELD_BYTES.toLong(), partsDir.listFiles()!!.single().length())

        val second = app()
        val run = second.runQueue()
        awaitReal("the resumed job") { run.isCompleted }

        for (page in 0..5) assertEquals(listOf<String?>(null), images.ranges(url(1, page)))
        assertEquals(listOf(null, "bytes=$HELD_BYTES-"), images.ranges(url(1, 6)))
        assertEquals((0..11).toList(), saved.saves.map { it.page })
        assertArrayEquals(bytesOf(url(1, 6)), cache.file(url(1, 6))!!.readBytes())
        val job = jobs().single()
        assertEquals(JobState.Done, job.job.state)
        assertEquals(List(12) { PageState.Done }, job.pages.map { it.state })
        assertTrue(images.requests.all { it.headers["Referer"] == "https://app-api.pixiv.net/" })
    }

    @Test fun a_viewer_fetch_joins_a_running_download_and_leaving_it_does_not_cancel() = runTest {
        val work = work(1, 1)
        images.script(url(1, 0), { held(url(1, 0)) })
        val app = app()
        app.downloads.enqueue(work, ARTIST, listOf(0))
        val run = app.runQueue()
        awaitReal("the download's first bytes") { (app.originals.progress.value[url(1, 0)]?.bytes ?: 0) >= HELD_BYTES }

        val viewerClient = loopback.newBuilder().addInterceptor(ImageReferer()).build()
        val staying = backgroundScope.async { app.originals.fetch(url(1, 0), viewerClient) }
        val leaving = backgroundScope.launch { app.originals.fetch(url(1, 0), viewerClient) }
        runCurrent()
        assertTrue(staying.isActive && leaving.isActive)
        leaving.cancel()
        runCurrent()
        images.release.countDown()
        awaitReal("the viewer's image") { staying.isCompleted }
        awaitReal("the download") { run.isCompleted }

        assertArrayEquals(bytesOf(url(1, 0)), staying.await().readBytes())
        assertEquals(1, images.requests.size)
        assertEquals(listOf(0), saved.saves.map { it.page })
        assertArrayEquals(bytesOf(url(1, 0)), cache.file(url(1, 0))!!.readBytes())
        assertEquals(JobState.Done, job(1).job.state)
    }

    @Test fun a_rate_limit_mid_queue_fails_nothing() = runTest {
        val work = work(1, 5)
        images.script(url(1, 2), { rateLimited() }, { rateLimited() }, { rateLimited() })
        val app = app()
        val lines = mutableListOf<String?>()
        backgroundScope.launch { app.downloads.status.collect { lines += statusLine(it) } }
        app.downloads.enqueue(work, ARTIST, work.pages.indices.toList())
        val run = app.runQueue()

        awaitReal("the rate limit hold") { lines.lastOrNull() == "Waiting for Pixiv" }
        assertEquals(2, saved.saves.size)
        val requests = images.requests.size
        advanceTimeBy(app.gate.closedUntil.value!! - testScheduler.currentTime - 1_000)
        runCurrent()
        Thread.sleep(100)
        assertEquals(requests, images.requests.size)
        assertEquals("Waiting for Pixiv", lines.last())
        awaitReal("the queue") { run.isCompleted }

        assertNull(job(1).job.error)
        assertEquals(JobState.Done, job(1).job.state)
        assertEquals((0..4).toList(), saved.saves.map { it.page })
        assertEquals(List(4) { null }, images.ranges(url(1, 2)))
        for (page in listOf(0, 1, 3, 4)) assertEquals(1, images.ranges(url(1, page)).size)
    }

    @Test fun rate_limit_403s_on_one_page_count_no_attempt_and_fail_nothing() = runTest {
        val work = work(1, 3)
        images.script(url(1, 1), { rateLimit403() }, { rateLimit403() }, { rateLimit403() })
        val app = app()
        val lines = mutableListOf<String?>()
        backgroundScope.launch { app.downloads.status.collect { lines += statusLine(it) } }
        app.downloads.enqueue(work, ARTIST, work.pages.indices.toList())
        val run = app.runQueue()

        awaitReal("the rate limit hold") { lines.lastOrNull() == "Waiting for Pixiv" }
        awaitReal("the queue") { run.isCompleted }

        assertNull(job(1).job.error)
        assertEquals(JobState.Done, job(1).job.state)
        assertEquals((0..2).toList(), saved.saves.map { it.page })
        assertEquals(4, images.ranges(url(1, 1)).size)
    }

    @Test fun offline_mid_queue_fails_nothing() = runTest {
        val work = work(1, 4)
        images.script(url(1, 1), ::lostConnection, ::lostConnection, ::lostConnection)
        val app = app()
        val lines = mutableListOf<String?>()
        backgroundScope.launch { app.downloads.status.collect { lines += statusLine(it) } }
        app.downloads.enqueue(work, ARTIST, work.pages.indices.toList())
        val run = app.runQueue()

        repeat(3) { outage ->
            awaitReal("outage ${outage + 1}") { lines.lastOrNull() == "Waiting for a connection" }
            val requests = images.requests.size
            advanceTimeBy(TWO_MINUTES_MS)
            runCurrent()
            assertEquals(requests, images.requests.size)
            assertEquals(JobState.Downloading, job(1).job.state)
            online.value = true
        }
        awaitReal("the queue") { run.isCompleted }

        val cut = CUT_BYTES
        assertEquals(listOf(null, "bytes=$cut-", "bytes=${2 * cut}-", "bytes=${3 * cut}-"), images.ranges(url(1, 1)))
        assertArrayEquals(bytesOf(url(1, 1)), cache.file(url(1, 1))!!.readBytes())
        assertEquals((0..3).toList(), saved.saves.map { it.page })
        assertEquals(JobState.Done, job(1).job.state)
        assertNull(job(1).job.error)
    }

    @Test fun a_work_deleted_on_pixiv_fails_only_its_job() = runTest {
        images.script(url(2, 0), { notFound() }, { notFound() }, { notFound() })
        val app = app()
        app.downloads.enqueue(work(1, 2), ARTIST, listOf(0, 1))
        app.downloads.enqueue(work(2, 2), ARTIST, listOf(0, 1))
        app.downloads.enqueue(work(3, 1), ARTIST, listOf(0))
        val run = app.runQueue()
        awaitReal("the queue") { run.isCompleted }

        assertEquals(listOf(JobState.Done, JobState.Failed, JobState.Done), jobs().map { it.job.state })
        assertEquals("Pixiv returned 404", job(2).job.error)
        assertEquals(listOf(PageState.Failed, PageState.Waiting), job(2).pages.map { it.state })
        assertEquals(3, images.ranges(url(2, 0)).size)
        assertEquals(0, images.ranges(url(2, 1)).size)
        assertEquals(listOf(1L, 1L, 3L), saved.saves.map { it.workId }.sorted())
    }

    @Test fun an_animation_downloads_resumes_and_converts_once() = runTest {
        images.script(largeZip(9), ::lostConnection)
        val app = app()
        val lines = mutableListOf<String?>()
        backgroundScope.launch { app.downloads.status.collect { lines += statusLine(it) } }
        app.downloads.enqueue(animatedWork(9), ARTIST, listOf(0))
        val run = app.runQueue()

        awaitReal("the outage") { lines.lastOrNull() == "Waiting for a connection" }
        assertEquals(JobState.Downloading, job(9).job.state)
        online.value = true
        awaitReal("the queue") { run.isCompleted }

        assertEquals(listOf(null, "bytes=$CUT_BYTES-"), images.ranges(largeZip(9)))
        assertEquals(0, images.ranges(largeZip(9).replace("1920x1080", "600x600")).size)
        assertArrayEquals(bytesOf(largeZip(9)), cache.file(largeZip(9))!!.readBytes())
        assertEquals(1, encodes)
        val save = saved.saves.single()
        assertEquals("Invented title 9_9_p0.mp4", fileName(FileNaming.ArtistTitle, save.title, save.workId, save.page, 1, save.url))
        assertEquals(JobState.Done, job(9).job.state)
        assertNull(job(9).job.error)
    }

    @Test fun a_rate_limited_animation_metadata_call_holds_the_job() = runTest {
        images.api.addAll(listOf(rateLimited(), rateLimited(), rateLimited(), metadata(9)))
        val app = app()
        val lines = mutableListOf<String?>()
        backgroundScope.launch { app.downloads.status.collect { lines += statusLine(it) } }
        app.downloads.enqueue(animatedWork(9), ARTIST, listOf(0))
        val run = app.runQueue()

        awaitReal("the rate limit hold") { lines.lastOrNull() == "Waiting for Pixiv" }
        assertTrue(app.apiGate.closedUntil.value != null)
        awaitReal("the queue") { run.isCompleted }

        assertEquals(4, images.requests.count { it.url.encodedPath == "/v1/ugoira/metadata" })
        assertEquals(1, images.ranges(largeZip(9)).size)
        assertEquals(1, encodes)
        assertEquals(JobState.Done, job(9).job.state)
        assertNull(job(9).job.error)
    }

    @Test fun original_frames_are_fetched_in_order_with_the_referer_and_removed_once_saved() = runTest {
        format = AnimationFormat.Mp4OriginalSize
        val app = app()
        app.downloads.enqueue(largeAnimatedWork(9), ARTIST, listOf(0))
        val run = app.runQueue()
        awaitReal("the queue") { run.isCompleted }

        val frameRequests = images.requests.filter { it.url.encodedPath.startsWith("/img-original/") }
        assertEquals((0..2).map { pathOf(frame(9, it)) }, frameRequests.map { it.url.encodedPath })
        assertTrue(frameRequests.all { it.headers["Referer"] == "https://app-api.pixiv.net/" })
        assertEquals(0, images.ranges(largeZip(9)).size)
        assertEquals((0..2).map { bytesOf(frame(9, it)).toList() }, originalFrames.map { it.toList() })
        assertEquals(0, encodes)
        assertEquals(JobState.Done, job(9).job.state)
        assertNull(job(9).job.error)
        assertEquals(listOf(9L), saved.saves.map { it.workId })
        assertTrue(framesDir().listFiles().isNullOrEmpty())
    }

    @Test fun a_missing_frame_fails_the_job_and_retry_fetches_only_the_missing_frames() = runTest {
        format = AnimationFormat.Mp4OriginalSize
        images.script(frame(9, 1), { notFound() }, { notFound() }, { notFound() })
        val app = app()
        app.downloads.enqueue(largeAnimatedWork(9), ARTIST, listOf(0))
        val run1 = app.runQueue()
        awaitReal("the queue") { run1.isCompleted }

        assertEquals(JobState.Failed, job(9).job.state)
        assertEquals("Pixiv returned 404", job(9).job.error)
        assertEquals(listOf(1, 3, 0), (0..2).map { images.ranges(frame(9, it)).size })
        assertTrue(saved.saves.isEmpty())

        app.downloads.retry(job(9).job.id)
        val run2 = app.runQueue()
        awaitReal("the retried queue") { run2.isCompleted }

        assertEquals(listOf(1, 4, 1), (0..2).map { images.ranges(frame(9, it)).size })
        assertEquals(JobState.Done, job(9).job.state)
        assertNull(job(9).job.error)
    }

    @Test fun a_rate_limited_frame_waits_for_pixiv_and_continues() = runTest {
        format = AnimationFormat.Mp4OriginalSize
        images.script(frame(9, 1), { rateLimited() })
        val app = app()
        val lines = mutableListOf<String?>()
        backgroundScope.launch { app.downloads.status.collect { lines += statusLine(it) } }
        app.downloads.enqueue(largeAnimatedWork(9), ARTIST, listOf(0))
        val run = app.runQueue()

        awaitReal("the rate limit hold") { lines.lastOrNull() == "Waiting for Pixiv" }
        assertEquals(listOf(1, 1, 0), (0..2).map { images.ranges(frame(9, it)).size })
        awaitReal("the queue") { run.isCompleted }

        assertEquals(listOf(1, 2, 1), (0..2).map { images.ranges(frame(9, it)).size })
        assertEquals(JobState.Done, job(9).job.state)
        assertNull(job(9).job.error)
    }

    @Test fun pausing_keeps_the_fetched_frames_and_resuming_fetches_only_the_rest() = runTest {
        format = AnimationFormat.Mp4OriginalSize
        images.script(frame(9, 2), { held(frame(9, 2)) })
        val app = app()
        app.downloads.enqueue(largeAnimatedWork(9), ARTIST, listOf(0))
        val run = app.runQueue()
        awaitReal("frames 0 and 1") { images.ranges(frame(9, 2)).isNotEmpty() && framesOf(9) == listOf("0", "1") }

        app.downloads.pauseAll()
        awaitReal("the paused queue") { run.isCompleted }
        assertEquals(listOf("0", "1"), framesOf(9))

        app.downloads.resumeAll()
        val run3 = app.runQueue()
        awaitReal("the resumed queue") { run3.isCompleted }

        assertEquals(listOf(1, 1, 2), (0..2).map { images.ranges(frame(9, it)).size })
        assertEquals(JobState.Done, job(9).job.state)
        assertTrue(framesDir().listFiles().isNullOrEmpty())
    }

    @Test fun cancelling_removes_the_fetched_frames() = runTest {
        format = AnimationFormat.Mp4OriginalSize
        images.script(frame(9, 2), { held(frame(9, 2)) })
        val app = app()
        app.downloads.enqueue(largeAnimatedWork(9), ARTIST, listOf(0))
        app.runQueue()
        awaitReal("frames 0 and 1") { images.ranges(frame(9, 2)).isNotEmpty() && framesOf(9) == listOf("0", "1") }

        app.downloads.cancel(job(9).job.id)
        awaitReal("the removed frames") { !framesDir().resolve("9").exists() }

        assertTrue(jobs().isEmpty())
        assertTrue(saved.saves.isEmpty())
    }

    @Test fun an_original_size_the_device_cannot_encode_is_saved_from_the_zip_with_a_note() = runTest {
        format = AnimationFormat.Mp4OriginalSize
        refuseOriginalSize = true
        val app = app()
        app.downloads.enqueue(largeAnimatedWork(9), ARTIST, listOf(0))
        val run4 = app.runQueue()
        awaitReal("the queue") { run4.isCompleted }

        assertEquals(1, images.ranges(largeZip(9)).size)
        assertEquals(1, encodes)
        assertEquals(JobState.Done, job(9).job.state)
        assertEquals(SAVED_AT_ZIP_SIZE, job(9).job.note)
        assertNull(job(9).job.error)
        assertEquals(listOf(9L), saved.saves.map { it.workId })
        assertTrue(framesDir().listFiles().isNullOrEmpty())
    }

    @Test fun under_original_size_a_work_that_fits_1920_by_1080_goes_through_the_zip() = runTest {
        format = AnimationFormat.Mp4OriginalSize
        val app = app()
        app.downloads.enqueue(animatedWork(9).copy(width = 1920, height = 1080), ARTIST, listOf(0))
        val run5 = app.runQueue()
        awaitReal("the queue") { run5.isCompleted }

        assertEquals(1, images.ranges(largeZip(9)).size)
        assertEquals(0, images.requests.count { it.url.encodedPath.startsWith("/img-original/") })
        assertEquals(1, encodes)
        assertEquals(JobState.Done, job(9).job.state)
        assertNull(job(9).job.note)
    }

    private fun largeAnimatedWork(id: Long) = animatedWork(id).copy(width = 2000, height = 1016)

    @Test fun frames_left_by_a_failed_job_are_removed_when_it_is_saved_from_the_zip_instead() = runTest {
        format = AnimationFormat.Mp4OriginalSize
        images.script(frame(9, 1), { notFound() }, { notFound() }, { notFound() })
        val app = app()
        app.downloads.enqueue(largeAnimatedWork(9), ARTIST, listOf(0))
        val run = app.runQueue()
        awaitReal("the failed queue") { run.isCompleted }
        assertEquals(listOf("0"), framesOf(9))

        format = AnimationFormat.Mp4
        app.downloads.retry(job(9).job.id)
        val retried = app.runQueue()
        awaitReal("the retried queue") { retried.isCompleted }

        assertEquals(JobState.Done, job(9).job.state)
        assertEquals(1, images.ranges(largeZip(9)).size)
        awaitReal("the removed frames") { framesDir().listFiles().isNullOrEmpty() }
    }

    @Test fun a_damaged_frame_is_fetched_again_alone() = runTest {
        format = AnimationFormat.Mp4OriginalSize
        images.script(frame(9, 1), { damaged() })
        val app = app()
        app.downloads.enqueue(largeAnimatedWork(9), ARTIST, listOf(0))
        val run = app.runQueue()
        awaitReal("the queue") { run.isCompleted }

        assertEquals(listOf(1, 2, 1), (0..2).map { images.ranges(frame(9, it)).size })
        assertEquals(JobState.Done, job(9).job.state)
        assertEquals((0..2).map { bytesOf(frame(9, it)).toList() }, originalFrames.map { it.toList() })
    }

    @Test fun a_frame_damaged_every_time_fails_the_job_without_fetching_the_others_again() = runTest {
        format = AnimationFormat.Mp4OriginalSize
        images.script(frame(9, 1), { damaged() }, { damaged() }, { damaged() })
        val app = app()
        app.downloads.enqueue(largeAnimatedWork(9), ARTIST, listOf(0))
        val run = app.runQueue()
        awaitReal("the queue") { run.isCompleted }

        assertEquals(listOf(1, 3, 1), (0..2).map { images.ranges(frame(9, it)).size })
        assertEquals(JobState.Failed, job(9).job.state)
        assertEquals("The animation's files are damaged", job(9).job.error)
        assertEquals(listOf("0", "2"), framesOf(9))
    }

    private fun damaged() = MockResponse.Builder().body(DAMAGED).build()

    private fun framesDir() = folder.root.resolve("frames")

    private fun framesOf(id: Long): List<String> = framesDir().resolve("$id").list()?.filterNot { it.endsWith(".part") }?.sorted().orEmpty()

    private fun frame(id: Long, n: Int) = animationUrl(id).replace("_ugoira0.", "_ugoira$n.")

    private fun pathOf(url: String) = url.substringAfter(":${server.port}")

    private fun largeZip(id: Long) =
        "http://i.pximg.net:${server.port}/img-zip-ugoira/img/2026/01/01/00/00/00/${id}_ugoira1920x1080.zip"

    private fun animationUrl(id: Long) =
        "http://i.pximg.net:${server.port}/img-original/img/2026/01/01/00/00/00/${id}_ugoira0.jpg"

    private fun animatedWork(id: Long) = work(id, 1).copy(
        type = WorkType.Ugoira,
        pages = listOf(WorkPage("https://i.pximg.net/c/250x250/${id}_square.jpg", "m", "l", animationUrl(id))),
    )

    private fun metadata(id: Long): MockResponse {
        val small = largeZip(id).replace("1920x1080", "600x600")
        val frames = (0..2).joinToString(",") { """{"file":"00000$it.jpg","delay":100}""" }
        return MockResponse.Builder()
            .addHeader("Content-Type", "application/json")
            .body("""{"ugoira_metadata":{"zip_urls":{"medium":"$small"},"frames":[$frames]}}""")
            .build()
    }

    private fun url(id: Long, page: Int) =
        "http://i.pximg.net:${server.port}/img-original/img/2026/01/01/00/00/00/${id}_p$page.png"

    private fun work(id: Long, pages: Int) = Work(
        id = id,
        title = "Invented title $id",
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

    private fun bytesOf(url: String) = imageBytes(url.substringAfter(":${server.port}"))

    private fun held(url: String) = MockResponse.Builder().body(HeldBody(bytesOf(url), images.release)).build()

    private fun rateLimited() = MockResponse.Builder().code(429).addHeader("Retry-After", "20").build()

    private fun rateLimit403() = MockResponse.Builder().code(403).body("""{"error":{"message":"Rate Limit"}}""").build()

    private fun notFound() = MockResponse.Builder().code(404).build()

    private fun lostConnection(request: RecordedRequest): MockResponse {
        online.value = false
        val bytes = imageBytes(request.url.encodedPath)
        val from = rangeStart(request)
        return MockResponse.Builder()
            .code(206)
            .addHeader("Content-Range", "bytes $from-${bytes.size - 1}/${bytes.size}")
            .body(Buffer().write(bytes, from, CUT_BYTES))
            .setHeader("Content-Length", bytes.size - from)
            .onResponseEnd(SocketEffect.ShutdownConnection)
            .build()
    }

    private inner class ImageServer : Dispatcher() {
        val requests = CopyOnWriteArrayList<RecordedRequest>()
        val api = ConcurrentLinkedQueue<MockResponse>()
        val release = CountDownLatch(1)
        private val scripts = ConcurrentHashMap<String, ConcurrentLinkedQueue<(RecordedRequest) -> MockResponse>>()

        fun script(url: String, vararg responses: (RecordedRequest) -> MockResponse) {
            scripts.getOrPut(pathOf(url)) { ConcurrentLinkedQueue() }.addAll(responses)
        }

        fun ranges(url: String): List<String?> =
            requests.filter { it.url.encodedPath == pathOf(url) }.map { it.headers["Range"] }

        override fun dispatch(request: RecordedRequest): MockResponse {
            requests += request
            if (request.url.encodedPath.startsWith("/v1/")) return api.poll() ?: metadata(9)
            scripts[request.url.encodedPath]?.poll()?.let { return it(request) }
            val bytes = imageBytes(request.url.encodedPath)
            val from = rangeStart(request)
            if (from == 0) return MockResponse.Builder().body(Buffer().write(bytes)).build()
            return MockResponse.Builder()
                .code(206)
                .addHeader("Content-Range", "bytes $from-${bytes.size - 1}/${bytes.size}")
                .body(Buffer().write(bytes, from, bytes.size - from))
                .build()
        }

        private fun pathOf(url: String) = url.substringAfter("i.pximg.net:").substringAfter('/').let { "/$it" }
    }

    private class HeldBody(private val bytes: ByteArray, private val release: CountDownLatch) : MockResponseBody {
        override val contentLength = bytes.size.toLong()

        override fun writeTo(sink: BufferedSink) {
            sink.write(bytes, 0, HELD_BYTES).flush()
            release.await(10, TimeUnit.SECONDS)
            sink.write(bytes, HELD_BYTES, bytes.size - HELD_BYTES).flush()
        }
    }

    private class DirectoryCache(private val dir: File) : OriginalCache {
        override fun file(url: String): File? = dir.resolve(key(url)).takeIf { it.exists() }

        override fun store(url: String, part: File): File {
            val file = dir.resolve(key(url))
            part.copyTo(file, overwrite = true)
            part.delete()
            return file
        }

        private fun key(url: String) = url.hashCode().toUInt().toString(16)
    }

    private companion object {
        const val ARTIST = "Invented artist"
        const val DAMAGED = "not an image"
        const val IMAGE_BYTES = 4_000
        const val HELD_BYTES = 1_000
        const val CUT_BYTES = 300
        const val STEP_MS = 250L
        const val TWO_MINUTES_MS = 120_000L

        fun imageBytes(path: String) = Random(path.hashCode()).nextBytes(IMAGE_BYTES)

        fun rangeStart(request: RecordedRequest): Int =
            request.headers["Range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
    }
}
