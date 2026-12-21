package dev.sprax.emakimono.animation

import dev.sprax.emakimono.data.model.Animation
import dev.sprax.emakimono.download.HttpStatusException
import dev.sprax.emakimono.download.Progress
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface ExportStep {
    data class Loading(val progress: Progress?) : ExportStep

    data class Fetching(val done: Int, val total: Int) : ExportStep

    data class Converting(val done: Int, val total: Int) : ExportStep
}

class AnimationExport(
    private val animation: suspend (Long) -> Animation,
    private val fetchZip: suspend (String) -> File,
    private val encode: suspend (File, Animation, File, (Int, Int) -> Unit) -> Unit,
    private val dir: File,
    private val transfers: StateFlow<Map<String, Progress>>,
    private val scope: CoroutineScope,
    private val encoding: Mutex,
) {
    private class Run {
        val result = CompletableDeferred<File>()
        var callers = 1
        lateinit var job: Job
    }

    private val lock = Any()
    private val runs = mutableMapOf<Long, Run>()
    private val _steps = MutableStateFlow<Map<Long, ExportStep>>(emptyMap())

    val steps: StateFlow<Map<Long, ExportStep>> = _steps.asStateFlow()

    suspend fun mp4(workId: Long): File {
        val run = join(workId) ?: return finished(workId)
        try {
            return run.result.await()
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            throw e
        } finally {
            leave(run)
        }
    }

    fun sweep() {
        val now = System.currentTimeMillis()
        dir.listFiles { file -> now - file.lastModified() > MAX_AGE_MS }?.forEach { it.delete() }
    }

    private fun finished(workId: Long) = dir.resolve("$workId.mp4")

    private fun part(workId: Long) = dir.resolve("$workId.mp4.part")

    @OptIn(DelicateCoroutinesApi::class)
    private fun join(workId: Long): Run? = synchronized(lock) {
        val current = runs[workId]
        if (current != null && current.callers > 0) return current.also { it.callers++ }
        if (current == null && finished(workId).exists()) return null
        val run = Run()
        runs[workId] = run
        run.job = scope.launch(start = CoroutineStart.ATOMIC) { run(workId, run, previous = current?.job) }
        run
    }

    private fun leave(run: Run) = synchronized(lock) {
        run.callers--
        if (run.callers == 0) run.job.cancel()
    }

    private suspend fun run(workId: Long, run: Run, previous: Job?) {
        try {
            withContext(NonCancellable) { previous?.join() }
            currentCoroutineContext().ensureActive()
            finish(workId, run, Result.success(finished(workId).takeIf { it.exists() } ?: export(workId)))
        } catch (e: Throwable) {
            finish(workId, run, Result.failure(e))
            if (e is CancellationException) throw e
        }
    }

    private fun finish(workId: Long, run: Run, outcome: Result<File>) {
        _steps.update { it - workId }
        synchronized(lock) {
            if (runs[workId] === run) runs.remove(workId)
            outcome.onSuccess { run.result.complete(it) }.onFailure { run.result.completeExceptionally(it) }
        }
    }

    private suspend fun export(workId: Long): File {
        val part = part(workId)
        try {
            showStep(workId, ExportStep.Loading(null))
            val animation = animation(workId)
            val zip = zip(workId, animation)
            encoding.withLock {
                showStep(workId, ExportStep.Converting(0, animation.frames.size))
                dir.mkdirs()
                part.delete()
                encode(zip, animation, part) { done, total -> showStep(workId, ExportStep.Converting(done, total)) }
            }
            val out = finished(workId)
            if (!part.renameTo(out)) throw IOException("Couldn't keep the converted animation")
            return out
        } finally {
            part.delete()
        }
    }

    private suspend fun zip(workId: Long, animation: Animation): File = try {
        fetchShowingProgress(workId, animation.largeZipUrl)
    } catch (e: HttpStatusException) {
        if (e.code != 404) throw e
        fetchShowingProgress(workId, animation.zipUrl)
    }

    private suspend fun fetchShowingProgress(workId: Long, url: String): File = coroutineScope {
        val watcher = launch {
            transfers.collect { all -> all[url]?.let { showStep(workId, ExportStep.Loading(it)) } }
        }
        try {
            fetchZip(url)
        } finally {
            watcher.cancel()
        }
    }

    private fun showStep(workId: Long, step: ExportStep) = _steps.update { it + (workId to step) }

    private companion object {
        const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
    }
}
