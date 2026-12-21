package dev.sprax.emakimono.auth

import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import androidx.datastore.preferences.core.PreferenceDataStoreFactory

class SessionManagerTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private lateinit var store: TokenStore
    private lateinit var api: AuthApi

    private val stale = Session(7, "tester", "old", "REFRESH", 500)

    @Before fun setUp() {
        server.start()
        store = TokenStore(PreferenceDataStoreFactory.create(produceFile = { folder.newFile("session.preferences_pb") }))
        api = authApi(OkHttpClient(), server.url("/").toString())
    }

    @After fun tearDown() = server.close()

    private fun enqueueToken() {
        val body = javaClass.getResource("/fixtures/token.json")!!.readText()
        server.enqueue(MockResponse.Builder().body(body).build())
    }

    private fun enqueueRejected() {
        server.enqueue(MockResponse.Builder().code(400).body("""{"error":"invalid_grant"}""").build())
    }

    private suspend fun TestScope.manager(stored: Session? = stale): SessionManager {
        if (stored != null) store.save(stored)
        return SessionManager(store, api, backgroundScope, clock = { 1_000 }).also { it.ready.first { ready -> ready } }
    }

    @Test fun login_saves_and_publishes_session() = runTest {
        enqueueToken()
        val manager = manager(stored = null)
        manager.login("C", "V")
        val expected = Session(7, "tester", "ACCESS", "REFRESH", 3_601_000)
        assertEquals(expected, manager.session.value)
        assertEquals(expected, store.session.first())
    }

    @Test fun login_with_refresh_token_saves_and_publishes_session() = runTest {
        enqueueToken()
        val manager = manager(stored = null)
        manager.loginWithRefreshToken("SEED")
        val body = server.takeRequest().body!!.utf8()
        assertTrue(body.contains("grant_type=refresh_token"))
        assertTrue(body.contains("refresh_token=SEED"))
        val expected = Session(7, "tester", "ACCESS", "REFRESH", 3_601_000)
        assertEquals(expected, manager.session.value)
        assertEquals(expected, store.session.first())
    }

    @Test fun login_stores_expiry_from_expires_in() = runTest {
        enqueueToken()
        val manager = manager(stored = null)
        manager.login("C", "V")
        assertEquals(3_601_000L, manager.session.value!!.expiresAtMillis)
        assertEquals(3_601_000L, store.session.first()!!.expiresAtMillis)
    }

    @Test fun refresh_updates_access_token() = runTest {
        enqueueToken()
        val manager = manager()
        assertEquals("ACCESS", manager.refresh("old")!!.accessToken)
        assertEquals("ACCESS", manager.session.value!!.accessToken)
        assertEquals("ACCESS", store.session.first()!!.accessToken)
        assertEquals(3_601_000L, store.session.first()!!.expiresAtMillis)
    }

    @Test fun concurrent_refreshes_make_one_request() = runTest {
        enqueueToken()
        val manager = manager()
        val results = List(10) { async { manager.refresh("old") } }.awaitAll()
        assertEquals(1, server.requestCount)
        assertTrue(results.all { it!!.accessToken == "ACCESS" })
    }

    @Test fun refresh_with_already_replaced_token_makes_no_request() = runTest {
        val manager = manager(stored = stale.copy(accessToken = "new"))
        assertEquals("new", manager.refresh("old")!!.accessToken)
        assertEquals(0, server.requestCount)
    }

    @Test fun rejected_refresh_clears_session_and_returns_null() = runTest {
        enqueueRejected()
        val manager = manager()
        assertNull(manager.refresh("old"))
        assertNull(manager.session.value)
        assertNull(store.session.first())
    }

    @Test fun rejected_refresh_is_not_repeated() = runTest {
        enqueueRejected()
        val manager = manager()
        assertNull(manager.refresh("old"))
        assertNull(manager.refresh("old"))
        assertEquals(1, server.requestCount)
    }

    @Test fun network_failure_keeps_session_and_throws() = runTest {
        val manager = manager()
        server.close()
        val e = runCatching { manager.refresh("old") }.exceptionOrNull()
        assertTrue("expected IOException, got $e", e is IOException)
        assertNotNull(manager.session.value)
        assertNotNull(store.session.first())
    }

    @Test fun server_error_keeps_session_and_throws() = runTest {
        server.enqueue(MockResponse.Builder().code(503).build())
        val manager = manager()
        assertNotNull(runCatching { manager.refresh("old") }.exceptionOrNull())
        assertEquals(stale, manager.session.value)
        assertEquals(stale, store.session.first())
    }
}
