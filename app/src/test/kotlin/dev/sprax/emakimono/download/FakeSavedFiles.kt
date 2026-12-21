package dev.sprax.emakimono.download

import java.io.File

class FakeSavedFiles : SavedFiles {
    data class Saved(val uri: String, val artistName: String, val title: String, val workId: Long, val page: Int, val pageCount: Int, val url: String)

    val saves = mutableListOf<Saved>()
    val deleted = mutableListOf<String>()
    private var counter = 0

    override suspend fun pages(workId: Long): Map<Int, String> =
        saves.filter { it.workId == workId && it.uri !in deleted }.associate { it.page to it.uri }

    override suspend fun save(file: File, artistName: String, title: String, workId: Long, page: Int, pageCount: Int, url: String): String {
        val uri = "content://fake/${counter++}"
        saves += Saved(uri, artistName, title, workId, page, pageCount, url)
        return uri
    }

    fun delete(uri: String) {
        deleted += uri
    }
}
