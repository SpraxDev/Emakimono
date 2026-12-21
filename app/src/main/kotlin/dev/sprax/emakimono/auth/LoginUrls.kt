package dev.sprax.emakimono.auth

import java.net.URI
import java.net.URISyntaxException

object LoginUrls {
    fun login(challenge: String): String =
        "https://app-api.pixiv.net/web/v1/login?code_challenge=$challenge&code_challenge_method=S256&client=pixiv-android"

    fun codeFromRedirect(url: String): String? {
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return null
        }
        if (uri.scheme != "pixiv") return null
        return uri.rawQuery
            ?.split('&')
            ?.firstOrNull { it.startsWith("code=") }
            ?.removePrefix("code=")
            ?.takeIf { it.isNotEmpty() }
    }
}
