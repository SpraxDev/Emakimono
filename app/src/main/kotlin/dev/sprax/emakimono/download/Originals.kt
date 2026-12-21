package dev.sprax.emakimono.download

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

data class Progress(val bytes: Long, val total: Long?)

class HttpStatusException(val code: Int) : IOException("HTTP $code")

class Originals(private val cache: OriginalCache, private val partsDir: File, private val scope: CoroutineScope) {
    private val lock = Any()
    private val transfers = mutableMapOf<String, Transfer>()
    private val _progress = MutableStateFlow<Map<String, Progress>>(emptyMap())

    val progress: StateFlow<Map<String, Progress>> = _progress.asStateFlow()

    private inner class Meter(private val url: String) {
        @Volatile var latest: Progress? = null

        fun publish() {
            latest?.let { now -> _progress.update { it + (url to now) } }
        }
    }

    private class Transfer {
        val result = CompletableDeferred<File>()
        var waiters = 1
        lateinit var job: Job
    }

    suspend fun fetch(url: String, client: OkHttpClient): File {
        val transfer = join(url, client)
        try {
            return transfer.result.await()
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            throw e
        } finally {
            leave(transfer)
        }
    }

    // Old enough that no transfer is still writing them; younger parts stay so a killed download resumes.
    fun sweepOldParts() {
        val now = System.currentTimeMillis()
        partsDir.listFiles { file -> file.name.endsWith(".part") && now - file.lastModified() > PART_MAX_AGE_MS }
            ?.forEach { it.delete() }
    }

    @OptIn(DelicateCoroutinesApi::class)
    private fun join(url: String, client: OkHttpClient): Transfer = synchronized(lock) {
        val current = transfers[url]
        if (current != null && current.waiters > 0) return current.also { it.waiters++ }
        val transfer = Transfer()
        transfers[url] = transfer
        transfer.job = scope.launch(Dispatchers.IO, CoroutineStart.ATOMIC) {
            run(url, client, transfer, previous = current?.job)
        }
        transfer
    }

    private fun leave(transfer: Transfer) = synchronized(lock) {
        transfer.waiters--
        if (transfer.waiters == 0) transfer.job.cancel()
    }

    private suspend fun run(url: String, client: OkHttpClient, transfer: Transfer, previous: Job?) {
        try {
            withContext(NonCancellable) { previous?.join() }
            currentCoroutineContext().ensureActive()
            finish(url, transfer, Result.success(cache.file(url) ?: download(url, client)))
        } catch (e: Exception) {
            finish(url, transfer, Result.failure(e))
            if (e is CancellationException) throw e
        }
    }

    private fun finish(url: String, transfer: Transfer, outcome: Result<File>) {
        _progress.update { it - url }
        synchronized(lock) {
            if (transfers[url] === transfer) transfers.remove(url)
            outcome.onSuccess { transfer.result.complete(it) }.onFailure { transfer.result.completeExceptionally(it) }
        }
    }

    private suspend fun download(url: String, client: OkHttpClient): File {
        partsDir.mkdirs()
        val part = partsDir.resolve("${sha256(url)}.part")
        transferInto(part, url, client)
        return cache.store(url, part)
    }

    private suspend fun transferInto(part: File, url: String, client: OkHttpClient) {
        val offset = part.length()
        val meter = Meter(url)
        val code = coroutineScope {
            val ticker = launch { publishEvery(meter) }
            try {
                client.newCall(request(url, offset)).executeCancellable { response ->
                    when (response.code) {
                        206 -> writeRange(response, part, meter, offset)
                        200 -> write(response, part, meter, 0)
                    }
                    response.code
                }
            } finally {
                ticker.cancel()
            }
        }
        meter.publish()
        when {
            code == 200 || code == 206 -> Unit
            code == 416 && offset > 0 -> {
                part.delete()
                transferInto(part, url, client)
            }
            else -> throw HttpStatusException(code)
        }
    }

    private suspend fun publishEvery(meter: Meter) {
        while (true) {
            delay(PUBLISH_EVERY_MS)
            meter.publish()
        }
    }

    private fun request(url: String, offset: Long) = Request.Builder()
        .url(url)
        .apply { if (offset > 0) header("Range", "bytes=$offset-") }
        .build()

    private fun writeRange(response: Response, part: File, meter: Meter, offset: Long) {
        when (contentRangeStart(response)) {
            offset -> write(response, part, meter, offset)
            0L -> write(response, part, meter, 0)
            else -> {
                part.delete()
                throw IOException("The server sent a range that does not continue the part file")
            }
        }
    }

    private fun write(response: Response, part: File, meter: Meter, offset: Long) {
        val total = contentRangeTotal(response) ?: response.body.contentLength().takeIf { it >= 0 }?.plus(offset)
        val source = response.body.source()
        val buffer = ByteArray(64 * 1024)
        var bytes = offset
        meter.latest = Progress(bytes, total)
        meter.publish()
        FileOutputStream(part, offset > 0).use { out ->
            while (true) {
                val read = source.read(buffer)
                if (read == -1) break
                out.write(buffer, 0, read)
                bytes += read
                meter.latest = Progress(bytes, total)
            }
        }
        if (total != null && bytes != total) {
            part.delete()
            throw IOException("The server sent $bytes of $total bytes")
        }
    }

    private fun contentRangeStart(response: Response): Long? =
        response.header("Content-Range")?.substringAfter("bytes ")?.substringBefore('-')?.trim()?.toLongOrNull()

    private fun contentRangeTotal(response: Response): Long? =
        response.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull()

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val PUBLISH_EVERY_MS = 100L
        const val PART_MAX_AGE_MS = 7 * 24 * 60 * 60 * 1000L
    }
}

suspend fun downloadTo(client: OkHttpClient, url: String, file: File) = withContext(Dispatchers.IO) {
    client.newCall(Request.Builder().url(url).build()).executeCancellable { response ->
        if (!response.isSuccessful) throw HttpStatusException(response.code)
        file.outputStream().use { response.body.byteStream().copyTo(it) }
    }
}

private suspend fun <T> Call.executeCancellable(block: (Response) -> T): T = coroutineScope {
    val call = this@executeCancellable
    val canceller = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            call.cancel()
        }
    }
    try {
        call.execute().use(block)
    } finally {
        canceller.cancel()
    }
}
