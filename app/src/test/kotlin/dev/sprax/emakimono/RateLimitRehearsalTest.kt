package dev.sprax.emakimono

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.sprax.emakimono.auth.Session
import dev.sprax.emakimono.auth.SessionManager
import dev.sprax.emakimono.auth.TokenStore
import dev.sprax.emakimono.auth.authApi
import dev.sprax.emakimono.data.api.AuthInterceptor
import dev.sprax.emakimono.data.api.HttpClients
import dev.sprax.emakimono.data.api.ImageReferer
import dev.sprax.emakimono.data.api.PixivHeaders
import dev.sprax.emakimono.data.api.PixivJson
import dev.sprax.emakimono.data.api.RateGate
import dev.sprax.emakimono.data.api.RateLimitedException
import dev.sprax.emakimono.data.api.RecommendedDto
import dev.sprax.emakimono.data.api.appApi
import dev.sprax.emakimono.data.api.formatWait
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.ui.common.Messages
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class RateLimitRehearsalTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fixture = javaClass.getResource("/fixtures/recommended.json")!!.readText()

    @Before fun startServer() = server.start(InetAddress.getLoopbackAddress(), 0)

    @After fun tearDown() {
        sessionScope.cancel()
        server.close()
    }

    private fun browseClient(apiGate: RateGate, imageGate: RateGate): OkHttpClient {
        val store = TokenStore(PreferenceDataStoreFactory.create(produceFile = { folder.newFile("session.preferences_pb") }))
        val sessions = runBlocking {
            store.save(Session(7, "tester", "ACCESS", "REFRESH", Long.MAX_VALUE))
            SessionManager(store, authApi(OkHttpClient(), server.url("/").toString()), sessionScope)
                .also { it.ready.first { ready -> ready } }
        }
        val loopback = HttpClients.base().newBuilder().dns { listOf(InetAddress.getLoopbackAddress()) }.build()
        return HttpClients.browse(loopback, PixivHeaders("17", "Pixel 9"), AuthInterceptor(sessions), ImageReferer(), listOf(apiGate, imageGate))
    }

    // OkHttp answers on its own threads; let those finish while running what they resumed on the test scheduler.
    private fun TestScope.awaitReal(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (true) {
            runCurrent()
            if (condition()) return
            check(System.nanoTime() < deadline) { "timed out waiting for $what" }
            Thread.sleep(5)
        }
    }

    @Test fun rate_limited_feed_recovers_by_itself_and_likes_are_refused_meanwhile() = runTest {
        server.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", "20").build())
        server.enqueue(MockResponse.Builder().body(fixture).build())
        server.enqueue(MockResponse.Builder().body("{}").build())
        val apiGate = RateGate("app-api.pixiv.net", { testScheduler.currentTime }, {})
        val imageGate = RateGate("i.pximg.net", { testScheduler.currentTime }, {})
        val api = appApi(browseClient(apiGate, imageGate), "http://app-api.pixiv.net:${server.port}/")
        val store = EntityStore()
        val messages = Messages()
        val shown = mutableListOf<String>()
        backgroundScope.launch { messages.events.collect { shown += it } }
        val mutations = Mutations(store, api, messages, backgroundScope) {
            apiGate.remainingSeconds().takeIf { it > 0 }?.let(::formatWait)
        }
        val feed = Feed(store, api::recommended, api::next, apiGate::awaitOpen, hintsNewer = false)
        val known = PixivJson.decodeFromString<RecommendedDto>(fixture).toResult()
        val work = known.works.first { !it.isBookmarked }
        store.merge(listOf(work), known.users)

        backgroundScope.launch { feed.refresh() }
        awaitReal("the limited first page") { apiGate.closedUntil.value != null }
        assertEquals(LoadState.Loading, feed.state.value.refresh)
        assertEquals(1, server.requestCount)

        mutations.toggleLike(work.id)
        awaitReal("the refusal message") { shown.isNotEmpty() }
        assertEquals(listOf("Pixiv is limiting requests, try again in 0:20"), shown)
        assertEquals(false, store.works.value.getValue(work.id).isBookmarked)
        assertEquals(1, server.requestCount)

        advanceTimeBy(19_000)
        runCurrent()
        assertEquals(LoadState.Loading, feed.state.value.refresh)
        assertEquals(1, server.requestCount)

        advanceTimeBy(1_000)
        awaitReal("the first page after the wait") { feed.state.value.ids.isNotEmpty() }
        assertEquals(LoadState.Idle, feed.state.value.refresh)
        assertEquals(2, server.requestCount)
        assertNull(apiGate.closedUntil.value)

        mutations.toggleLike(work.id)
        awaitReal("the like") { server.requestCount == 3 }
        val paths = List(3) { server.takeRequest().url.encodedPath }
        assertEquals(listOf("/v1/illust/recommended", "/v1/illust/recommended", "/v2/illust/bookmark/add"), paths)
        awaitReal("the confirmed like") { store.works.value.getValue(work.id).isBookmarked }
        assertEquals(1, shown.size)
    }

    @Test fun many_tiles_loading_during_a_limit_send_no_requests() {
        val now = AtomicLong(0)
        val apiGate = RateGate("app-api.pixiv.net", now::get, {})
        val imageGate = RateGate("i.pximg.net", now::get, {})
        val client = browseClient(apiGate, imageGate)
        fun image(n: Int) = client.newCall(Request.Builder().url("http://i.pximg.net:${server.port}/img/$n.jpg").build())
        imageGate.onRateLimited(30, "debug")

        val tiles = List(20) { image(it).enqueueFuture() }
        tiles.forEach { tile -> assertTrue(runCatching { tile.get(5, TimeUnit.SECONDS) }.exceptionOrNull()?.cause is RateLimitedException) }
        assertEquals(0, server.requestCount)

        now.set(30_000)
        server.enqueue(MockResponse.Builder().headersDelay(300, TimeUnit.MILLISECONDS).build())
        val probe = image(20).enqueueFuture()
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
        repeat(19) { assertThrows(RateLimitedException::class.java) { image(21 + it).execute() } }
        probe.get(5, TimeUnit.SECONDS).close()
        assertEquals(1, server.requestCount)
        assertNull(imageGate.closedUntil.value)
    }

    private fun Call.enqueueFuture(): CompletableFuture<Response> {
        val future = CompletableFuture<Response>()
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) {
                future.complete(response)
            }

            override fun onFailure(call: Call, e: IOException) {
                future.completeExceptionally(e)
            }
        })
        return future
    }
}
