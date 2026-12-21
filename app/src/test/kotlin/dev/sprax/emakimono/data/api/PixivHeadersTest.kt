package dev.sprax.emakimono.data.api

import java.time.Instant
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class PixivHeadersTest {
    private val server = MockWebServer()

    @After fun tearDown() = server.close()

    @Test fun hash_matches_known_vector() =
        assertEquals("c4b7fe264cafc388f52da865ebe3ed0e", PixivHeaders.clientHash("2026-12-20T10:00:00+00:00"))

    @Test fun adds_full_header_set() {
        server.enqueue(MockResponse.Builder().build())
        server.start()
        val client = OkHttpClient.Builder()
            .addInterceptor(PixivHeaders("17", "Pixel 9") { Instant.parse("2026-12-20T10:00:00Z") })
            .build()

        client.newCall(Request.Builder().url(server.url("/")).build()).execute().close()

        val req = server.takeRequest()
        assertEquals("PixivAndroidApp/5.0.234 (Android 17; Pixel 9)", req.headers["User-Agent"])
        assertEquals("Android", req.headers["App-OS"])
        assertEquals("Android 17", req.headers["App-OS-Version"])
        assertEquals("5.0.234", req.headers["App-Version"])
        assertEquals("en-US", req.headers["Accept-Language"])
        assertEquals("2026-12-20T10:00:00+00:00", req.headers["X-Client-Time"])
        assertEquals("c4b7fe264cafc388f52da865ebe3ed0e", req.headers["X-Client-Hash"])
    }

    @Test fun strips_non_ascii_from_device_values() {
        server.enqueue(MockResponse.Builder().build())
        server.start()
        val client = OkHttpClient.Builder().addInterceptor(PixivHeaders("17 ベータ", "Xperia 1 Ⅴ テスト")).build()

        client.newCall(Request.Builder().url(server.url("/")).build()).execute().close()

        val req = server.takeRequest()
        assertEquals("PixivAndroidApp/5.0.234 (Android 17; Xperia 1)", req.headers["User-Agent"])
        assertEquals("Android 17", req.headers["App-OS-Version"])
    }
}
