package dev.sprax.emakimono.data.feed

import dev.sprax.emakimono.data.api.ApiError
import dev.sprax.emakimono.data.api.RateLimitedException
import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.series
import dev.sprax.emakimono.data.store.work
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FeedTest {
    private fun page(ids: List<Long>, next: String?, ranking: List<Long> = emptyList()) =
        WorkPageResult(ids.map { work(it) }, emptyList(), ranking.map { work(it) }, next)

    private class Fixture(
        var first: suspend () -> WorkPageResult,
        val pages: MutableMap<String, suspend () -> WorkPageResult> = mutableMapOf(),
        awaitGate: suspend () -> Unit = {},
        hintsNewer: Boolean = true,
    ) {
        val store = EntityStore()
        val requested = mutableListOf<String>()
        val feed = Feed(store, { first() }, { url -> requested += url; pages.getValue(url)() }, awaitGate, hintsNewer)
    }

    private class Gate {
        var open = CompletableDeferred<Unit>()
        var waits = 0
        suspend fun await() {
            waits++
            open.await()
        }
    }

    @Test fun refresh_loads_first_page_and_merges_into_store() = runTest {
        val f = Fixture({ page(listOf(1, 2), "u2", ranking = listOf(9)) })
        f.feed.refresh()
        assertEquals(listOf(1L, 2L), f.feed.state.value.ids)
        assertEquals(LoadState.Idle, f.feed.state.value.refresh)
        assertEquals(setOf(1L, 2L, 9L), f.store.works.value.keys)
    }

    @Test fun load_more_appends_next_page() = runTest {
        val f = Fixture({ page(listOf(1, 2), "u2") })
        f.pages["u2"] = { page(listOf(3), null) }
        f.feed.refresh()
        f.feed.loadMore()
        assertEquals(listOf(1L, 2L, 3L), f.feed.state.value.ids)
        assertTrue(f.store.works.value.containsKey(3))
    }

    @Test fun duplicate_ids_are_dropped_and_hint_is_set() = runTest {
        val f = Fixture({ page(listOf(1, 2, 3), "u2") })
        f.pages["u2"] = { page(listOf(3, 4), null) }
        f.feed.refresh()
        f.feed.loadMore()
        assertEquals(listOf(1L, 2L, 3L, 4L), f.feed.state.value.ids)
        assertTrue(f.feed.state.value.hasNewerHint)
    }

    @Test fun page_of_only_duplicates_still_advances() = runTest {
        val f = Fixture({ page(listOf(1, 2, 3), "u2") })
        f.pages["u2"] = { page(listOf(2, 3), "u3") }
        f.pages["u3"] = { page(listOf(4), null) }
        f.feed.refresh()
        f.feed.loadMore()
        f.feed.loadMore()
        assertEquals(listOf("u2", "u3"), f.requested)
        assertEquals(listOf(1L, 2L, 3L, 4L), f.feed.state.value.ids)
    }

    @Test fun null_next_url_sets_end_reached_and_stops_loading() = runTest {
        val f = Fixture({ page(listOf(1), "u2") })
        f.pages["u2"] = { page(listOf(2), null) }
        f.feed.refresh()
        f.feed.loadMore()
        assertTrue(f.feed.state.value.endReached)
        f.feed.loadMore()
        assertEquals(listOf("u2"), f.requested)
    }

    @Test fun failed_load_more_keeps_ids_and_can_retry() = runTest {
        val f = Fixture({ page(listOf(1), "u2") })
        var calls = 0
        f.pages["u2"] = {
            if (calls++ == 0) throw SocketTimeoutException()
            page(listOf(2), null)
        }
        f.feed.refresh()
        f.feed.loadMore()
        assertEquals(LoadState.Failed(ApiError.Timeout), f.feed.state.value.append)
        assertEquals(listOf(1L), f.feed.state.value.ids)
        f.feed.loadMore()
        assertEquals(listOf("u2", "u2"), f.requested)
        assertEquals(listOf(1L, 2L), f.feed.state.value.ids)
        assertEquals(LoadState.Idle, f.feed.state.value.append)
    }

    @Test fun cancelled_load_more_is_not_failed_and_later_load_works() = runTest {
        val f = Fixture({ page(listOf(1), "u2") })
        val gate = CompletableDeferred<WorkPageResult>()
        var first = true
        f.pages["u2"] = { if (first) { first = false; gate.await() } else page(listOf(2), null) }
        f.feed.refresh()
        val job = launch { f.feed.loadMore() }
        runCurrent()
        job.cancel()
        job.join()
        assertEquals(LoadState.Idle, f.feed.state.value.append)
        f.feed.loadMore()
        assertEquals(listOf(1L, 2L), f.feed.state.value.ids)
    }

    @Test fun failed_refresh_keeps_existing_list() = runTest {
        val f = Fixture({ page(listOf(1, 2), null) })
        f.feed.refresh()
        f.first = { throw java.io.IOException() }
        f.feed.refresh()
        assertEquals(listOf(1L, 2L), f.feed.state.value.ids)
        assertEquals(LoadState.Failed(ApiError.NoConnection), f.feed.state.value.refresh)
    }

    @Test fun failed_first_refresh_leaves_empty_list_and_failed_state() = runTest {
        val f = Fixture({ throw SocketTimeoutException() })
        f.feed.refresh()
        assertTrue(f.feed.state.value.ids.isEmpty())
        assertEquals(LoadState.Failed(ApiError.Timeout), f.feed.state.value.refresh)
    }

    @Test fun concurrent_load_more_makes_one_request() = runTest {
        val f = Fixture({ page(listOf(1), "u2") })
        val gate = CompletableDeferred<WorkPageResult>()
        f.pages["u2"] = { gate.await() }
        f.feed.refresh()
        val a = launch { f.feed.loadMore() }
        val b = launch { f.feed.loadMore() }
        runCurrent()
        gate.complete(page(listOf(2), null))
        a.join()
        b.join()
        assertEquals(listOf("u2"), f.requested)
        assertEquals(listOf(1L, 2L), f.feed.state.value.ids)
    }

    @Test fun refresh_during_load_more_does_not_keep_stale_items() = runTest {
        val f = Fixture({ page(listOf(1), "u2") })
        val gate = CompletableDeferred<WorkPageResult>()
        f.pages["u2"] = { gate.await() }
        f.feed.refresh()
        val more = launch { f.feed.loadMore() }
        runCurrent()
        f.first = { page(listOf(5), null) }
        val refresh = launch { f.feed.refresh() }
        runCurrent()
        gate.complete(page(listOf(2), null))
        more.join()
        refresh.join()
        assertEquals(listOf(5L), f.feed.state.value.ids)
        assertTrue(f.feed.state.value.endReached)
    }

    @Test fun refresh_clears_hint_and_end_reached() = runTest {
        val f = Fixture({ page(listOf(1), "u2") })
        f.pages["u2"] = { page(listOf(1), null) }
        f.feed.refresh()
        f.feed.loadMore()
        assertTrue(f.feed.state.value.hasNewerHint)
        assertTrue(f.feed.state.value.endReached)
        f.first = { page(listOf(1), "u2") }
        f.feed.refresh()
        assertFalse(f.feed.state.value.hasNewerHint)
        assertFalse(f.feed.state.value.endReached)
    }

    @Test fun load_more_before_first_refresh_does_nothing() = runTest {
        val f = Fixture({ page(listOf(1), "u2") })
        f.feed.loadMore()
        assertTrue(f.requested.isEmpty())
        assertTrue(f.feed.state.value.ids.isEmpty())
    }

    @Test fun empty_first_page_is_idle_with_no_ids_and_end_reached() = runTest {
        val f = Fixture({ page(emptyList(), null) })
        f.feed.refresh()
        val s = f.feed.state.value
        assertTrue(s.ids.isEmpty())
        assertEquals(LoadState.Idle, s.refresh)
        assertTrue(s.endReached)
    }

    @Test fun refresh_waiting_behind_load_more_shows_loading_at_once() = runTest {
        val f = Fixture({ page(listOf(1), "u2") })
        val gate = CompletableDeferred<WorkPageResult>()
        f.pages["u2"] = { gate.await() }
        f.feed.refresh()
        val more = launch { f.feed.loadMore() }
        runCurrent()
        val refresh = launch { f.feed.refresh() }
        runCurrent()
        assertEquals(LoadState.Loading, f.feed.state.value.refresh)
        gate.complete(page(listOf(2), null))
        more.join()
        refresh.join()
    }

    @Test fun refresh_cancelled_while_waiting_restores_prior_state() = runTest {
        val f = Fixture({ page(listOf(1), "u2") })
        val gate = CompletableDeferred<WorkPageResult>()
        f.pages["u2"] = { gate.await() }
        f.feed.refresh()
        f.first = { throw java.io.IOException() }
        f.feed.refresh()
        val more = launch { f.feed.loadMore() }
        runCurrent()
        val refresh = launch { f.feed.refresh() }
        runCurrent()
        refresh.cancel()
        refresh.join()
        assertEquals(LoadState.Failed(ApiError.NoConnection), f.feed.state.value.refresh)
        gate.complete(page(listOf(2), null))
        more.join()
    }

    @Test fun rate_limited_refresh_stays_loading_and_retries_after_gate() = runTest {
        val gate = Gate()
        var calls = 0
        val f = Fixture({
            if (calls++ == 0) throw RateLimitedException(30)
            page(listOf(1, 2), null)
        }, awaitGate = gate::await)
        val refresh = launch { f.feed.refresh() }
        runCurrent()
        assertEquals(LoadState.Loading, f.feed.state.value.refresh)
        assertEquals(1, gate.waits)
        assertEquals(1, calls)
        gate.open.complete(Unit)
        refresh.join()
        assertEquals(listOf(1L, 2L), f.feed.state.value.ids)
        assertEquals(LoadState.Idle, f.feed.state.value.refresh)
        assertEquals(2, calls)
    }

    @Test fun rate_limited_load_more_stays_loading_and_retries_after_gate() = runTest {
        val gate = Gate()
        val f = Fixture({ page(listOf(1), "u2") }, awaitGate = gate::await)
        var calls = 0
        f.pages["u2"] = {
            if (calls++ == 0) throw RateLimitedException(30)
            page(listOf(2), null)
        }
        f.feed.refresh()
        val more = launch { f.feed.loadMore() }
        runCurrent()
        assertEquals(LoadState.Loading, f.feed.state.value.append)
        assertEquals(1, gate.waits)
        gate.open.complete(Unit)
        more.join()
        assertEquals(listOf("u2", "u2"), f.requested)
        assertEquals(listOf(1L, 2L), f.feed.state.value.ids)
        assertEquals(LoadState.Idle, f.feed.state.value.append)
    }

    @Test fun second_rate_limit_with_an_open_gate_waits_a_second_before_retrying() = runTest {
        var calls = 0
        val f = Fixture({
            if (calls++ < 3) throw RateLimitedException(0)
            page(listOf(1), null)
        })
        val refresh = launch { f.feed.refresh() }
        runCurrent()
        assertEquals(2, calls)
        advanceTimeBy(1001)
        assertEquals(3, calls)
        refresh.join()
        assertEquals(listOf(1L), f.feed.state.value.ids)
        assertEquals(4, calls)
    }

    @Test fun rate_limits_with_an_open_gate_back_off_doubling_up_to_a_minute() = runTest {
        val attempts = mutableListOf<Long>()
        val f = Fixture({
            attempts += testScheduler.currentTime
            if (attempts.size <= 9) throw RateLimitedException(0)
            page(listOf(1), "u2")
        })
        f.feed.refresh()
        assertEquals(listOf(0L, 0, 1_000, 3_000, 7_000, 15_000, 31_000, 63_000, 123_000, 183_000), attempts)

        val start = testScheduler.currentTime
        val appendAttempts = mutableListOf<Long>()
        f.pages["u2"] = {
            appendAttempts += testScheduler.currentTime - start
            if (appendAttempts.size <= 2) throw RateLimitedException(0)
            page(listOf(2), null)
        }
        f.feed.loadMore()
        assertEquals(listOf(0L, 0, 1_000), appendAttempts)
    }

    @Test fun cancel_while_waiting_for_gate_restores_prior_state() = runTest {
        val gate = Gate()
        val f = Fixture({ page(listOf(1), "u2") }, awaitGate = gate::await)
        f.pages["u2"] = { throw RateLimitedException(30) }
        f.feed.refresh()
        val more = launch { f.feed.loadMore() }
        runCurrent()
        more.cancel()
        more.join()
        assertEquals(LoadState.Idle, f.feed.state.value.append)
        f.first = { throw RateLimitedException(30) }
        val refresh = launch { f.feed.refresh() }
        runCurrent()
        assertEquals(LoadState.Loading, f.feed.state.value.refresh)
        refresh.cancel()
        refresh.join()
        assertEquals(LoadState.Idle, f.feed.state.value.refresh)
        assertEquals(listOf(1L), f.feed.state.value.ids)
    }

    @Test fun append_without_new_ids_sets_stalled() = runTest {
        val f = Fixture({ page(listOf(1, 2), "u2") })
        f.pages["u2"] = { page(listOf(1, 2), "u3") }
        f.pages["u3"] = { page(listOf(3), "u4") }
        f.feed.refresh()
        assertFalse(f.feed.state.value.stalled)
        f.feed.loadMore()
        assertTrue(f.feed.state.value.stalled)
        f.feed.loadMore()
        assertFalse(f.feed.state.value.stalled)
        assertEquals(listOf(1L, 2L, 3L), f.feed.state.value.ids)
    }

    @Test fun refresh_clears_stalled() = runTest {
        val f = Fixture({ page(listOf(1), "u2") })
        f.pages["u2"] = { page(listOf(1), "u3") }
        f.feed.refresh()
        f.feed.loadMore()
        assertTrue(f.feed.state.value.stalled)
        f.feed.refresh()
        assertFalse(f.feed.state.value.stalled)
    }

    @Test fun empty_last_page_is_not_stalled() = runTest {
        val f = Fixture({ page(listOf(1), "u2") })
        f.pages["u2"] = { page(emptyList(), null) }
        f.feed.refresh()
        f.feed.loadMore()
        assertFalse(f.feed.state.value.stalled)
        assertTrue(f.feed.state.value.endReached)
    }

    @Test fun feed_without_hints_never_sets_newer_hint() = runTest {
        val f = Fixture({ page(listOf(1, 2, 3), "u2") }, hintsNewer = false)
        f.pages["u2"] = { page(listOf(3, 4), null) }
        f.feed.refresh()
        f.feed.loadMore()
        assertEquals(listOf(1L, 2L, 3L, 4L), f.feed.state.value.ids)
        assertFalse(f.feed.state.value.hasNewerHint)
    }

    @Test fun fixed_feed_starts_with_its_ids_and_never_loads() = runTest {
        var loads = 0
        val feed = Feed(
            EntityStore(),
            { loads++; page(listOf(9), "u2") },
            { loads++; page(listOf(9), null) },
            initialIds = listOf(3, 1, 2),
        )
        assertEquals(listOf(3L, 1L, 2L), feed.state.value.ids)
        assertTrue(feed.state.value.endReached)
        feed.refresh()
        feed.loadMore()
        assertEquals(0, loads)
        assertEquals(listOf(3L, 1L, 2L), feed.state.value.ids)
        assertEquals(LoadState.Idle, feed.state.value.refresh)
    }

    @Test fun series_page_merges_its_series() = runTest {
        val f = Fixture({ page(listOf(1), "u2").copy(series = series(5, "S", watched = true)) })
        f.pages["u2"] = { page(listOf(2), null) }
        f.feed.refresh()
        assertEquals(series(5, "S", watched = true), f.store.series.value[5])
        f.feed.loadMore()
        assertEquals(series(5, "S", watched = true), f.store.series.value[5])
    }
}
