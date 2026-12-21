package dev.sprax.emakimono.data.api

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException

class AnimationApiTest {
    private val server = MockWebServer()
    private lateinit var api: AppApi

    @Before fun setUp() {
        server.start()
        api = appApi(OkHttpClient(), server.url("/").toString())
    }

    @After fun tearDown() = server.close()

    private fun enqueue(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test fun maps_metadata() {
        enqueue(javaClass.getResource("/fixtures/ugoira-metadata.json")!!.readText())
        val animation = runBlocking { api.animation(1000) }
        assertEquals("/v1/ugoira/metadata?illust_id=1000", server.takeRequest().target)
        assertEquals(
            "https://i.pximg.net/img-zip-ugoira/img/2026/01/01/00/00/00/1000_ugoira600x600.zip",
            animation.zipUrl,
        )
        assertEquals(listOf("000000.jpg", "000001.jpg"), animation.frames.map { it.file })
        assertEquals(listOf(60, 60), animation.frames.map { it.delayMs })
    }

    @Test fun an_empty_frame_list_is_an_error() {
        enqueue("""{"ugoira_metadata":{"zip_urls":{"medium":"https://i.pximg.net/x_ugoira600x600.zip"},"frames":[]}}""")
        val error = runCatching { runBlocking { api.animation(1000) } }.exceptionOrNull()
        assertEquals(ApiError.Unexpected, error?.toApiError())
    }

    @Test fun a_404_maps_like_other_calls() {
        enqueue("""{"error":{"message":"Not Found"}}""", code = 404)
        val error = runCatching { runBlocking { api.animation(1000) } }.exceptionOrNull()
        assertEquals(true, error is HttpException)
        assertEquals(ApiError.NotFound, error?.toApiError())
    }
}
