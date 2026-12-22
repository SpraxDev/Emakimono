package dev.sprax.emakimono.data.feed

import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.model.WorkType
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.work
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ArtistFeedsTest {
    private val store = EntityStore()
    private var nowMs = 0L
    private var calls = 0
    private var listed = listOf(5L, 4L)

    private val feeds = ArtistFeeds(
        store,
        firstPage = { calls++; WorkPageResult(listed.map(::work), emptyList(), emptyList(), null) },
        next = { error("no next page") },
        awaitGate = {},
        now = { nowMs },
    )

    @Test fun one_artist_has_one_list_which_loads_once_while_fresh() = runTest {
        assertSame(feeds.feed(10), feeds.feed(10))
        feeds.refreshIfStale(10)
        feeds.refreshIfStale(10)
        assertEquals(1, calls)
        assertEquals(listOf(5L, 4L), feeds.feed(10).state.value.ids)
    }

    @Test fun the_list_loads_again_after_ten_minutes() = runTest {
        feeds.refreshIfStale(10)
        nowMs = 10 * 60 * 1000L - 1
        feeds.refreshIfStale(10)
        assertEquals(1, calls)
        nowMs += 1
        feeds.refreshIfStale(10)
        assertEquals(2, calls)
    }

    @Test fun a_newer_work_of_the_artist_met_elsewhere_loads_the_list_again_once() = runTest {
        feeds.refreshIfStale(10)
        store.merge(listOf(work(3), work(9).copy(type = WorkType.Manga), work(8).copy(userId = 11)), emptyList())
        feeds.refreshIfStale(10)
        assertEquals(1, calls)

        store.merge(listOf(work(7)), emptyList())
        feeds.refreshIfStale(10)
        assertEquals(2, calls)
        feeds.refreshIfStale(10)
        assertEquals(2, calls)
    }

    @Test fun a_refresh_from_the_profile_counts_as_loaded() = runTest {
        feeds.feed(10).refresh()
        feeds.refreshIfStale(10)
        assertEquals(1, calls)
    }

    @Test fun a_failed_load_is_tried_again() = runTest {
        val failing = ArtistFeeds(store, { calls++; throw java.io.IOException("offline") }, { error("unused") }, {}, { nowMs })
        failing.refreshIfStale(10)
        failing.refreshIfStale(10)
        assertEquals(2, calls)
    }

    @Test fun clearing_forgets_the_lists() = runTest {
        val before = feeds.feed(10)
        feeds.clear()
        assertEquals(false, before === feeds.feed(10))
    }
}
