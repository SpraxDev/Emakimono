package dev.sprax.emakimono.data.api

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.sprax.emakimono.auth.Session
import dev.sprax.emakimono.auth.SessionManager
import dev.sprax.emakimono.auth.TokenStore
import dev.sprax.emakimono.auth.authApi
import java.io.IOException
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
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AuthInterceptorTest {
    @get:Rule val folder = TemporaryFolder()
    private val api = MockWebServer()
    private val auth = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var store: TokenStore

    private val oauthBody = """{"error":{"user_message":"","message":"Error occurred at the OAuth process. Please check your Access Token to fix this. Error Message: invalid_grant","reason":"","user_message_details":{}}}"""

    @Before fun setUp() {
        api.start()
        auth.start()
        store = TokenStore(PreferenceDataStoreFactory.create(produceFile = { folder.newFile("session.preferences_pb") }))
    }

    @After fun tearDown() {
        scope.cancel()
        api.close()
        auth.close()
    }

    private val now = 10_000_000L
    private val fresh = Session(7, "tester", "old", "REFRESH", now + 3_600_000)

    private fun client(stored: Session? = fresh): Pair<OkHttpClient, SessionManager> {
        val manager = runBlocking {
            if (stored != null) store.save(stored)
            SessionManager(store, authApi(OkHttpClient(), auth.url("/").toString()), scope, clock = { now })
                .also { it.ready.first { ready -> ready } }
        }
        return OkHttpClient.Builder().addInterceptor(AuthInterceptor(manager, clock = { now })).build() to manager
    }

    private fun OkHttpClient.get(): Response = newCall(Request.Builder().url(api.url("/v1/x")).build()).execute()

    private fun enqueueApi(code: Int, body: String = "{}") = api.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun enqueueToken() {
        val body = javaClass.getResource("/fixtures/token.json")!!.readText()
        auth.enqueue(MockResponse.Builder().body(body).build())
    }

    @Test fun adds_bearer_token() {
        enqueueApi(200)
        client().first.get().close()
        assertEquals("Bearer old", api.takeRequest().headers["Authorization"])
    }

    @Test fun no_header_when_logged_out() {
        enqueueApi(200)
        client(stored = null).first.get().close()
        assertNull(api.takeRequest().headers["Authorization"])
    }

    @Test fun oauth_400_refreshes_and_replays_once() {
        enqueueApi(400, oauthBody)
        enqueueApi(200)
        enqueueToken()
        val response = client().first.get()
        assertEquals(200, response.code)
        response.close()
        assertEquals(2, api.requestCount)
        assertEquals(1, auth.requestCount)
        assertEquals("Bearer old", api.takeRequest().headers["Authorization"])
        assertEquals("Bearer ACCESS", api.takeRequest().headers["Authorization"])
    }

    @Test fun other_400_is_returned_untouched() {
        enqueueApi(400, """{"error":{"message":"Bad request"}}""")
        val response = client().first.get()
        assertEquals(400, response.code)
        assertEquals("""{"error":{"message":"Bad request"}}""", response.body.string())
        assertEquals(1, api.requestCount)
        assertEquals(0, auth.requestCount)
    }

    @Test fun replay_that_fails_again_is_returned_not_retried() {
        enqueueApi(400, oauthBody)
        enqueueApi(400, oauthBody)
        enqueueToken()
        val response = client().first.get()
        assertEquals(400, response.code)
        response.close()
        assertEquals(2, api.requestCount)
        assertEquals(1, auth.requestCount)
    }

    @Test fun rejected_refresh_returns_original_400() {
        enqueueApi(400, oauthBody)
        auth.enqueue(MockResponse.Builder().code(400).body("""{"error":"invalid_grant"}""").build())
        val (client, manager) = client()
        val response = client.get()
        assertEquals(400, response.code)
        assertEquals(oauthBody, response.body.string())
        assertEquals(1, api.requestCount)
        assertNull(manager.session.value)
    }

    @Test fun refresh_server_error_surfaces_as_IOException_and_keeps_session() {
        // Larger than the peeked prefix, so only closing the response frees the connection.
        enqueueApi(400, oauthBody + " ".repeat(256 * 1024))
        auth.enqueue(MockResponse.Builder().code(503).build())
        val (client, manager) = client()
        val e = runCatching { client.get() }.exceptionOrNull()
        assertTrue("expected IOException, got $e", e is IOException)
        assertEquals("old", manager.session.value!!.accessToken)
        assertEquals(1, api.requestCount)
        assertEquals("first response was not closed", 1, client.connectionPool.idleConnectionCount())
    }

    @Test fun expired_session_is_refreshed_before_the_request() {
        enqueueToken()
        enqueueApi(200)
        val (client, manager) = client(stored = fresh.copy(expiresAtMillis = now + 59_000))
        client.get().close()
        assertEquals(1, auth.requestCount)
        assertEquals(1, api.requestCount)
        assertEquals("Bearer ACCESS", api.takeRequest().headers["Authorization"])
        assertEquals(now + 3_600_000, manager.session.value!!.expiresAtMillis)
    }

    @Test fun fresh_session_is_not_refreshed() {
        enqueueApi(200)
        client(stored = fresh.copy(expiresAtMillis = now + 61_000)).first.get().close()
        assertEquals(0, auth.requestCount)
        assertEquals("Bearer old", api.takeRequest().headers["Authorization"])
    }

    @Test fun token_server_503_surfaces_as_server_error() {
        auth.enqueue(MockResponse.Builder().code(503).build())
        val stale = fresh.copy(expiresAtMillis = 0)
        val (client, manager) = client(stored = stale)
        val e = runCatching { client.get() }.exceptionOrNull()
        assertTrue("expected AuthServerException, got $e", e is AuthServerException)
        assertEquals(ApiError.Server(503), e!!.toApiError())
        assertEquals(stale, manager.session.value)
        assertEquals(0, api.requestCount)
    }
}
