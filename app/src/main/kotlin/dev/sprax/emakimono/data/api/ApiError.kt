package dev.sprax.emakimono.data.api

import java.io.IOException
import java.net.SocketTimeoutException
import retrofit2.HttpException

sealed interface ApiError {
    data object NoConnection : ApiError
    data object Timeout : ApiError
    data class RateLimited(val retryAfterSeconds: Long?) : ApiError
    data object NotFound : ApiError
    data class Server(val code: Int) : ApiError
    data object Unexpected : ApiError
}

fun Throwable.toApiError(): ApiError = when (this) {
    is SocketTimeoutException -> ApiError.Timeout
    is RateLimitedException -> ApiError.RateLimited(remainingSeconds)
    is AuthServerException -> ApiError.Server(code)
    is IOException -> ApiError.NoConnection
    is HttpException -> toHttpApiError()
    else -> ApiError.Unexpected
}

private fun HttpException.toHttpApiError(): ApiError = when {
    code() == 429 || (code() == 403 && hasRateLimitMessage()) ->
        ApiError.RateLimited(response()?.headers()?.get("Retry-After")?.trim()?.toLongOrNull())
    code() == 404 -> ApiError.NotFound
    else -> ApiError.Server(code())
}

private fun HttpException.hasRateLimitMessage() = isRateLimitMessage(response()?.errorBody()?.string().orEmpty())

internal fun isRateLimitMessage(body: String) = body.contains("Rate Limit", ignoreCase = true)
