package dev.sprax.emakimono.download

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import dev.sprax.emakimono.data.settings.FileNaming
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

interface SavedFiles {
    suspend fun pages(workId: Long): Map<Int, String>

    suspend fun save(file: File, artistName: String, title: String, workId: Long, page: Int, pageCount: Int, url: String): String
}

class MediaStoreSavedFiles(
    private val resolver: ContentResolver,
    private val naming: () -> FileNaming,
) : SavedFiles {
    private val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val videos = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    override suspend fun pages(workId: Long): Map<Int, String> = withContext(Dispatchers.IO) {
        savedPages(images, savedFolder(video = false), workId) + savedPages(videos, savedFolder(video = true), workId)
    }

    private fun savedPages(collection: Uri, folder: String, workId: Long): Map<Int, String> {
        val pageOf = savedPageMatcher(workId)
        val found = mutableMapOf<Int, Long>()
        val columns = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME)
        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? ESCAPE '\\' AND " +
            "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ? ESCAPE '\\' AND " +
            "${MediaStore.Images.Media.IS_PENDING} = 0" + notTrashed()
        val args = arrayOf(folder, savedPageNameLike(workId))
        resolver.query(collection, columns, selection, args, "${MediaStore.Images.Media._ID} ASC")?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val page = pageOf(cursor.getString(1)) ?: continue
                found[page] = id
            }
        }
        return found.mapValues { ContentUris.withAppendedId(collection, it.value).toString() }
    }

    override suspend fun save(
        file: File,
        artistName: String,
        title: String,
        workId: Long,
        page: Int,
        pageCount: Int,
        url: String,
    ): String = withContext(Dispatchers.IO) {
        val naming = naming()
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.RELATIVE_PATH, saveFolder(naming, artistName, url))
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName(naming, title, workId, page, pageCount, url))
            put(MediaStore.Images.Media.MIME_TYPE, mimeType(url))
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = insertRow(if (isVideo(url)) videos else images, values)
        try {
            copy(file, uri)
            val published = resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            if (published == 0) throw IOException("MediaStore lost the new file")
            uri.toString()
        } catch (e: Throwable) {
            withContext(NonCancellable) { runCatching { resolver.delete(uri, null, null) } }
            throw e
        }
    }

    private fun insertRow(collection: Uri, values: ContentValues): Uri = try {
        resolver.insert(collection, values) ?: throw IOException("MediaStore refused the file")
    } catch (e: IOException) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw IOException("MediaStore refused the file", e)
    }

    // IS_TRASHED does not exist before Android 11
    private fun notTrashed() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) " AND ${MediaStore.Images.Media.IS_TRASHED} = 0" else ""

    private suspend fun copy(file: File, uri: Uri) {
        val output = resolver.openOutputStream(uri) ?: throw IOException("Cannot open the new file")
        output.use { out ->
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                }
            }
        }
    }
}

internal fun savedPageNameLike(workId: Long) = "%${escapeLike("${workId}_p")}%"

internal fun escapeLike(text: String) = text.replace("\\", "\\\\").replace("_", "\\_").replace("%", "\\%")
