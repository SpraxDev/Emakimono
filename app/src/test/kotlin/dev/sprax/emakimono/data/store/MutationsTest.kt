package dev.sprax.emakimono.data.store

import dev.sprax.emakimono.data.api.RateLimitedException
import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.ui.common.Messages
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class MutationsTest {
    private class Call(val text: String, val id: Long) {
        val result = CompletableDeferred<Unit>()
        fun succeed() = result.complete(Unit)
        fun fail(error: Throwable = IOException()) = result.completeExceptionally(error)
    }

    private class FakeApi : UnusedAppApi() {
        val calls = mutableListOf<Call>()
        private val inFlight = mutableMapOf<Long, Int>()
        var maxInFlightPerId = 0

        val texts get() = calls.map { it.text }

        private suspend fun record(text: String, id: Long) {
            val call = Call(text, id)
            calls += call
            val now = inFlight.getOrDefault(id, 0) + 1
            inFlight[id] = now
            maxInFlightPerId = maxOf(maxInFlightPerId, now)
            try {
                call.result.await()
            } finally {
                inFlight[id] = inFlight.getValue(id) - 1
            }
        }

        override suspend fun like(workId: Long, private: Boolean) =
            record("like $workId ${if (private) "private" else "public"}", workId)
        override suspend fun unlike(workId: Long) = record("unlike $workId", workId)
        override suspend fun follow(userId: Long, private: Boolean) =
            record("follow $userId${if (private) " private" else ""}", userId)
        override suspend fun unfollow(userId: Long) = record("unfollow $userId", userId)
        override suspend fun watch(seriesId: Long) = record("watch $seriesId", seriesId)
        override suspend fun unwatch(seriesId: Long) = record("unwatch $seriesId", seriesId)
    }

    private class Fixture(scope: TestScope, rateLimitWait: () -> String? = { null }) {
        val store = EntityStore()
        val api = FakeApi()
        val messages = Messages()
        val shown = mutableListOf<String>()
        val mutations = Mutations(store, api, messages, scope.backgroundScope, rateLimitWait)

        init {
            scope.backgroundScope.launch { messages.events.collect { shown += it } }
        }

        fun work(id: Long) = store.works.value.getValue(id)
        fun user(id: Long) = store.users.value.getValue(id)
        fun series(id: Long) = store.series.value.getValue(id)
    }

    private fun TestScope.fixture(vararg works: Work, rateLimitWait: () -> String? = { null }) =
        Fixture(this, rateLimitWait).also { it.store.merge(works.toList(), listOf(user(10).copy(name = "N"))) }

    @Test fun like_updates_store_before_request_finishes() = runTest {
        val f = fixture(work(1).copy(totalBookmarks = 5))
        f.mutations.setLiked(1, true)
        assertTrue(f.work(1).isBookmarked)
        assertEquals(6, f.work(1).totalBookmarks)
        runCurrent()
        assertEquals(listOf("like 1 public"), f.api.texts)
        assertFalse(f.api.calls[0].result.isCompleted)
    }

    @Test fun unlike_decrements_but_not_below_zero() = runTest {
        val f = fixture(work(1).copy(isBookmarked = true, totalBookmarks = 3), work(2).copy(isBookmarked = true))
        f.mutations.setLiked(1, false)
        f.mutations.toggleLike(2)
        assertFalse(f.work(1).isBookmarked)
        assertEquals(2, f.work(1).totalBookmarks)
        assertFalse(f.work(2).isBookmarked)
        assertEquals(0, f.work(2).totalBookmarks)
    }

    @Test fun three_quick_taps_send_one_request_then_reconcile() = runTest {
        val f = fixture(work(1))
        f.mutations.toggleLike(1)
        runCurrent()
        f.mutations.toggleLike(1)
        f.mutations.toggleLike(1)
        assertTrue(f.work(1).isBookmarked)
        assertEquals(1, f.work(1).totalBookmarks)
        f.api.calls[0].succeed()
        runCurrent()
        assertEquals(listOf("like 1 public"), f.api.texts)
        assertTrue(f.work(1).isBookmarked)
        assertEquals(1, f.work(1).totalBookmarks)
        assertEquals(emptyList<String>(), f.shown)
    }

    @Test fun two_quick_taps_end_unliked_with_add_then_delete() = runTest {
        val f = fixture(work(1))
        f.mutations.toggleLike(1)
        runCurrent()
        f.mutations.toggleLike(1)
        runCurrent()
        assertEquals(listOf("like 1 public"), f.api.texts)
        f.api.calls[0].succeed()
        runCurrent()
        assertEquals(listOf("like 1 public", "unlike 1"), f.api.texts)
        f.api.calls[1].succeed()
        runCurrent()
        assertEquals(1, f.api.maxInFlightPerId)
        assertFalse(f.work(1).isBookmarked)
        assertEquals(0, f.work(1).totalBookmarks)
        assertEquals(2, f.api.calls.size)
    }

    @Test fun failure_rolls_back_to_confirmed_state_and_reports() = runTest {
        val f = fixture(work(1, "T").copy(totalBookmarks = 7))
        f.mutations.toggleLike(1)
        runCurrent()
        f.api.calls[0].fail()
        runCurrent()
        assertFalse(f.work(1).isBookmarked)
        assertEquals(7, f.work(1).totalBookmarks)
        assertEquals(listOf("Couldn't like T: No connection"), f.shown)
    }

    @Test fun failure_drops_queued_desire() = runTest {
        val f = fixture(work(1, "T").copy(isBookmarked = true, totalBookmarks = 4))
        f.mutations.toggleLike(1)
        runCurrent()
        f.mutations.toggleLike(1)
        f.mutations.toggleLike(1)
        f.api.calls[0].fail()
        runCurrent()
        assertEquals(listOf("unlike 1"), f.api.texts)
        assertTrue(f.work(1).isBookmarked)
        assertEquals(4, f.work(1).totalBookmarks)
        assertEquals(listOf("Couldn't remove like from T: No connection"), f.shown)
    }

    @Test fun tap_after_failure_sends_again() = runTest {
        val f = fixture(work(1))
        f.mutations.toggleLike(1)
        runCurrent()
        f.api.calls[0].fail()
        runCurrent()
        f.mutations.toggleLike(1)
        assertTrue(f.work(1).isBookmarked)
        runCurrent()
        assertEquals(listOf("like 1 public", "like 1 public"), f.api.texts)
        f.api.calls[1].succeed()
        runCurrent()
        assertTrue(f.work(1).isBookmarked)
        assertEquals(1, f.work(1).totalBookmarks)
    }

    @Test fun private_like_sends_private_restrict() = runTest {
        val f = fixture(work(1))
        f.mutations.setLiked(1, true, private = true)
        runCurrent()
        assertEquals(listOf("like 1 private"), f.api.texts)
        assertTrue(f.work(1).isBookmarked)
    }

    @Test fun making_public_like_private_sends_add_again() = runTest {
        val f = fixture(work(1))
        f.mutations.setLiked(1, true)
        runCurrent()
        f.api.calls[0].succeed()
        runCurrent()
        f.mutations.setLiked(1, true, private = true)
        runCurrent()
        assertEquals(listOf("like 1 public", "like 1 private"), f.api.texts)
        assertTrue(f.work(1).isBookmarked)
        assertEquals(1, f.work(1).totalBookmarks)
    }

    @Test fun works_are_independent() = runTest {
        val f = fixture(work(1), work(2))
        f.mutations.toggleLike(1)
        f.mutations.toggleLike(2)
        runCurrent()
        assertEquals(listOf("like 1 public", "like 2 public"), f.api.texts)
        f.api.calls[1].succeed()
        f.mutations.toggleLike(2)
        runCurrent()
        assertEquals(listOf("like 1 public", "like 2 public", "unlike 2"), f.api.texts)
        assertFalse(f.api.calls[0].result.isCompleted)
    }

    @Test fun follow_and_unfollow_mirror_like_behaviour() = runTest {
        val f = fixture()
        f.mutations.toggleFollow(10)
        assertTrue(f.user(10).isFollowed)
        runCurrent()
        f.mutations.toggleFollow(10)
        f.mutations.toggleFollow(10)
        assertTrue(f.user(10).isFollowed)
        f.api.calls[0].succeed()
        runCurrent()
        assertEquals(listOf("follow 10"), f.api.texts)

        f.mutations.setFollowed(10, false)
        assertFalse(f.user(10).isFollowed)
        runCurrent()
        f.api.calls[1].fail()
        runCurrent()
        assertTrue(f.user(10).isFollowed)
        assertEquals(listOf("follow 10", "unfollow 10"), f.api.texts)
        assertEquals(1, f.api.maxInFlightPerId)
        assertEquals(listOf("Couldn't unfollow N: No connection"), f.shown)

        f.store.merge(emptyList(), listOf(user(11).copy(name = "M")))
        f.mutations.setFollowed(11, true)
        runCurrent()
        f.api.calls[2].fail()
        runCurrent()
        assertFalse(f.store.users.value.getValue(11).isFollowed)
        assertEquals("Couldn't follow M: No connection", f.shown.last())
    }

    @Test fun refollow_of_a_known_private_follow_stays_private() = runTest {
        val f = fixture()
        f.store.merge(emptyList(), listOf(user(10).copy(isFollowed = true)))
        f.store.markPrivateFollows(listOf(10L), private = true)
        f.mutations.toggleFollow(10)
        runCurrent()
        f.api.calls[0].succeed()
        runCurrent()
        f.mutations.toggleFollow(10)
        runCurrent()
        assertEquals(listOf("unfollow 10", "follow 10 private"), f.api.texts)
    }

    @Test fun a_tap_that_follows_privately_because_of_the_mark_says_so() = runTest {
        val f = fixture()
        f.store.markPrivateFollows(listOf(10L), private = true)
        f.mutations.toggleFollow(10)
        runCurrent()
        assertEquals(listOf("follow 10 private"), f.api.texts)
        assertEquals(listOf("Followed privately, as before"), f.shown)
    }

    @Test fun menu_follows_public_taps_and_unfollows_say_nothing() = runTest {
        val f = fixture()
        f.store.merge(emptyList(), listOf(user(11), user(12).copy(isFollowed = true)))
        f.store.markPrivateFollows(listOf(10L, 12L), private = true)
        f.mutations.setFollowed(10, true, private = true)
        f.mutations.toggleFollow(11)
        f.mutations.toggleFollow(12)
        runCurrent()
        assertEquals(listOf("follow 10 private", "follow 11", "unfollow 12"), f.api.texts)
        assertEquals(emptyList<String>(), f.shown)
    }

    @Test fun follow_of_an_unmarked_user_is_public() = runTest {
        val f = fixture()
        f.store.markPrivateFollows(listOf(11L), private = true)
        f.mutations.toggleFollow(10)
        runCurrent()
        assertEquals(listOf("follow 10"), f.api.texts)
    }

    @Test fun following_privately_sends_restrict_private_and_marks_the_follow_private() = runTest {
        val f = fixture()
        f.mutations.setFollowed(10, true, private = true)
        assertTrue(f.user(10).isFollowed)
        runCurrent()
        assertEquals(listOf("follow 10 private"), f.api.texts)
        f.api.calls[0].succeed()
        runCurrent()
        assertTrue(f.store.isPrivateFollow(10))
        assertTrue(f.user(10).isFollowed)
    }

    @Test fun following_publicly_an_artist_followed_privately_sends_public_and_clears_the_mark() = runTest {
        val f = fixture()
        f.store.merge(emptyList(), listOf(user(10).copy(isFollowed = true)))
        f.store.markPrivateFollows(listOf(10L), private = true)
        f.mutations.setFollowed(10, true)
        runCurrent()
        assertEquals(listOf("follow 10"), f.api.texts)
        f.api.calls[0].succeed()
        runCurrent()
        assertFalse(f.store.isPrivateFollow(10))
        assertTrue(f.user(10).isFollowed)
    }

    @Test fun a_tap_after_unfollowing_a_private_follow_follows_privately_again() = runTest {
        val f = fixture()
        f.mutations.setFollowed(10, true, private = true)
        runCurrent()
        f.api.calls[0].succeed()
        runCurrent()
        f.mutations.setFollowed(10, false)
        runCurrent()
        f.api.calls[1].succeed()
        runCurrent()
        f.mutations.toggleFollow(10)
        runCurrent()
        assertEquals(listOf("follow 10 private", "unfollow 10", "follow 10 private"), f.api.texts)
    }

    @Test fun public_then_private_in_quick_succession_ends_private() = runTest {
        val f = fixture()
        f.mutations.setFollowed(10, true)
        runCurrent()
        f.mutations.setFollowed(10, true, private = true)
        f.api.calls[0].succeed()
        runCurrent()
        f.api.calls[1].succeed()
        runCurrent()
        assertEquals(listOf("follow 10", "follow 10 private"), f.api.texts)
        assertTrue(f.store.isPrivateFollow(10))
        assertTrue(f.user(10).isFollowed)
    }

    @Test fun a_failed_private_follow_returns_the_button_and_reports() = runTest {
        val f = fixture()
        f.mutations.setFollowed(10, true, private = true)
        runCurrent()
        f.api.calls[0].fail()
        runCurrent()
        assertFalse(f.user(10).isFollowed)
        assertFalse(f.store.isPrivateFollow(10))
        assertEquals(listOf("Couldn't follow N: No connection"), f.shown)
    }

    @Test fun a_rate_limited_follow_reports_the_wait() = runTest {
        val f = fixture(rateLimitWait = { "1:10" })
        f.mutations.setFollowed(10, true, private = true)
        runCurrent()
        f.api.calls[0].fail(HttpException(Response.error<Unit>(429, "".toResponseBody())))
        runCurrent()
        assertFalse(f.user(10).isFollowed)
        assertEquals(listOf("Pixiv is limiting requests, try again in 1:10"), f.shown)
    }

    @Test fun unknown_work_is_ignored() = runTest {
        val f = fixture(work(1))
        f.mutations.toggleLike(99)
        f.mutations.setLiked(98, true)
        f.mutations.toggleFollow(99)
        runCurrent()
        assertEquals(emptyList<String>(), f.api.texts)
        assertEquals(setOf(1L), f.store.works.value.keys)
        assertEquals(setOf(10L), f.store.users.value.keys)
    }

    @Test fun rate_limited_failure_rolls_back_with_wait_time() = runTest {
        var wait: String? = null
        val f = fixture(work(1).copy(totalBookmarks = 2), rateLimitWait = { wait })
        val tooMany = { HttpException(Response.error<Unit>(429, "".toResponseBody())) }
        f.mutations.toggleLike(1)
        runCurrent()
        f.api.calls[0].fail(tooMany())
        runCurrent()
        assertFalse(f.work(1).isBookmarked)
        assertEquals(2, f.work(1).totalBookmarks)
        wait = "0:45"
        f.mutations.toggleFollow(10)
        runCurrent()
        f.api.calls[1].fail(tooMany())
        runCurrent()
        assertFalse(f.user(10).isFollowed)
        assertEquals(
            listOf("Pixiv is limiting requests, try again later", "Pixiv is limiting requests, try again in 0:45"),
            f.shown,
        )
    }

    @Test fun refused_by_gate_reports_wait_from_error() = runTest {
        val f = fixture(work(1))
        f.mutations.toggleLike(1)
        runCurrent()
        f.api.calls[0].fail(RateLimitedException(125))
        runCurrent()
        assertFalse(f.work(1).isBookmarked)
        assertEquals(listOf("Pixiv is limiting requests, try again in 2:05"), f.shown)
    }

    @Test fun a_list_page_loaded_during_a_change_keeps_its_private_mark_when_the_change_ends() = runTest {
        val f = fixture(work(1).copy(isBookmarked = true))
        f.store.merge(emptyList(), listOf(user(10).copy(isFollowed = true)))
        f.mutations.setLiked(1, false)
        f.mutations.setFollowed(10, false)
        runCurrent()
        f.mutations.listedLikes(listOf(1L), private = true)
        f.mutations.listedFollows(listOf(10L), private = true)
        f.api.calls.forEach { it.succeed() }
        runCurrent()
        assertTrue(f.store.isPrivateLike(1))
        assertTrue(f.store.isPrivateFollow(10))
    }

    @Test fun merge_during_pending_like_keeps_optimistic_state() = runTest {
        val f = fixture(work(1).copy(totalBookmarks = 5))
        f.mutations.toggleLike(1)
        runCurrent()
        f.store.merge(listOf(work(1, "Renamed").copy(totalBookmarks = 5)), emptyList())
        assertTrue(f.work(1).isBookmarked)
        assertEquals(6, f.work(1).totalBookmarks)
        assertEquals("Renamed", f.work(1).title)
    }

    @Test fun merge_after_settled_like_takes_server_state() = runTest {
        val f = fixture(work(1).copy(totalBookmarks = 5))
        f.mutations.toggleLike(1)
        runCurrent()
        f.api.calls[0].succeed()
        runCurrent()
        f.store.merge(listOf(work(1).copy(isBookmarked = false, totalBookmarks = 9)), emptyList())
        assertFalse(f.work(1).isBookmarked)
        assertEquals(9, f.work(1).totalBookmarks)
    }

    @Test fun merge_during_pending_follow_keeps_optimistic_state() = runTest {
        val f = fixture()
        f.mutations.toggleFollow(10)
        runCurrent()
        f.store.merge(emptyList(), listOf(user(10).copy(name = "Renamed")))
        assertTrue(f.user(10).isFollowed)
        assertEquals("Renamed", f.user(10).name)
    }

    @Test fun rollback_after_merge_restores_confirmed_state() = runTest {
        val f = fixture(work(1).copy(totalBookmarks = 5))
        f.mutations.toggleLike(1)
        f.mutations.toggleFollow(10)
        runCurrent()
        f.store.merge(listOf(work(1, "Renamed").copy(totalBookmarks = 5)), listOf(user(10).copy(name = "Renamed")))
        f.api.calls.forEach { it.fail() }
        runCurrent()
        assertFalse(f.work(1).isBookmarked)
        assertEquals(5, f.work(1).totalBookmarks)
        assertEquals("Renamed", f.work(1).title)
        assertFalse(f.user(10).isFollowed)
        f.store.merge(listOf(work(1).copy(isBookmarked = true, totalBookmarks = 8)), emptyList())
        assertTrue(f.work(1).isBookmarked)
        assertEquals(8, f.work(1).totalBookmarks)
    }

    @Test fun watch_is_optimistic_and_rolls_back_on_failure() = runTest {
        val f = fixture()
        f.store.mergeSeries(listOf(series(5, "S", watched = false)))
        f.mutations.setWatched(5, true)
        assertEquals(true, f.series(5).watched)
        runCurrent()
        assertEquals(listOf("watch 5"), f.api.texts)
        f.api.calls[0].fail()
        runCurrent()
        assertEquals(false, f.series(5).watched)
        assertEquals(listOf("Couldn't watch S: No connection"), f.shown)
    }

    @Test fun three_quick_watch_toggles_send_at_most_one_request_at_a_time_and_end_on_the_last() = runTest {
        val f = fixture()
        f.store.mergeSeries(listOf(series(5, watched = false)))
        f.mutations.toggleWatch(5)
        runCurrent()
        f.mutations.toggleWatch(5)
        runCurrent()
        f.mutations.toggleWatch(5)
        runCurrent()
        assertEquals(listOf("watch 5"), f.api.texts)
        assertEquals(true, f.series(5).watched)
        f.store.mergeSeries(listOf(series(5, watched = false)))
        assertEquals(true, f.series(5).watched)
        f.api.calls[0].succeed()
        runCurrent()
        assertEquals(listOf("watch 5"), f.api.texts)
        assertEquals(1, f.api.maxInFlightPerId)
        assertEquals(true, f.series(5).watched)

        f.mutations.toggleWatch(5)
        runCurrent()
        f.mutations.toggleWatch(5)
        f.mutations.toggleWatch(5)
        f.api.calls[1].succeed()
        runCurrent()
        assertEquals(listOf("watch 5", "unwatch 5"), f.api.texts)
        assertEquals(false, f.series(5).watched)
        assertEquals(1, f.api.maxInFlightPerId)
        assertEquals(emptyList<String>(), f.shown)
    }

    @Test fun rate_limited_watch_reports_the_wait() = runTest {
        val f = fixture()
        f.store.mergeSeries(listOf(series(5, watched = true)))
        f.mutations.toggleWatch(5)
        runCurrent()
        f.api.calls[0].fail(RateLimitedException(125))
        runCurrent()
        assertEquals(true, f.series(5).watched)
        assertEquals(listOf("Pixiv is limiting requests, try again in 2:05"), f.shown)
    }

    @Test fun a_tap_that_likes_privately_because_of_the_mark_says_so() = runTest {
        val f = fixture(work(1))
        f.store.markPrivateLikes(listOf(1L), private = true)
        f.mutations.toggleLike(1)
        runCurrent()
        assertEquals(listOf("like 1 private"), f.api.texts)
        assertEquals(listOf("Liked privately, as before"), f.shown)
    }

    @Test fun menu_likes_public_taps_and_unlikes_say_nothing() = runTest {
        val f = fixture(work(1), work(2), work(3).copy(isBookmarked = true))
        f.store.markPrivateLikes(listOf(1L, 3L), private = true)
        f.mutations.setLiked(1, true, private = true)
        f.mutations.toggleLike(2)
        f.mutations.toggleLike(3)
        runCurrent()
        assertEquals(listOf("like 1 private", "like 2 public", "unlike 3"), f.api.texts)
        assertEquals(emptyList<String>(), f.shown)
    }

    @Test fun relike_of_a_known_private_like_stays_private() = runTest {
        val f = fixture(work(1).copy(isBookmarked = true))
        f.store.markPrivateLikes(listOf(1L), private = true)
        f.mutations.toggleLike(1)
        runCurrent()
        f.api.calls[0].succeed()
        runCurrent()
        f.mutations.toggleLike(1)
        runCurrent()
        assertEquals(listOf("unlike 1", "like 1 private"), f.api.texts)
    }

    @Test fun private_like_marks_the_work_private() = runTest {
        val f = fixture(work(1))
        f.mutations.setLiked(1, true, private = true)
        runCurrent()
        f.api.calls[0].succeed()
        runCurrent()
        assertTrue(f.store.isPrivateLike(1))
    }

    @Test fun relike_while_a_private_like_is_in_flight_stays_private() = runTest {
        val f = fixture(work(1))
        f.mutations.setLiked(1, true, private = true)
        runCurrent()
        f.mutations.toggleLike(1)
        f.mutations.toggleLike(1)
        f.api.calls[0].succeed()
        runCurrent()
        assertEquals(listOf("like 1 private"), f.api.texts)
        assertTrue(f.work(1).isBookmarked)
        assertTrue(f.store.isPrivateLike(1))
    }

    @Test fun a_private_like_is_marked_before_pixiv_answers() = runTest {
        val f = fixture(work(1))
        f.mutations.setLiked(1, true, private = true)
        assertTrue(f.store.isPrivateLike(1))
        runCurrent()
        assertFalse(f.api.calls[0].result.isCompleted)
        assertTrue(f.store.isPrivateLike(1))
    }

    @Test fun a_private_follow_is_marked_before_pixiv_answers() = runTest {
        val f = fixture()
        f.mutations.setFollowed(10, true, private = true)
        assertTrue(f.store.isPrivateFollow(10))
        runCurrent()
        assertFalse(f.api.calls[0].result.isCompleted)
        assertTrue(f.store.isPrivateFollow(10))
    }

    @Test fun a_public_like_of_a_private_like_keeps_the_mark_until_pixiv_confirms() = runTest {
        val f = fixture(work(1).copy(isBookmarked = true))
        f.store.markPrivateLikes(listOf(1L), private = true)
        f.mutations.setLiked(1, true)
        runCurrent()
        assertTrue(f.store.isPrivateLike(1))
        f.api.calls[0].succeed()
        runCurrent()
        assertFalse(f.store.isPrivateLike(1))
    }

    @Test fun a_failed_public_like_of_a_private_like_keeps_the_mark() = runTest {
        val f = fixture(work(1).copy(isBookmarked = true))
        f.store.markPrivateLikes(listOf(1L), private = true)
        f.mutations.setLiked(1, true)
        runCurrent()
        f.api.calls[0].fail()
        runCurrent()
        assertTrue(f.store.isPrivateLike(1))
        assertTrue(f.work(1).isBookmarked)
    }

    @Test fun a_failed_private_follow_after_a_confirmed_public_one_ends_public() = runTest {
        val f = fixture()
        f.mutations.setFollowed(10, true)
        runCurrent()
        f.mutations.setFollowed(10, true, private = true)
        assertTrue(f.store.isPrivateFollow(10))
        f.api.calls[0].succeed()
        runCurrent()
        f.api.calls[1].fail()
        runCurrent()
        assertEquals(listOf("follow 10", "follow 10 private"), f.api.texts)
        assertFalse(f.store.isPrivateFollow(10))
        assertTrue(f.user(10).isFollowed)
    }

    @Test fun a_private_like_taken_back_before_it_is_sent_leaves_no_mark() = runTest {
        val f = fixture(work(1))
        f.mutations.setLiked(1, true, private = true)
        f.mutations.setLiked(1, false)
        runCurrent()
        assertEquals(emptyList<String>(), f.api.texts)
        assertFalse(f.store.isPrivateLike(1))
    }

    @Test fun failed_private_like_leaves_no_private_mark() = runTest {
        val f = fixture(work(1))
        f.mutations.setLiked(1, true, private = true)
        runCurrent()
        f.api.calls[0].fail()
        runCurrent()
        assertFalse(f.store.isPrivateLike(1))
        assertFalse(f.work(1).isBookmarked)
    }

    @Test fun watch_on_a_series_with_unknown_state_sets_it_watched() = runTest {
        val f = fixture()
        f.store.mergeSeries(listOf(series(5, watched = null)))
        f.mutations.toggleWatch(5)
        assertEquals(true, f.series(5).watched)
        runCurrent()
        assertEquals(listOf("watch 5"), f.api.texts)
        f.api.calls[0].succeed()
        runCurrent()
        assertEquals(true, f.series(5).watched)
        assertEquals(1, f.api.calls.size)
    }

    @Test fun failed_watch_on_unknown_state_restores_unknown() = runTest {
        val f = fixture()
        f.store.mergeSeries(listOf(series(5, "S", watched = null)))
        f.mutations.setWatched(5, true)
        assertEquals(true, f.series(5).watched)
        runCurrent()
        f.api.calls[0].fail()
        runCurrent()
        assertEquals(null, f.series(5).watched)
        assertEquals(listOf("watch 5"), f.api.texts)
        assertEquals(listOf("Couldn't watch S: No connection"), f.shown)
    }

    @Test fun like_publicly_clears_the_private_mark() = runTest {
        val f = fixture(work(1))
        f.store.markPrivateLikes(listOf(1L), private = true)
        f.mutations.setLiked(1, true)
        runCurrent()
        f.api.calls[0].succeed()
        runCurrent()
        assertFalse(f.store.isPrivateLike(1))
        f.mutations.toggleLike(1)
        runCurrent()
        f.api.calls[1].succeed()
        runCurrent()
        f.mutations.toggleLike(1)
        runCurrent()
        assertEquals(listOf("like 1 public", "unlike 1", "like 1 public"), f.api.texts)
    }

    @Test fun private_like_finishing_after_clear_leaves_no_mark() = runTest {
        val f = fixture(work(1))
        f.mutations.setLiked(1, true, private = true)
        runCurrent()
        f.store.clear()
        f.api.calls[0].succeed()
        runCurrent()
        assertFalse(f.store.isPrivateLike(1))
        assertEquals(emptySet<Long>(), f.store.works.value.keys)
    }

    @Test fun failures_after_clear_report_nothing() = runTest {
        val f = fixture(work(1, "T"))
        f.store.mergeSeries(listOf(series(5, "S", watched = false)))
        f.mutations.toggleLike(1)
        f.mutations.toggleFollow(10)
        f.mutations.toggleWatch(5)
        runCurrent()
        f.store.clear()
        f.api.calls.forEach { it.fail() }
        runCurrent()
        assertEquals(listOf("like 1 public", "follow 10", "watch 5"), f.api.texts)
        assertEquals(emptyList<String>(), f.shown)
    }
}
