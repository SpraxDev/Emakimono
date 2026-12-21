package dev.sprax.emakimono.download

import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okio.Buffer
import okio.BufferedSink
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class OriginalsTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val transferScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val release = CountDownLatch(1)
    private val image = Random(7).nextBytes(1000)
    private val client = OkHttpClient()
    private lateinit var cache: DirectoryCache
    private lateinit var partsDir: File
    private lateinit var originals: Originals
    private lateinit var url: String

    @Before fun setUp() {
        server.start(InetAddress.getLoopbackAddress(), 0)
        url = server.url("/img-original/img/2026/01/01/00/00/00/1000_p0.png").toString()
        cache = DirectoryCache(folder.newFolder("cache"))
        partsDir = folder.root.resolve("transfers")
        originals = Originals(cache, partsDir, transferScope)
    }

    @After fun tearDown() {
        release.countDown()
        transferScope.cancel()
        server.close()
    }

    @Test fun the_sweep_deletes_old_part_files_and_keeps_fresh_ones() {
        val now = System.currentTimeMillis()
        partsDir.mkdirs()
        val old = partsDir.resolve("old.part").apply { writeBytes(image); setLastModified(now - 8 * DAY_MS) }
        val fresh = partsDir.resolve("fresh.part").apply { writeBytes(image); setLastModified(now - 6 * DAY_MS) }

        originals.sweepOldParts()

        assertTrue(!old.exists())
        assertTrue(fresh.exists())
    }

    @Test fun a_cached_original_needs_no_request() = runTest {
        val cached = cache.store(url, folder.newFile().apply { writeBytes(image) })

        assertEquals(cached, originals.fetch(url, client))
        assertEquals(0, server.requestCount)
    }

    @Test fun two_callers_get_the_file_from_one_request() = runTest {
        server.enqueue(held())

        val first = async { originals.fetch(url, client) }
        val second = async { originals.fetch(url, OkHttpClient()) }
        runCurrent()
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
        release.countDown()

        val file = first.await()
        assertEquals(file, second.await())
        assertArrayEquals(image, file.readBytes())
        assertEquals(1, server.requestCount)
    }

    @Test fun cancelling_one_caller_keeps_the_transfer_for_the_other() = runTest {
        server.enqueue(held())

        val first = async { originals.fetch(url, client) }
        val second = async { originals.fetch(url, client) }
        runCurrent()
        awaitBytes(100)
        first.cancel()
        runCurrent()
        release.countDown()

        assertArrayEquals(image, second.await().readBytes())
        assertTrue(first.isCancelled)
        assertEquals(1, server.requestCount)
    }

    @Test fun cancelling_the_last_caller_cancels_the_transfer_and_keeps_the_part() = runTest {
        server.enqueue(held())

        val only = async { originals.fetch(url, client) }
        runCurrent()
        awaitBytes(100)
        only.cancel()
        runCurrent()
        originals.progress.first { url !in it }

        assertTrue(only.isCancelled)
        assertNull(cache.file(url))
        assertEquals(100L, partsDir.listFiles()!!.single().length())
    }

    @Test fun a_fetch_after_a_cancelled_transfer_resumes_with_range() = runTest {
        server.enqueue(held())
        server.enqueue(rangeFrom(100))

        val first = async { originals.fetch(url, client) }
        runCurrent()
        awaitBytes(100)
        first.cancel()
        runCurrent()
        val file = originals.fetch(url, client)

        assertArrayEquals(image, file.readBytes())
        assertNull(server.takeRequest().headers["Range"])
        assertEquals("bytes=100-", server.takeRequest().headers["Range"])
    }

    @Test fun a_fetch_cancel_fetch_cancel_fetch_never_runs_two_transfers() = runTest {
        val storing = CountDownLatch(1)
        cache = DirectoryCache(folder.newFolder("held-cache"), storing, release)
        originals = Originals(cache, partsDir, transferScope)
        server.enqueue(MockResponse.Builder().body(Buffer().write(image)).build())

        val a = async { originals.fetch(url, client) }
        runCurrent()
        assertTrue(storing.await(5, TimeUnit.SECONDS))
        a.cancel()
        runCurrent()
        val b = async { originals.fetch(url, client) }
        runCurrent()
        b.cancel()
        runCurrent()
        val c = async { originals.fetch(url, client) }
        runCurrent()

        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
        assertNull(server.takeRequest(500, TimeUnit.MILLISECONDS))
        release.countDown()
        assertArrayEquals(image, c.await().readBytes())
        assertEquals(1, server.requestCount)
    }

    @Test fun an_interrupted_transfer_resumes_with_range() = runTest {
        server.enqueue(cutAfter100())
        server.enqueue(rangeFrom(100))

        assertTrue(runCatching { originals.fetch(url, client) }.exceptionOrNull() is IOException)
        val file = originals.fetch(url, client)

        assertArrayEquals(image, file.readBytes())
        assertNull(server.takeRequest().headers["Range"])
        assertEquals("bytes=100-", server.takeRequest().headers["Range"])
    }

    @Test fun a_200_answer_to_a_range_request_restarts_the_file() = runTest {
        server.enqueue(cutAfter100())
        server.enqueue(MockResponse.Builder().body(Buffer().write(image)).build())

        assertTrue(runCatching { originals.fetch(url, client) }.isFailure)
        val file = originals.fetch(url, client)

        assertArrayEquals(image, file.readBytes())
        server.takeRequest()
        assertEquals("bytes=100-", server.takeRequest().headers["Range"])
    }

    @Test fun a_206_from_the_first_byte_restarts_the_file() = runTest {
        server.enqueue(cutAfter100())
        server.enqueue(rangeFrom(0))

        assertTrue(runCatching { originals.fetch(url, client) }.isFailure)
        val file = originals.fetch(url, client)

        assertArrayEquals(image, file.readBytes())
    }

    @Test fun a_206_from_another_byte_fails_and_drops_the_part() = runTest {
        server.enqueue(cutAfter100())
        server.enqueue(rangeFrom(50))

        assertTrue(runCatching { originals.fetch(url, client) }.isFailure)
        val error = runCatching { originals.fetch(url, client) }.exceptionOrNull()

        assertTrue(error is IOException)
        assertNull(cache.file(url))
        assertTrue(partsDir.listFiles()!!.isEmpty())
    }

    @Test fun a_body_shorter_than_the_announced_total_fails_the_fetch_and_drops_the_part() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(206)
                .addHeader("Content-Range", "bytes 0-${image.size - 1}/${image.size}")
                .body(Buffer().write(image, 0, 900))
                .build(),
        )

        val error = runCatching { originals.fetch(url, client) }.exceptionOrNull()

        assertTrue(error is IOException)
        assertNull(cache.file(url))
        assertTrue(partsDir.listFiles()!!.isEmpty())
    }

    @Test fun a_malformed_url_fails_the_fetch_without_crashing() = runTest {
        val uncaught = mutableListOf<Throwable>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> uncaught += e })
        originals = Originals(cache, partsDir, scope)

        val error = runCatching { originals.fetch("not a url", client) }.exceptionOrNull()
        scope.coroutineContext.job.children.forEach { it.join() }

        assertTrue(error is IllegalArgumentException)
        assertEquals(emptyList<Throwable>(), uncaught)
        scope.cancel()
    }

    @Test fun a_416_answer_drops_the_part_and_starts_again() = runTest {
        server.enqueue(cutAfter100())
        server.enqueue(MockResponse.Builder().code(416).addHeader("Content-Range", "bytes */${image.size}").build())
        server.enqueue(MockResponse.Builder().body(Buffer().write(image)).build())

        assertTrue(runCatching { originals.fetch(url, client) }.isFailure)
        val file = originals.fetch(url, client)

        assertArrayEquals(image, file.readBytes())
        assertEquals(3, server.requestCount)
        server.takeRequest()
        assertEquals("bytes=100-", server.takeRequest().headers["Range"])
        assertNull(server.takeRequest().headers["Range"])
    }

    @Test fun a_404_fails_with_its_status() = runTest {
        server.enqueue(MockResponse.Builder().code(404).build())

        val error = runCatching { originals.fetch(url, client) }.exceptionOrNull()

        assertEquals(404, (error as HttpStatusException).code)
        assertNull(cache.file(url))
    }

    @Test fun progress_reports_bytes_and_total_and_ends_with_the_transfer() = runTest {
        server.enqueue(held())

        val only = async { originals.fetch(url, client) }
        runCurrent()
        awaitBytes(100)
        assertEquals(Progress(100, image.size.toLong()), originals.progress.value[url])
        release.countDown()
        only.await()

        originals.progress.first { url !in it }
    }

    @Test fun progress_is_published_far_less_often_than_reads_and_ends_at_the_total() = runTest {
        server.enqueue(MockResponse.Builder().body(TrickleBody(image, chunks = 40, pauseMs = 10)).build())
        val seen = CopyOnWriteArrayList<Progress>()
        backgroundScope.launch(Dispatchers.Unconfined) { originals.progress.collect { it[url]?.let(seen::add) } }

        originals.fetch(url, client)

        assertTrue("published ${seen.size} times", seen.size <= 10)
        assertEquals(Progress(image.size.toLong(), image.size.toLong()), seen.last())
    }

    @Test fun progress_total_on_a_resumed_transfer_counts_the_part() = runTest {
        server.enqueue(cutAfter100())
        server.enqueue(held(from = 100, firstBytes = 100))
        assertTrue(runCatching { originals.fetch(url, client) }.isFailure)

        val only = async { originals.fetch(url, client) }
        runCurrent()
        awaitBytes(200)
        assertEquals(Progress(200, image.size.toLong()), originals.progress.value[url])
        release.countDown()

        assertArrayEquals(image, only.await().readBytes())
    }

    @Test fun a_failed_transfer_reaches_every_waiting_caller() = runTest {
        server.enqueue(held(fail = true))

        val first = async { runCatching { originals.fetch(url, client) }.exceptionOrNull() }
        val second = async { runCatching { originals.fetch(url, client) }.exceptionOrNull() }
        runCurrent()
        awaitBytes(100)
        release.countDown()

        assertTrue(first.await() is IOException)
        assertTrue(second.await() is IOException)
        assertEquals(1, server.requestCount)
        assertEquals(100L, partsDir.listFiles()!!.single().length())
    }

    private suspend fun TestScope.awaitBytes(bytes: Long) {
        originals.progress.first { (it[url]?.bytes ?: 0) >= bytes }
        runCurrent()
    }

    private fun held(from: Int = 0, firstBytes: Int = 100, fail: Boolean = false): MockResponse {
        val body = HeldBody(image.copyOfRange(from, image.size), firstBytes, release, fail)
        val builder = MockResponse.Builder().body(body)
        if (from > 0) builder.code(206).addHeader("Content-Range", "bytes $from-${image.size - 1}/${image.size}")
        if (fail) builder.onResponseEnd(SocketEffect.ShutdownConnection)
        return builder.build()
    }

    private fun cutAfter100() = MockResponse.Builder()
        .body(Buffer().write(image, 0, 100))
        .setHeader("Content-Length", image.size)
        .onResponseEnd(SocketEffect.ShutdownConnection)
        .build()

    private fun rangeFrom(from: Int) = MockResponse.Builder()
        .code(206)
        .addHeader("Content-Range", "bytes $from-${image.size - 1}/${image.size}")
        .body(Buffer().write(image, from, image.size - from))
        .build()

    private class HeldBody(
        private val bytes: ByteArray,
        private val firstBytes: Int,
        private val release: CountDownLatch,
        private val failAfterRelease: Boolean,
    ) : MockResponseBody {
        override val contentLength = bytes.size.toLong()

        override fun writeTo(sink: BufferedSink) {
            sink.write(bytes, 0, firstBytes).flush()
            release.await(10, TimeUnit.SECONDS)
            if (!failAfterRelease) sink.write(bytes, firstBytes, bytes.size - firstBytes).flush()
        }
    }

    private class TrickleBody(private val bytes: ByteArray, private val chunks: Int, private val pauseMs: Long) : MockResponseBody {
        override val contentLength = bytes.size.toLong()

        override fun writeTo(sink: BufferedSink) {
            val size = bytes.size / chunks
            for (chunk in 0 until chunks) {
                sink.write(bytes, chunk * size, size).flush()
                Thread.sleep(pauseMs)
            }
        }
    }

    private companion object {
        const val DAY_MS = 24 * 60 * 60 * 1000L
    }

    private class DirectoryCache(
        private val dir: File,
        private val storing: CountDownLatch? = null,
        private val release: CountDownLatch? = null,
    ) : OriginalCache {
        override fun file(url: String): File? = dir.resolve(key(url)).takeIf { it.exists() }

        override fun store(url: String, part: File): File {
            storing?.countDown()
            release?.await(10, TimeUnit.SECONDS)
            val file = dir.resolve(key(url))
            part.copyTo(file, overwrite = true)
            part.delete()
            return file
        }

        private fun key(url: String) = url.hashCode().toUInt().toString(16)
    }
}
