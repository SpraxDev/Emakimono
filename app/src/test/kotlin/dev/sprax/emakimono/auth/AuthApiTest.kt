package dev.sprax.emakimono.auth

import java.net.URLDecoder
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException

class AuthApiTest {
    private val server = MockWebServer()
    private lateinit var api: AuthApi

    private val clientConstants = mapOf(
        "client_id" to "MOBrBDS8blbauoSck0ZfDbtuzpyT",
        "client_secret" to "lsACyCD94FhDUtGTXi3QzcFE2uU1hqtDaKeqrdwj",
        "include_policy" to "true",
    )

    @Before fun setUp() {
        server.start()
        api = authApi(OkHttpClient(), server.url("/").toString())
    }

    @After fun tearDown() = server.close()

    private fun enqueueToken() {
        val body = javaClass.getResource("/fixtures/token.json")!!.readText()
        server.enqueue(MockResponse.Builder().body(body).build())
    }

    private fun formOf(req: RecordedRequest): Map<String, String> =
        req.body!!.utf8().split('&').associate {
            val (k, v) = it.split('=', limit = 2)
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }

    @Test fun exchange_sends_verified_form() {
        enqueueToken()
        runBlocking { api.exchangeCode("C", "V") }
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/auth/token", req.url.encodedPath)
        assertTrue(req.headers["Content-Type"]!!.startsWith("application/x-www-form-urlencoded"))
        assertEquals(
            clientConstants + mapOf(
                "code" to "C", "code_verifier" to "V", "grant_type" to "authorization_code",
                "redirect_uri" to "https://app-api.pixiv.net/web/v1/users/auth/pixiv/callback",
            ),
            formOf(req),
        )
    }

    @Test fun refresh_sends_verified_form() {
        enqueueToken()
        runBlocking { api.refresh("R") }
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/auth/token", req.url.encodedPath)
        assertEquals(clientConstants + mapOf("grant_type" to "refresh_token", "refresh_token" to "R"), formOf(req))
    }

    @Test fun parses_response_to_session() {
        enqueueToken()
        val session = runBlocking { api.exchangeCode("C", "V").toSession(nowMillis = 1_000) }
        assertEquals(Session(7, "tester", "ACCESS", "REFRESH", 3_601_000), session)
    }

    @Test fun parses_premium_flag_into_session() {
        server.enqueue(
            MockResponse.Builder().body(
                """{"access_token":"A","refresh_token":"R","expires_in":3600,"user":{"id":"7","name":"tester","is_premium":true}}""",
            ).build(),
        )
        assertTrue(runBlocking { api.refresh("R") }.toSession(nowMillis = 0).isPremium)
    }

    @Test fun http_400_throws_HttpException() {
        server.enqueue(MockResponse.Builder().code(400).body("""{"error":"invalid_grant"}""").build())
        val e = runCatching { runBlocking { api.refresh("R") } }.exceptionOrNull()
        assertTrue(e is HttpException)
        assertEquals(400, (e as HttpException).code())
    }
}
