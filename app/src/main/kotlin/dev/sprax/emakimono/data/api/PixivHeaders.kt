package dev.sprax.emakimono.data.api

import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import okhttp3.Interceptor
import okhttp3.Response

class PixivHeaders(
    osRelease: String,
    model: String,
    private val clock: () -> Instant = Instant::now,
) : Interceptor {
    private val osRelease = printableAscii(osRelease)
    private val model = printableAscii(model)

    override fun intercept(chain: Interceptor.Chain): Response {
        val time = TIME_FORMAT.format(clock())
        val request = chain.request().newBuilder()
            .header("User-Agent", "PixivAndroidApp/$APP_VERSION (Android $osRelease; $model)")
            .header("App-OS", "Android")
            .header("App-OS-Version", "Android $osRelease")
            .header("App-Version", APP_VERSION)
            .header("Accept-Language", "en-US")
            .header("X-Client-Time", time)
            .header("X-Client-Hash", clientHash(time))
            .build()
        return chain.proceed(request)
    }

    private fun printableAscii(value: String) = value.filter { it in ' '..'~' }.trim()

    companion object {
        private const val APP_VERSION = "5.0.234"
        private const val HASH_SALT = "28c1fdd170a5204386cb1313c7077b34f83e4aaf4aa829ce78c231e05b0bae2c"
        private val TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'+00:00'").withZone(ZoneOffset.UTC)

        fun clientHash(time: String): String =
            MessageDigest.getInstance("MD5").digest((time + HASH_SALT).toByteArray())
                .joinToString("") { "%02x".format(it) }
    }
}
