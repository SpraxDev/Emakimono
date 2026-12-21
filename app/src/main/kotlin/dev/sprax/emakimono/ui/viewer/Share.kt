package dev.sprax.emakimono.ui.viewer

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import coil3.ImageLoader
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import dev.sprax.emakimono.animation.ConversionFailedException
import dev.sprax.emakimono.data.api.RateLimitedException
import dev.sprax.emakimono.data.settings.FileNaming
import dev.sprax.emakimono.download.HttpStatusException
import dev.sprax.emakimono.download.fileName
import dev.sprax.emakimono.download.mimeType
import dev.sprax.emakimono.ui.common.Messages
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private const val SHARE_AUTHORITY = "dev.sprax.emakimono.share"

fun copyForSharing(file: File, shareDir: File, title: String, workId: Long, page: Int, pageCount: Int, url: String): File {
    shareDir.deleteRecursively()
    shareDir.mkdirs()
    return file.copyTo(shareDir.resolve(fileName(FileNaming.Title, title, workId, page, pageCount, url)))
}

suspend fun headSize(client: OkHttpClient, url: String): Long? = withContext(Dispatchers.IO) {
    try {
        client.newCall(Request.Builder().url(url).head().build()).execute().use { response ->
            if (response.isSuccessful) response.header("Content-Length")?.toLongOrNull() else null
        }
    } catch (_: IOException) {
        null
    }
}

class Sharer(
    private val context: Context,
    private val imageLoader: ImageLoader,
    private val cachedFile: suspend (url: String) -> File?,
    private val original: suspend (url: String) -> File,
    private val savedPages: suspend (workId: Long) -> Map<Int, String>,
    private val mp4: suspend (workId: Long) -> File,
    private val messages: Messages,
) {
    private val shareDir = context.cacheDir.resolve("share")

    suspend fun shareImage(activity: Context, work: ViewerWork, page: Int) {
        val url = work.pages[page].viewerUrl
        val copy = try {
            copyFetched(work, page, url) { viewerFile(url) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            messages.show("Couldn't get the image")
            return
        }
        send(activity, copy, url)
    }

    suspend fun shareOriginal(activity: Context, work: ViewerWork, page: Int) {
        val url = work.pages[page].originalUrl
        if (cachedFile(url) == null) messages.show("Getting the original…")
        val copy = try {
            copyFetched(work, page, url) { original(url) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            messages.show(originalFailure(e))
            return
        }
        send(activity, copy, url)
    }

    suspend fun shareVideo(activity: Context, work: ViewerWork) {
        val url = work.pages[0].originalUrl
        savedVideo(work.id)?.let { return send(activity, it.toUri(), url) }
        messages.show("Preparing the video…")
        val copy = try {
            copyFetched(work, 0, url) { mp4(work.id) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            messages.show(videoFailure(e))
            return
        }
        send(activity, copy, url)
    }

    private suspend fun savedVideo(workId: Long): String? = try {
        savedPages(workId)[0]
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun viewerFile(url: String): File {
        cachedFile(url)?.let { return it }
        val request = ImageRequest.Builder(context).data(url).memoryCachePolicy(CachePolicy.DISABLED).build()
        val result = imageLoader.execute(request)
        if (result is ErrorResult) throw result.throwable
        return cachedFile(url) ?: throw IOException("The image did not reach the cache")
    }

    private suspend fun copyFetched(work: ViewerWork, page: Int, url: String, fetch: suspend () -> File): File {
        suspend fun copy() = fetch().let { withContext(Dispatchers.IO) { copyForSharing(it, shareDir, work.title, work.id, page, work.pages.size, url) } }
        return try {
            copy()
        } catch (_: FileNotFoundException) {
            copy()
        }
    }

    private fun send(activity: Context, file: File, url: String) =
        send(activity, FileProvider.getUriForFile(activity, SHARE_AUTHORITY, file), url)

    private fun send(activity: Context, uri: Uri, url: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeType(url))
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        activity.startActivity(Intent.createChooser(send, null))
    }

    private fun originalFailure(error: Exception): String = when (error) {
        is RateLimitedException -> "Couldn't get the original while Pixiv limits requests"
        is SocketTimeoutException -> "Getting the original timed out"
        is UnknownHostException, is ConnectException -> "Couldn't get the original: no connection"
        is HttpStatusException -> "Couldn't get the original: Pixiv returned ${error.code}"
        else -> "Couldn't get the original"
    }

    private fun videoFailure(error: Exception): String = when (error) {
        is RateLimitedException -> "Couldn't prepare the video while Pixiv limits requests"
        is UnknownHostException, is ConnectException -> "Couldn't prepare the video: no connection"
        is ConversionFailedException -> "Couldn't prepare the video: ${error.message}"
        else -> "Couldn't prepare the video"
    }
}
