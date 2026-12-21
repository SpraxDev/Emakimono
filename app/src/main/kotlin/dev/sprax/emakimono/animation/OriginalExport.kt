package dev.sprax.emakimono.animation

import dev.sprax.emakimono.data.model.Animation
import dev.sprax.emakimono.data.settings.AnimationFormat
import dev.sprax.emakimono.download.FetchedPage
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

const val SAVED_AT_ZIP_SIZE = "Saved at 1920×1080: this device can't encode the original size"

private const val ZIP_MAX_WIDTH = 1920
private const val ZIP_MAX_HEIGHT = 1080
private const val LEFTOVER_MAX_AGE_MS = 7 * 24 * 60 * 60 * 1000L

private val firstFrameEnd = Regex("""_ugoira0(\.[A-Za-z0-9]+)$""")

fun frameUrl(firstFrameUrl: String, index: Int): String {
    val end = firstFrameEnd.find(firstFrameUrl) ?: throw IOException("Unexpected frame address $firstFrameUrl")
    return firstFrameUrl.replaceRange(end.range, "_ugoira$index${end.groupValues[1]}")
}

fun usesOriginalFrames(format: AnimationFormat, width: Int, height: Int): Boolean =
    format == AnimationFormat.Mp4OriginalSize && (width > ZIP_MAX_WIDTH || height > ZIP_MAX_HEIGHT)

fun framesLine(done: Int, total: Int) = "$done of $total frames"

fun originalSizeFailure(error: Throwable): Throwable = when (error) {
    is CancellationException, is DamagedFrameException -> error
    is ConversionFailedException -> OriginalSizeRefusedException(error)
    is IOException -> ConversionFailedException("The animation couldn't be converted", error)
    is OutOfMemoryError, is Exception -> OriginalSizeRefusedException(error)
    else -> error
}

class OriginalExport(
    private val animation: suspend (Long) -> Animation,
    private val fetchFrame: suspend (url: String, into: File) -> Unit,
    private val encode: suspend (List<File>, Animation, File, (Int, Int) -> Unit) -> Unit,
    private val zipMp4: suspend (Long) -> File,
    private val dir: File,
    private val encoding: Mutex,
) {
    private val running = Mutex()
    private val refused = mutableSetOf<Long>()
    private val _steps = MutableStateFlow<Map<Long, ExportStep>>(emptyMap())

    val steps: StateFlow<Map<Long, ExportStep>> = _steps.asStateFlow()

    suspend fun mp4(workId: Long, firstFrameUrl: String): FetchedPage = withContext(Dispatchers.IO) {
        running.withLock {
            try {
                export(workId, firstFrameUrl)
            } finally {
                _steps.update { it - workId }
            }
        }
    }

    suspend fun discard(workId: Long) = withContext(Dispatchers.IO) {
        framesDir(workId).deleteRecursively()
        finished(workId).delete()
    }

    fun sweep() {
        val now = System.currentTimeMillis()
        dir.listFiles { file -> now - file.lastModified() > LEFTOVER_MAX_AGE_MS }?.forEach { it.deleteRecursively() }
    }

    private suspend fun export(workId: Long, firstFrameUrl: String): FetchedPage {
        if (workId in refused) return zipVersion(workId)
        val finished = finished(workId)
        if (finished.exists()) return FetchedPage(finished)
        val animation = animation(workId)
        val frames = fetchFrames(workId, firstFrameUrl, animation.frames.size)
        val part = dir.resolve("$workId.mp4.part")
        try {
            encoding.withLock {
                showStep(workId, ExportStep.Converting(0, frames.size))
                encode(frames, animation, part) { done, total -> showStep(workId, ExportStep.Converting(done, total)) }
            }
            if (!part.renameTo(finished)) throw IOException("Couldn't keep the converted animation")
        } catch (e: DamagedFrameException) {
            e.file?.let { File(it).delete() }
            throw e
        } catch (e: OriginalSizeRefusedException) {
            framesDir(workId).deleteRecursively()
            refused += workId
            return zipVersion(workId)
        } finally {
            part.delete()
        }
        framesDir(workId).deleteRecursively()
        return FetchedPage(finished)
    }

    private suspend fun fetchFrames(workId: Long, firstFrameUrl: String, count: Int): List<File> {
        val folder = framesDir(workId).apply { mkdirs() }
        val frames = List(count) { folder.resolve("$it") }
        val missing = frames.indices.filter { !frames[it].exists() }
        var done = count - missing.size
        showStep(workId, ExportStep.Fetching(done, count))
        for (index in missing) {
            val part = folder.resolve("$index.part")
            fetchFrame(frameUrl(firstFrameUrl, index), part)
            if (!part.renameTo(frames[index])) throw IOException("Couldn't keep frame $index")
            showStep(workId, ExportStep.Fetching(++done, count))
        }
        return frames
    }

    private suspend fun zipVersion(workId: Long): FetchedPage {
        _steps.update { it - workId }
        return FetchedPage(zipMp4(workId), SAVED_AT_ZIP_SIZE)
    }

    private fun framesDir(workId: Long) = dir.resolve("$workId")

    private fun finished(workId: Long) = dir.resolve("$workId.mp4")

    private fun showStep(workId: Long, step: ExportStep) = _steps.update { it + (workId to step) }
}
