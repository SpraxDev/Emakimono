package dev.sprax.emakimono.data.api

import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Interceptor
import okhttp3.Response
import retrofit2.HttpException

class RateLimitedException(val remainingSeconds: Long) :
    IOException("Pixiv is limiting requests, $remainingSeconds s left")

class RateGate(val host: String, private val clock: () -> Long, private val log: (String) -> Unit) {
    private val lock = Any()
    private val _closedUntil = MutableStateFlow<Long?>(null)
    private var consecutiveHits = 0
    private var probeInFlight = false
    private val changes = MutableStateFlow(0L)

    val closedUntil: StateFlow<Long?> = _closedUntil.asStateFlow()

    fun remainingSeconds(): Long = synchronized(lock) { remainingSecondsLocked() }

    suspend fun awaitOpen() {
        while (true) {
            val (until, probing, version) =
                synchronized(lock) { Triple(_closedUntil.value, probeInFlight, changes.value) }
            if (until == null) return
            val remaining = until - clock()
            if (!probing && remaining <= 0) return
            if (probing) {
                changes.first { it != version }
            } else {
                withTimeoutOrNull(remaining) { changes.first { it != version } }
            }
        }
    }

    fun tryNow() = synchronized(lock) {
        if (_closedUntil.value != null && !probeInFlight) {
            _closedUntil.value = clock()
            changed()
        }
    }

    fun onRateLimited(retryAfterSeconds: Long?, what: String) {
        val now = clock()
        val wait = synchronized(lock) { close(retryAfterSeconds, now) }
        logHit(now, what, wait)
    }

    fun onSuccess() = synchronized(lock) {
        consecutiveHits = 0
        open()
    }

    internal fun admit(): Boolean = synchronized(lock) {
        val until = _closedUntil.value ?: return false
        if (probeInFlight || clock() < until) throw RateLimitedException(remainingSecondsLocked())
        probeInFlight = true
        changed()
        true
    }

    // A response to a request admitted before the gate closed says nothing about the current limit.
    internal fun onLimitedResponse(probe: Boolean, retryAfterSeconds: Long?, what: String) {
        val now = clock()
        val wait = synchronized(lock) {
            if (!probe && _closedUntil.value != null) return
            close(retryAfterSeconds, now)
        }
        logHit(now, what, wait)
    }

    internal fun onUnlimitedResponse(probe: Boolean) = synchronized(lock) {
        if (probe || _closedUntil.value == null) onSuccess()
    }

    internal fun onProbeFailed() = synchronized(lock) { open() }

    // A cancelled probe says nothing about the limit: the next request becomes the probe.
    internal fun onProbeCancelled() = synchronized(lock) {
        probeInFlight = false
        changed()
    }

    private fun close(retryAfterSeconds: Long?, now: Long): Long {
        consecutiveHits++
        probeInFlight = false
        val wait = retryAfterSeconds?.takeIf { it > 0 } ?: backoffSeconds()
        _closedUntil.value = now + wait * 1000
        changed()
        return wait
    }

    private fun logHit(now: Long, what: String, waitSeconds: Long) =
        log("${Instant.ofEpochMilli(now)} $host $what wait=$waitSeconds")

    private fun open() {
        probeInFlight = false
        _closedUntil.value = null
        changed()
    }

    private fun changed() {
        changes.value++
    }

    private fun backoffSeconds(): Long =
        (FIRST_WAIT_SECONDS shl (consecutiveHits - 1).coerceAtMost(MAX_DOUBLINGS)).coerceAtMost(MAX_WAIT_SECONDS)

    private fun remainingSecondsLocked(): Long {
        val until = _closedUntil.value ?: return 0
        return ((until - clock()).coerceAtLeast(0) + 999) / 1000
    }

    private companion object {
        const val FIRST_WAIT_SECONDS = 30L
        const val MAX_WAIT_SECONDS = 300L
        const val MAX_DOUBLINGS = 4
    }
}

class RateGateInterceptor(private val gate: RateGate) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != gate.host) return chain.proceed(request)
        val probe = gate.admit()
        val response = try {
            chain.proceed(request)
        } catch (e: Throwable) {
            if (probe) endProbe(chain)
            throw e
        }
        if (isRateLimit(response)) {
            val retryAfter = response.header("Retry-After")?.trim()?.toLongOrNull()
            gate.onLimitedResponse(probe, retryAfter, "${request.method} ${request.url.encodedPath}")
        } else {
            gate.onUnlimitedResponse(probe)
        }
        return response
    }

    private fun endProbe(chain: Interceptor.Chain) =
        if (chain.call().isCanceled()) gate.onProbeCancelled() else gate.onProbeFailed()

    private fun isRateLimit(response: Response): Boolean = when (response.code) {
        429 -> true
        403 -> try {
            isRateLimitMessage(response.peekBody(MAX_ERROR_BODY).string())
        } catch (_: IOException) {
            false
        }
        else -> false
    }

    private companion object {
        const val MAX_ERROR_BODY = 64L * 1024
    }
}

// Retrofit reports the response that closed the gate as an HttpException, not as a rate limit.
suspend fun <T> gatedApiCall(gate: RateGate, call: suspend () -> T): T = try {
    call()
} catch (e: HttpException) {
    throw gate.limitedOr(e)
}

fun RateGate.limitedOr(error: Exception): Exception =
    if (closedUntil.value == null) error else RateLimitedException(remainingSeconds())

fun formatWait(seconds: Long): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

private const val MAX_LOG_BYTES = 256L * 1024

fun appendCappedLine(file: File, line: String) {
    try {
        file.appendText("$line\n")
        if (file.length() <= MAX_LOG_BYTES) return
        val lines = file.readLines()
        file.writeText(lines.drop(lines.size / 2).joinToString("") { "$it\n" })
    } catch (_: IOException) {
        // The log is best effort; a failed write must not affect the request that hit the limit.
    }
}
