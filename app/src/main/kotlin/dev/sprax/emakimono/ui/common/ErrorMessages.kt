package dev.sprax.emakimono.ui.common

import dev.sprax.emakimono.data.api.ApiError

fun ApiError.message(): String = when (this) {
    ApiError.NoConnection -> "No connection"
    ApiError.Timeout -> "Pixiv took too long to answer"
    is ApiError.RateLimited -> "Pixiv is limiting requests"
    ApiError.NotFound -> "Pixiv no longer has this"
    is ApiError.Server -> "Pixiv returned an error ($code)"
    ApiError.Unexpected -> "Something went wrong"
}
