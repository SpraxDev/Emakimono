package dev.sprax.emakimono.data.api

import kotlinx.serialization.json.Json

val PixivJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}
