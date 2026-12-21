package dev.sprax.emakimono.ui.viewer

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import java.io.File
import java.io.FileNotFoundException
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.buffer

class OriginalFetcher(private val original: suspend () -> File) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val source = try {
            open(original())
        } catch (_: FileNotFoundException) {
            open(original())
        }
        return SourceFetchResult(ImageSource(source, FileSystem.SYSTEM), null, DataSource.NETWORK)
    }

    // Opened at once, so a later eviction from the cache cannot take the file away mid-decode.
    private fun open(file: File) = FileSystem.SYSTEM.source(file.toOkioPath()).buffer()

    class Factory(private val original: suspend (url: String) -> File) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            if (data.authority != "i.pximg.net" || data.path?.startsWith("/img-original/") != true) return null
            val url = data.toString()
            return OriginalFetcher { original(url) }
        }
    }
}
