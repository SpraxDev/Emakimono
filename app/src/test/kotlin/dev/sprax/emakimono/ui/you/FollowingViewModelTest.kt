package dev.sprax.emakimono.ui.you

import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.api.UserPageResult
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.UserFeed
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.ui.common.Messages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FollowingViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private class FollowApi : UnusedAppApi() {
        val unfollows = mutableListOf<Long>()
        override suspend fun unfollow(userId: Long) { unfollows += userId }
    }

    private class Fixture(scope: TestScope) {
        val api = FollowApi()
        val store = EntityStore()
        val mutations = Mutations(store, api, Messages(), scope.backgroundScope)
        val calls = mutableListOf<Boolean>()

        fun feed(private: Boolean) = UserFeed(store, {
            calls += private
            val artist = if (private) PRIVATE_ARTIST else PUBLIC_ARTIST
            UserPageResult(listOf(user(artist).copy(isFollowed = true)), emptyList(), emptyMap(), null)
        }, { error("no next page") })

        fun viewModel() = FollowingViewModel(::feed, store, mutations, Messages(), FeedRegistry())
    }

    @Test fun private_follows_are_not_requested_until_shown() = runTest {
        val f = Fixture(this)
        val viewModel = f.viewModel()
        assertEquals(listOf(false), f.calls)
        viewModel.setShowPrivate(true)
        viewModel.setShowPrivate(false)
        viewModel.setShowPrivate(true)
        assertEquals(listOf(false, true), f.calls)
        assertEquals(listOf(PRIVATE_ARTIST), viewModel.private.state.value.rows.map { it.id })
    }

    @Test fun unfollowed_artist_stays_in_the_list() = runTest {
        val f = Fixture(this)
        val viewModel = f.viewModel()
        viewModel.public.toggleFollow(PUBLIC_ARTIST)
        runCurrent()
        val rows = viewModel.public.state.value.rows
        assertEquals(listOf(PUBLIC_ARTIST), rows.map { it.id })
        assertEquals(listOf(false), rows.map { it.followed })
        assertEquals(listOf(PUBLIC_ARTIST), f.api.unfollows)
    }

    private companion object {
        const val PUBLIC_ARTIST = 1L
        const val PRIVATE_ARTIST = 2L
    }
}
