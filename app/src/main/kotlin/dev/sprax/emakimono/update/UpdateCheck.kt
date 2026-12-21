package dev.sprax.emakimono.update

import dev.sprax.emakimono.data.settings.UpdateInterval
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

const val FORGE_URL = "https://git.teamflux.de/"

private const val REPO = "Sprax/Emakimono"

const val REPOSITORY_URL = "${FORGE_URL}$REPO"

private val TAG = Regex("""v(\d+(\.\d+)*(-[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*)?)""")

private const val NEWEST_RELEASES = 10

private val json = Json { ignoreUnknownKeys = true }

@Serializable
private class Release(@SerialName("tag_name") val tagName: String)

fun versionOfTag(tag: String): String? = TAG.matchEntire(tag)?.groupValues?.get(1)

fun isPreRelease(version: String) = '-' in version

fun isNewer(candidate: String, current: String): Boolean = compareVersions(candidate, current) > 0

// Semantic Versioning's order: 1.0.0-rc.2 < 1.0.0-rc.10 < 1.0.0 < 1.0.1
fun compareVersions(a: String, b: String): Int {
    val numbers = compareParts(a.substringBefore('-').split('.'), b.substringBefore('-').split('.'), missing = "0")
    if (numbers != 0) return numbers
    val preA = a.substringAfter('-', "")
    val preB = b.substringAfter('-', "")
    return when {
        preA.isEmpty() || preB.isEmpty() -> preB.length.compareTo(preA.length).coerceIn(-1, 1)
        else -> compareParts(preA.split('.'), preB.split('.'), missing = null)
    }
}

private fun compareParts(a: List<String>, b: List<String>, missing: String?): Int {
    for (i in 0 until maxOf(a.size, b.size)) {
        val partA = a.getOrNull(i) ?: missing ?: return -1
        val partB = b.getOrNull(i) ?: missing ?: return 1
        val order = comparePart(partA, partB)
        if (order != 0) return order
    }
    return 0
}

private fun comparePart(a: String, b: String): Int {
    val numberA = a.toBigIntegerOrNull()
    val numberB = b.toBigIntegerOrNull()
    return when {
        numberA != null && numberB != null -> numberA.compareTo(numberB)
        numberA != null -> -1
        numberB != null -> 1
        else -> a.compareTo(b).coerceIn(-1, 1)
    }
}

fun newestRelease(tags: List<String>, current: String): String =
    tags.mapNotNull(::versionOfTag)
        .filter { isPreRelease(current) || !isPreRelease(it) }
        .maxWithOrNull(::compareVersions)
        ?.takeIf { isNewer(it, current) }
        ?: current

fun newerOrNull(found: String?, current: String): String? = found?.takeIf { isNewer(it, current) }

fun isCheckDue(interval: UpdateInterval, lastAttempt: Long?, now: Long): Boolean {
    val every = interval.millis ?: return false
    return lastAttempt == null || now - lastAttempt >= every
}

fun releasePageUrl(version: String) = "$REPOSITORY_URL/releases/tag/v$version"

fun updateClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(10, TimeUnit.SECONDS)
    .callTimeout(20, TimeUnit.SECONDS)
    .build()

class ForgeReleases(private val client: OkHttpClient, baseUrl: String, private val appVersion: String) {
    private val request = Request.Builder()
        .url(baseUrl.toHttpUrl().resolve("api/v1/repos/$REPO/releases?limit=$NEWEST_RELEASES")!!)
        .header("User-Agent", "Emakimono/$appVersion (+$REPOSITORY_URL#readme)")
        .build()

    suspend fun latestVersion(): String? = withContext(Dispatchers.IO) {
        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) newestRelease(json.decodeFromString<List<Release>>(response.body.string()).map { it.tagName }, appVersion) else null
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
