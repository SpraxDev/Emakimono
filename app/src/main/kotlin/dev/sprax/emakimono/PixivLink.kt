package dev.sprax.emakimono

import java.net.URI
import java.net.URISyntaxException

sealed interface PixivLink {
    data class Work(val id: Long) : PixivLink
    data class User(val id: Long) : PixivLink
}

private val webHosts = setOf("www.pixiv.net", "pixiv.net")

fun pixivLink(url: String): PixivLink? {
    val uri = try {
        URI(url)
    } catch (_: URISyntaxException) {
        return null
    }
    val segments = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
    return when (uri.scheme?.lowercase()) {
        "https", "http" -> if (uri.host?.lowercase() in webHosts && uri.port == -1) webLink(segments.dropWhile { it == "en" }) else null
        "pixiv" -> link(uri.host, segments.firstOrNull())
        else -> null
    }
}

private fun webLink(segments: List<String>): PixivLink? = when (segments.firstOrNull()) {
    "artworks" -> link("illusts", segments.getOrNull(1))
    "users" -> link("users", segments.getOrNull(1))
    else -> null
}

private fun link(kind: String?, id: String?): PixivLink? {
    val number = id?.takeIf { it.all(Char::isAsciiDigit) }?.toLongOrNull()?.takeIf { it > 0 } ?: return null
    return when (kind) {
        "illusts" -> PixivLink.Work(number)
        "users" -> PixivLink.User(number)
        else -> null
    }
}

private fun Char.isAsciiDigit() = this in '0'..'9'
