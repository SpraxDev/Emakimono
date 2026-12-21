package dev.sprax.emakimono.download

import coil3.disk.DiskCache
import java.io.File
import java.io.IOException
import okio.Path.Companion.toOkioPath

interface OriginalCache {
    fun file(url: String): File?

    fun store(url: String, part: File): File
}

class CoilOriginalCache(private val diskCache: DiskCache) : OriginalCache {
    override fun file(url: String): File? = diskCache.openSnapshot(url)?.use { it.data.toFile() }

    override fun store(url: String, part: File): File {
        val editor = diskCache.openEditor(url) ?: throw IOException("The cache entry for $url is being written")
        try {
            diskCache.fileSystem.copy(part.toOkioPath(), editor.data)
            diskCache.fileSystem.write(editor.metadata) {}
        } catch (e: Exception) {
            editor.abort()
            throw e
        }
        val snapshot = editor.commitAndOpenSnapshot() ?: throw IOException("The cache did not keep $url")
        part.delete()
        return snapshot.use { it.data.toFile() }
    }
}
