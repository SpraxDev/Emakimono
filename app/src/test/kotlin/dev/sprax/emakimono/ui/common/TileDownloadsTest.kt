package dev.sprax.emakimono.ui.common

import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TileDownloadsTest {
    private val enqueued = mutableListOf<Triple<Long, String, List<Int>>>()
    private var queued = 2
    private var saved = emptyMap<Int, String>()
    private val messages = Messages()

    private fun TestScope.downloads(): TileDownloads {
        val store = EntityStore()
        val page = WorkPage("s", "m", "l", "o")
        store.merge(listOf(work(1).copy(pages = listOf(page, page))), listOf(user(10)))
        return TileDownloads(
            store,
            enqueue = { work, artistName, pages, _ -> queued.also { enqueued += Triple(work.id, artistName, pages) } },
            savedPages = { saved },
            messages,
            backgroundScope,
        )
    }

    @Test fun holding_a_tile_queues_every_image_of_the_work() = runTest {
        downloads().download(1)
        runCurrent()
        assertEquals(listOf(Triple(1L, "u10", listOf(0, 1))), enqueued)
        assertEquals("Added to downloads", messages.events.first())
    }

    @Test fun nothing_queued_says_whether_the_work_is_saved_or_already_waiting() = runTest {
        queued = 0
        val downloads = downloads()
        downloads.download(1)
        runCurrent()
        assertEquals("Already in downloads", messages.events.first())

        saved = mapOf(0 to "content://media/1", 1 to "content://media/2")
        downloads.download(1)
        runCurrent()
        assertEquals("Already saved", messages.events.first())
    }

    @Test fun an_unknown_work_is_ignored() = runTest {
        downloads().download(99)
        runCurrent()
        assertEquals(emptyList<Triple<Long, String, List<Int>>>(), enqueued)
    }
}
