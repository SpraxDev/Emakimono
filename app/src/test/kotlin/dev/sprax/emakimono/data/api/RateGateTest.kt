package dev.sprax.emakimono.data.api

import java.io.IOException
import java.net.InetAddress
import java.time.Instant
import java.util.Collections
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class RateGateTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    @Volatile private var now = Instant.parse("2026-12-20T10:00:00Z").toEpochMilli()
    private val logged: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val apiGate = RateGate(API, { now }, { logged += it })
    private val imageGate = RateGate(IMAGES, { now }, { logged += it })
    private val client = OkHttpClient.Builder()
        .dns { listOf(InetAddress.getLoopbackAddress()) }
        .addInterceptor(RateGateInterceptor(apiGate))
        .addInterceptor(RateGateInterceptor(imageGate))
        .build()

    @Before fun setUp() = server.start(InetAddress.getLoopbackAddress(), 0)

    @After fun tearDown() = server.close()

    private fun enqueue(code: Int = 200, body: String = "{}", retryAfter: String? = null, delayMillis: Long = 0) =
        server.enqueue(
            MockResponse.Builder().code(code).body(body)
                .apply { if (retryAfter != null) addHeader("Retry-After", retryAfter) }
                .headersDelay(delayMillis, TimeUnit.MILLISECONDS)
                .build(),
        )

    private fun request(host: String = API, path: String = "/") =
        client.newCall(Request.Builder().url("http://$host:${server.port}$path").build())

    private fun call(host: String = API, path: String = "/"): Int = request(host, path).execute().use { it.code }

    private fun refused(host: String = API): RateLimitedException =
        assertThrows(RateLimitedException::class.java) { call(host) }

    @Test fun open_gate_lets_requests_through() {
        enqueue()
        assertEquals(200, call())
        assertEquals(1, server.requestCount)
        assertNull(apiGate.closedUntil.value)
        assertEquals(0, apiGate.remainingSeconds())
    }

    @Test fun http_429_closes_gate_for_retry_after_seconds() {
        enqueue(429, retryAfter = "12")
        assertEquals(429, call())
        assertEquals(12, apiGate.remainingSeconds())
        assertEquals(now + 12_000, apiGate.closedUntil.value)
    }

    @Test fun rate_limit_403_closes_gate_for_30_seconds() {
        enqueue(403, RATE_LIMIT_BODY)
        assertEquals(403, call())
        assertEquals(30, apiGate.remainingSeconds())
    }

    @Test fun http_429_with_zero_retry_after_closes_gate_for_30_seconds() {
        enqueue(429, retryAfter = "0")
        assertEquals(429, call())
        assertEquals(30, apiGate.remainingSeconds())
    }

    @Test fun rate_limit_403_in_lower_case_closes_gate() {
        enqueue(403, """{"error":{"message":"rate limit"}}""")
        assertEquals(403, call())
        assertEquals(30, apiGate.remainingSeconds())
    }

    @Test fun plain_403_does_not_close_gate() {
        enqueue(403, """{"error":{"message":"Forbidden"}}""")
        assertEquals(403, call())
        assertNull(apiGate.closedUntil.value)
    }

    @Test fun closed_gate_refuses_without_network() {
        apiGate.onRateLimited(null, "GET /")
        now += 10_000
        assertEquals(20, refused().remainingSeconds)
        assertEquals(0, server.requestCount)
        assertEquals(ApiError.RateLimited(20), refused().toApiError())
    }

    @Test fun consecutive_hits_double_up_to_300() {
        val waits = List(6) {
            apiGate.onRateLimited(null, "GET /")
            apiGate.remainingSeconds().also { now += it * 1000 }
        }
        assertEquals(listOf(30L, 60L, 120L, 240L, 300L, 300L), waits)
    }

    @Test fun success_resets_backoff() {
        apiGate.onRateLimited(null, "GET /")
        apiGate.onRateLimited(null, "GET /")
        assertEquals(60, apiGate.remainingSeconds())
        apiGate.onSuccess()
        assertNull(apiGate.closedUntil.value)
        apiGate.onRateLimited(null, "GET /")
        assertEquals(30, apiGate.remainingSeconds())
    }

    @Test fun after_wait_one_probe_passes_and_others_are_refused() {
        enqueue(429)
        call()
        now += 30_000
        enqueue(delayMillis = 500)
        enqueue()
        val pool = Executors.newFixedThreadPool(2)
        val results = List(2) { pool.submit(Callable { call() }) }.map {
            try {
                it.get(5, TimeUnit.SECONDS)
            } catch (e: ExecutionException) {
                e.cause
            }
        }
        pool.shutdown()
        assertEquals(1, results.count { it == 200 })
        assertEquals(1, results.count { it is RateLimitedException })
        assertEquals(2, server.requestCount)
        assertNull(apiGate.closedUntil.value)
    }

    @Test fun probe_success_opens_gate_for_all() {
        apiGate.onRateLimited(null, "GET /")
        now += 30_000
        repeat(3) { enqueue() }
        assertEquals(listOf(200, 200, 200), List(3) { call() })
        assertNull(apiGate.closedUntil.value)
    }

    @Test fun probe_rate_limited_closes_again_with_next_step() {
        apiGate.onRateLimited(null, "GET /")
        now += 30_000
        enqueue(429)
        assertEquals(429, call())
        assertEquals(60, apiGate.remainingSeconds())
        refused()
        assertEquals(1, server.requestCount)
    }

    @Test fun probe_failing_otherwise_opens_gate() {
        apiGate.onRateLimited(null, "GET /")
        now += 30_000
        enqueue(500)
        assertEquals(500, call())
        assertNull(apiGate.closedUntil.value)
    }

    @Test fun try_now_allows_one_probe_early() {
        apiGate.onRateLimited(null, "GET /")
        apiGate.tryNow()
        assertEquals(0, apiGate.remainingSeconds())
        enqueue()
        assertEquals(200, call())
        assertNull(apiGate.closedUntil.value)
    }

    @Test fun await_open_resumes_when_gate_opens() = runTest {
        val gate = RateGate(API, { testScheduler.currentTime }, {})
        gate.onRateLimited(12, "GET /")
        val afterWait = launch { gate.awaitOpen() }
        advanceTimeBy(11_999)
        runCurrent()
        assertFalse(afterWait.isCompleted)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(afterWait.isCompleted)

        assertTrue(gate.admit())
        val afterProbe = launch { gate.awaitOpen() }
        advanceTimeBy(60_000)
        runCurrent()
        assertFalse(afterProbe.isCompleted)
        gate.onSuccess()
        runCurrent()
        assertTrue(afterProbe.isCompleted)

        gate.onRateLimited(null, "GET /")
        val afterTryNow = launch { gate.awaitOpen() }
        runCurrent()
        assertFalse(afterTryNow.isCompleted)
        gate.tryNow()
        runCurrent()
        assertTrue(afterTryNow.isCompleted)
    }

    @Test fun hit_writes_one_log_line_with_host_and_path() {
        enqueue(429, retryAfter = "12")
        call(path = "/v1/illust/recommended?filter=for_android")
        assertEquals(listOf("2026-12-20T10:00:00Z app-api.pixiv.net GET /v1/illust/recommended wait=12"), logged)
    }

    @Test fun gate_for_api_host_ignores_image_host_requests() {
        enqueue(429)
        call(IMAGES)
        assertNull(apiGate.closedUntil.value)
        enqueue()
        assertEquals(200, call(API))
        refused(IMAGES)

        imageGate.onSuccess()
        apiGate.onRateLimited(null, "GET /")
        enqueue()
        assertEquals(200, call(IMAGES))
        refused(API)
    }

    @Test fun body_of_403_stays_readable_by_caller() {
        enqueue(403, RATE_LIMIT_BODY)
        assertEquals(RATE_LIMIT_BODY, request().execute().use { it.body.string() })
    }

    @Test fun format_wait_gives_minutes_and_seconds() {
        assertEquals(listOf("0:00", "0:45", "2:05"), listOf(0L, 45L, 125L).map(::formatWait))
    }

    @Test fun log_drops_oldest_half_of_lines_above_256_kib() {
        val file = folder.root.resolve("rate-limit.log")
        val lines = List(3000) { "line %05d %s".format(it, "x".repeat(80)) }
        lines.forEach { appendCappedLine(file, it) }
        val kept = file.readLines()
        assertTrue(file.length() <= 256 * 1024)
        assertEquals(lines.last(), kept.last())
        assertFalse(lines.first() in kept)
        assertEquals(lines.takeLast(kept.size), kept)
    }

    @Test fun cancelled_probe_keeps_gate_closed_and_wakes_waiters() = runBlocking {
        apiGate.onRateLimited(null, "GET /")
        now += 30_000
        enqueue(delayMillis = 5_000)
        val probe = request()
        var callerError: Throwable? = null
        val caller = thread { callerError = runCatching { probe.execute().close() }.exceptionOrNull() }
        server.takeRequest()
        val waiter = launch(Dispatchers.Default) { apiGate.awaitOpen() }
        delay(100)
        assertFalse(waiter.isCompleted)

        probe.cancel()
        caller.join(5_000)
        withTimeout(5_000) { waiter.join() }
        assertTrue(callerError is IOException)

        assertNotNull(apiGate.closedUntil.value)
        enqueue()
        assertEquals(200, call())
        assertNull(apiGate.closedUntil.value)
    }

    @Test fun probe_failing_with_disconnect_opens_gate() {
        apiGate.onRateLimited(null, "GET /")
        now += 30_000
        server.close()
        val error = assertThrows(IOException::class.java) { call() }
        assertFalse(error is RateLimitedException)
        assertNull(apiGate.closedUntil.value)
        assertFalse(apiGate.admit())
    }

    @Test fun two_in_flight_requests_both_limited_wait_30_seconds() {
        repeat(2) { enqueue(429, delayMillis = 300) }
        val codes: MutableList<Int> = Collections.synchronizedList(mutableListOf())
        val callers = List(2) { thread { codes += call() } }
        callers.forEach { it.join(5_000) }
        assertEquals(listOf(429, 429), codes.toList())
        assertEquals(2, server.requestCount)
        assertEquals(30, apiGate.remainingSeconds())
        assertEquals(1, logged.size)
    }

    @Test fun success_arriving_while_closed_does_not_reopen() {
        enqueue(delayMillis = 300)
        var code: Int? = null
        val caller = thread { code = call() }
        server.takeRequest()
        apiGate.onRateLimited(null, "GET /")
        caller.join(5_000)
        assertEquals(200, code)
        assertEquals(30, apiGate.remainingSeconds())
    }

    @Test fun limited_probe_hands_waiters_the_next_wait() = runTest {
        val gate = RateGate(API, { testScheduler.currentTime }, {})
        gate.onRateLimited(null, "GET /")
        advanceTimeBy(30_000)
        assertTrue(gate.admit())
        val waiter = launch { gate.awaitOpen() }
        runCurrent()
        assertFalse(waiter.isCompleted)
        gate.onLimitedResponse(probe = true, retryAfterSeconds = null, what = "GET /")
        advanceTimeBy(59_999)
        runCurrent()
        assertFalse(waiter.isCompleted)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(waiter.isCompleted)
    }

    @Test fun failing_log_write_is_dropped() {
        appendCappedLine(folder.newFolder("not-a-file"), "line")
    }

    private companion object {
        const val API = "app-api.pixiv.net"
        const val IMAGES = "i.pximg.net"
        const val RATE_LIMIT_BODY = """{"error":{"message":"Rate Limit"}}"""
    }
}
