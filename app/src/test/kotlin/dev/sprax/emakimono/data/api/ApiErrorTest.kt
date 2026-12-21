package dev.sprax.emakimono.data.api

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.serialization.SerializationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class ApiErrorTest {
    private fun http(code: Int, body: String = "{}", headers: Map<String, String> = emptyMap()): HttpException {
        val raw = okhttp3.Response.Builder()
            .request(Request.Builder().url("https://example.com/").build())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("x")
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        return HttpException(Response.error<Any>(body.toResponseBody("application/json".toMediaType()), raw))
    }

    @Test fun unknown_host_is_no_connection() {
        assertEquals(ApiError.NoConnection, UnknownHostException().toApiError())
        assertEquals(ApiError.NoConnection, ConnectException().toApiError())
    }

    @Test fun socket_timeout_is_timeout() {
        assertEquals(ApiError.Timeout, SocketTimeoutException().toApiError())
    }

    @Test fun http_429_is_rate_limited_with_retry_after() {
        assertEquals(ApiError.RateLimited(45), http(429, headers = mapOf("Retry-After" to "45")).toApiError())
        assertEquals(ApiError.RateLimited(null), http(429).toApiError())
    }

    @Test fun http_403_with_rate_limit_message_is_rate_limited() {
        assertEquals(ApiError.RateLimited(null), http(403, """{"error":{"message":"Rate Limit"}}""").toApiError())
        assertEquals(ApiError.Server(403), http(403, """{"error":{"message":"Forbidden"}}""").toApiError())
    }

    @Test fun refused_by_gate_is_rate_limited_with_remaining_seconds() {
        assertEquals(ApiError.RateLimited(45), RateLimitedException(45).toApiError())
    }

    @Test fun http_404_is_not_found() {
        assertEquals(ApiError.NotFound, http(404).toApiError())
    }

    @Test fun http_500_is_server() {
        assertEquals(ApiError.Server(500), http(500).toApiError())
    }

    @Test fun serialization_failure_is_unexpected() {
        assertEquals(ApiError.Unexpected, SerializationException("bad").toApiError())
    }
}
