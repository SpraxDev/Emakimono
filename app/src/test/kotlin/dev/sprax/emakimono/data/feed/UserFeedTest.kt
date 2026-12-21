package dev.sprax.emakimono.data.feed

import dev.sprax.emakimono.data.api.ApiError
import dev.sprax.emakimono.data.api.RateLimitedException
import dev.sprax.emakimono.data.api.UserPageResult
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UserFeedTest {
    private fun page(userIds: List<Long>, next: String?) = UserPageResult(
        users = userIds.map { user(it) },
        works = userIds.map { work(it * 100) },
        previews = userIds.associateWith { listOf(it * 100) },
        nextUrl = next,
    )

    private class Fixture(
        first: suspend () -> UserPageResult,
        val pages: MutableMap<String, suspend () -> UserPageResult> = mutableMapOf(),
        awaitGate: suspend () -> Unit = {},
    ) {
        val store = EntityStore()
        val requested = mutableListOf<String>()
        val feed = UserFeed(store, first, { url -> requested += url; pages.getValue(url)() }, awaitGate)
    }

    @Test fun first_page_merges_users_works_and_previews() = runTest {
        val f = Fixture({ page(listOf(1, 2), "u2") })
        val unknownWhenPublished = mutableListOf<Long>()
        val watcher = launch(UnconfinedTestDispatcher(testScheduler)) {
            f.feed.state.collect { state ->
                unknownWhenPublished += state.ids.filter { it !in f.store.users.value || it !in f.store.previews.value }
            }
        }
        f.feed.refresh()
        watcher.cancel()
        assertEquals(listOf(1L, 2L), f.feed.state.value.ids)
        assertEquals(setOf(1L, 2L), f.store.users.value.keys)
        assertEquals(setOf(100L, 200L), f.store.works.value.keys)
        assertEquals(mapOf(1L to listOf(100L), 2L to listOf(200L)), f.store.previews.value)
        assertFalse(f.feed.state.value.endReached)
        assertEquals(LoadState.Idle, f.feed.state.value.refresh)
        assertEquals(emptyList<Long>(), unknownWhenPublished)
    }

    @Test fun append_drops_known_users() = runTest {
        val f = Fixture({ page(listOf(1, 2), "u2") })
        f.pages["u2"] = { page(listOf(2, 3, 3), null) }
        f.feed.refresh()
        f.feed.loadMore()
        assertEquals(listOf(1L, 2L, 3L), f.feed.state.value.ids)
        assertTrue(f.feed.state.value.endReached)
        assertEquals(setOf(1L, 2L, 3L), f.store.previews.value.keys)
        f.feed.loadMore()
        assertEquals(listOf("u2"), f.requested)
    }

    @Test fun rate_limited_load_waits_for_the_gate_and_continues() = runTest {
        val gate = CompletableDeferred<Unit>()
        var waits = 0
        var calls = 0
        val f = Fixture({
            if (calls++ == 0) throw RateLimitedException(30)
            page(listOf(1), null)
        }, awaitGate = { waits++; gate.await() })
        val refresh = launch { f.feed.refresh() }
        runCurrent()
        assertEquals(LoadState.Loading, f.feed.state.value.refresh)
        assertEquals(1, waits)
        assertEquals(1, calls)
        gate.complete(Unit)
        refresh.join()
        assertEquals(listOf(1L), f.feed.state.value.ids)
        assertEquals(LoadState.Idle, f.feed.state.value.refresh)
        assertEquals(2, calls)
    }

    @Test fun failed_append_keeps_the_list() = runTest {
        val f = Fixture({ page(listOf(1), "u2") })
        var calls = 0
        f.pages["u2"] = {
            if (calls++ == 0) throw SocketTimeoutException()
            page(listOf(2), null)
        }
        f.feed.refresh()
        f.feed.loadMore()
        assertEquals(listOf(1L), f.feed.state.value.ids)
        assertEquals(LoadState.Failed(ApiError.Timeout), f.feed.state.value.append)
        f.feed.loadMore()
        assertEquals(listOf(1L, 2L), f.feed.state.value.ids)
        assertEquals(LoadState.Idle, f.feed.state.value.append)
    }

    @Test fun empty_page_with_next_url_stalls() = runTest {
        val f = Fixture({ page(listOf(1), "u2") })
        f.pages["u2"] = { page(emptyList(), "u3") }
        f.pages["u3"] = { page(listOf(2), null) }
        f.feed.refresh()
        f.feed.loadMore()
        assertTrue(f.feed.state.value.stalled)
        assertFalse(f.feed.state.value.endReached)
        f.feed.loadMore()
        assertFalse(f.feed.state.value.stalled)
        assertEquals(listOf(1L, 2L), f.feed.state.value.ids)
    }
}
