package dev.sprax.emakimono.ui.common

import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.api.UserPageResult
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.UserFeed
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import dev.sprax.emakimono.data.api.ApiError
import dev.sprax.emakimono.data.feed.LoadState
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ArtistPaneTest {
    private class GatedApi : UnusedAppApi() {
        var requests = 0
        var fail = false
        var empty = false
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun recommendedUsers(): UserPageResult {
            requests++
            gate?.await()
            if (fail) throw SocketTimeoutException()
            if (empty) return UserPageResult(emptyList(), emptyList(), emptyMap(), null)
            return UserPageResult(
                users = listOf(user(1), user(2)),
                works = listOf(previewWork(11), previewWork(12), previewWork(13), previewWork(21)),
                previews = mapOf(1L to listOf(11L, 12L, 13L), 2L to listOf(21L)),
                nextUrl = null,
            )
        }
        override suspend fun follow(userId: Long, private: Boolean) = CompletableDeferred<Unit>().await()
    }

    private class Fixture(scope: TestScope) {
        val api = GatedApi()
        val store = EntityStore()
        val feeds = FeedRegistry()
        val messages = Messages()
        val shown = mutableListOf<String>().also { shown ->
            scope.backgroundScope.launch { messages.events.collect { shown += it } }
        }
        val mutations = Mutations(store, api, messages, scope.backgroundScope)
        val feed = UserFeed(store, api::recommendedUsers, api::nextUsers)
        val pane = ArtistPane(feed, store, feeds, mutations, messages, scope.backgroundScope)
    }

    @Test fun rows_join_users_previews_and_works_from_the_store() = runTest {
        val f = Fixture(this)
        runCurrent()
        assertEquals(0, f.api.requests)
        assertTrue(f.pane.state.value.rows.isEmpty())
        f.pane.show()
        runCurrent()
        val rows = f.pane.state.value.rows
        assertEquals(1, f.api.requests)
        assertEquals(listOf(1L, 2L), rows.map { it.id })
        assertEquals("u1", rows.first().name)
        assertFalse(rows.first().followed)
        assertEquals(
            listOf(PreviewUi(11, "s11", false, false), PreviewUi(12, "s12", false, false), PreviewUi(13, "s13", false, false)),
            rows.first().previews,
        )
        assertEquals(listOf(21L), rows.last().previews.map { it.id })

        f.store.updateWork(12) { it.copy(isBookmarked = true) }
        runCurrent()
        assertTrue(f.pane.state.value.rows.first().previews[1].liked)
    }

    @Test fun follow_in_the_store_changes_the_row() = runTest {
        val f = Fixture(this)
        f.pane.show()
        runCurrent()
        f.pane.toggleFollow(1)
        runCurrent()
        val rows = f.pane.state.value.rows
        assertTrue(rows.first().followed)
        assertFalse(rows.last().followed)
        assertEquals(listOf(1L, 2L), rows.map { it.id })
    }

    @Test fun open_preview_feed_holds_that_artists_previews() = runTest {
        val f = Fixture(this)
        f.pane.show()
        runCurrent()
        val key = f.pane.openPreview(1)
        assertEquals(listOf(11L, 12L, 13L), f.feeds.get(key)!!.state.value.ids)
        assertEquals(key, f.pane.openPreview(1))
        assertNotEquals(key, f.pane.openPreview(2))
    }

    @Test fun release_drops_every_preview_feed() = runTest {
        val f = Fixture(this)
        f.pane.show()
        runCurrent()
        val first = f.pane.openPreview(1)
        val second = f.pane.openPreview(2)
        f.pane.release()
        assertNull(f.feeds.get(first))
        assertNull(f.feeds.get(second))
    }

    @Test fun first_load_failure_is_in_state_and_retry_recovers() = runTest {
        val f = Fixture(this)
        f.api.fail = true
        f.pane.show()
        runCurrent()
        assertEquals(LoadState.Failed(ApiError.Timeout), f.pane.state.value.refresh)
        assertTrue(f.pane.state.value.rows.isEmpty())
        assertFalse(f.pane.state.value.isEmpty)
        assertEquals(emptyList<String>(), f.shown)

        f.api.fail = false
        f.pane.refresh()
        runCurrent()
        assertEquals(LoadState.Idle, f.pane.state.value.refresh)
        assertEquals(listOf(1L, 2L), f.pane.state.value.rows.map { it.id })
    }

    @Test fun empty_first_page_is_empty() = runTest {
        val f = Fixture(this)
        f.api.empty = true
        f.pane.show()
        runCurrent()
        assertTrue(f.pane.state.value.isEmpty)
        assertTrue(f.pane.state.value.rows.isEmpty())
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
        assertEquals(1, f.api.requests)
        assertEquals(listOf(1L, 2L), f.pane.state.value.rows.map { it.id })
    }

    @Test fun refresh_failure_with_rows_reports_a_message_and_keeps_rows() = runTest {
        val f = Fixture(this)
        f.pane.show()
        runCurrent()
        f.api.fail = true
        f.pane.refresh()
        runCurrent()
        assertEquals(listOf("Pixiv took too long to answer"), f.shown)
        assertEquals(listOf(1L, 2L), f.pane.state.value.rows.map { it.id })
        assertFalse(f.pane.state.value.isEmpty)
    }
}

private fun previewWork(id: Long) = work(id).copy(pages = listOf(WorkPage("s$id", "m$id", "l$id", "o$id")))
