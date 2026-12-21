package dev.sprax.emakimono.ui.common

import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.work
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FeedPaneTest {
    private class FakeApi : UnusedAppApi() {
        var calls = 0
        var fail = false
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun recommended(): WorkPageResult {
            calls++
            gate?.await()
            if (fail) throw SocketTimeoutException()
            return WorkPageResult(listOf(tileWork(1), tileWork(2)), emptyList(), emptyList(), null)
        }
    }

    private class Fixture(scope: TestScope) {
        val api = FakeApi()
        val store = EntityStore()
        val feeds = FeedRegistry()
        val messages = Messages()
        val shown = mutableListOf<String>().also { shown ->
            scope.backgroundScope.launch { messages.events.collect { shown += it } }
        }
        val feed = Feed(store, api::recommended, api::next)
        val pane = FeedPane(feed, store, feeds, messages, scope.backgroundScope)
    }

    @Test fun nothing_is_requested_before_show() = runTest {
        val f = Fixture(this)
        runCurrent()
        assertEquals(0, f.api.calls)
        assertTrue(f.pane.state.value.tiles.isEmpty())
        assertFalse(f.pane.state.value.isEmpty)
    }

    @Test fun show_twice_loads_once() = runTest {
        val f = Fixture(this)
        f.pane.show()
        runCurrent()
        f.pane.show()
        runCurrent()
        assertEquals(1, f.api.calls)
        assertEquals(listOf(1L, 2L), f.pane.state.value.tiles.map { it.id })
    }

    @Test fun refresh_then_show_loads_once() = runTest {
        val f = Fixture(this)
        f.pane.refresh()
        runCurrent()
        f.pane.show()
        runCurrent()
        assertEquals(1, f.api.calls)
        assertEquals(listOf(1L, 2L), f.pane.state.value.tiles.map { it.id })
    }

    @Test fun refresh_while_loading_sends_no_second_request() = runTest {
        val f = Fixture(this)
        val gate = CompletableDeferred<Unit>().also { f.api.gate = it }
        f.pane.refresh()
        runCurrent()
        f.pane.refresh()
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertEquals(1, f.api.calls)
        assertEquals(listOf(1L, 2L), f.pane.state.value.tiles.map { it.id })
    }

    @Test fun refresh_failure_with_tiles_reports_a_message_and_keeps_tiles() = runTest {
        val f = Fixture(this)
        f.pane.show()
        runCurrent()
        f.api.fail = true
        f.pane.refresh()
        runCurrent()
        assertEquals(listOf("Pixiv took too long to answer"), f.shown)
        assertEquals(listOf(1L, 2L), f.pane.state.value.tiles.map { it.id })
        assertTrue(f.pane.state.value.refresh is LoadState.Failed)
    }

    @Test fun first_load_failure_is_in_state_not_a_message() = runTest {
        val f = Fixture(this)
        f.api.fail = true
        f.pane.show()
        runCurrent()
        assertTrue(f.pane.state.value.refresh is LoadState.Failed)
        assertFalse(f.pane.state.value.isEmpty)
        assertEquals(emptyList<String>(), f.shown)
    }

    @Test fun like_in_the_store_changes_the_tile() = runTest {
        val f = Fixture(this)
        f.pane.show()
        runCurrent()
        assertFalse(f.pane.state.value.tiles.first().liked)
        f.store.merge(listOf(tileWork(1).copy(isBookmarked = true)), emptyList())
        runCurrent()
        assertTrue(f.pane.state.value.tiles.first().liked)
        assertFalse(f.pane.state.value.tiles.last().liked)
    }

    @Test fun release_removes_the_key() = runTest {
        val f = Fixture(this)
        assertSame(f.feed, f.feeds.get(f.pane.feedKey))
        f.pane.release()
        assertNull(f.feeds.get(f.pane.feedKey))
    }
}

private fun tileWork(id: Long) = work(id).copy(pages = listOf(WorkPage("s", "m$id", "l", "o")))
