package dev.sprax.emakimono.data.api

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.sprax.emakimono.auth.Session
import dev.sprax.emakimono.auth.SessionManager
import dev.sprax.emakimono.auth.TokenStore
import dev.sprax.emakimono.auth.authApi
import java.net.InetAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HttpClientsTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After fun tearDown() {
        scope.cancel()
        server.close()
    }

    private val apiGate = RateGate("app-api.pixiv.net", { 0L }, {})
    private val imageGate = RateGate("i.pximg.net", { 0L }, {})

    private val loopback = OkHttpClient.Builder().dns { listOf(InetAddress.getLoopbackAddress()) }.build()

    private fun browseClient(base: OkHttpClient = loopback): OkHttpClient {
        val store = TokenStore(PreferenceDataStoreFactory.create(produceFile = { folder.newFile("session.preferences_pb") }))
        val manager = runBlocking {
            store.save(Session(7, "tester", "ACCESS", "REFRESH", Long.MAX_VALUE))
            SessionManager(store, authApi(OkHttpClient(), server.url("/").toString()), scope)
                .also { it.ready.first { ready -> ready } }
        }
        return HttpClients.browse(base, PixivHeaders("17", "Pixel 9"), AuthInterceptor(manager), ImageReferer(), listOf(apiGate, imageGate))
    }

    private fun OkHttpClient.get(host: String) =
        newCall(Request.Builder().url("http://$host:${server.port}/").build()).execute().close()

    @Test fun app_api_headers_and_token_go_only_to_app_api_and_referer_only_to_images() {
        server.enqueue(MockResponse.Builder().build())
        server.enqueue(MockResponse.Builder().build())
        server.start(InetAddress.getLoopbackAddress(), 0)
        val client = browseClient()

        client.get("app-api.pixiv.net")
        client.get("i.pximg.net")

        val api = server.takeRequest()
        assertEquals("Bearer ACCESS", api.headers["Authorization"])
        assertEquals("PixivAndroidApp/5.0.234 (Android 17; Pixel 9)", api.headers["User-Agent"])
        assertNull(api.headers["Referer"])
        val image = server.takeRequest()
        assertNull(image.headers["Authorization"])
        assertFalse(image.headers["User-Agent"].orEmpty().startsWith("PixivAndroidApp"))
        assertEquals("https://app-api.pixiv.net/", image.headers["Referer"])
    }

    @Test fun browse_client_gates_each_host_separately() {
        server.enqueue(MockResponse.Builder().build())
        server.start(InetAddress.getLoopbackAddress(), 0)
        val client = browseClient()
        apiGate.onRateLimited(null, "GET /")

        assertThrows(RateLimitedException::class.java) { client.get("app-api.pixiv.net") }
        client.get("i.pximg.net")

        assertEquals(1, server.requestCount)
        assertNull(server.takeRequest().headers["Authorization"])
    }

    @Test fun download_client_shares_no_pool_and_no_dispatcher_with_browse() {
        server.start(InetAddress.getLoopbackAddress(), 0)
        val base = HttpClients.base()
        val browse = browseClient(base)
        val download = HttpClients.download(base, ImageReferer(), listOf(imageGate))

        assertNotSame(browse.connectionPool, download.connectionPool)
        assertNotSame(browse.dispatcher, download.dispatcher)
    }

    @Test fun download_client_sends_the_referer_and_passes_the_image_gate() {
        server.enqueue(MockResponse.Builder().build())
        server.start(InetAddress.getLoopbackAddress(), 0)
        val client = HttpClients.download(loopback, ImageReferer(), listOf(imageGate))

        client.get("i.pximg.net")
        imageGate.onRateLimited(null, "GET /")

        assertThrows(RateLimitedException::class.java) { client.get("i.pximg.net") }
        assertEquals(1, server.requestCount)
        assertEquals("https://app-api.pixiv.net/", server.takeRequest().headers["Referer"])
    }
}
