package dev.sprax.emakimono.ui.likes

import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.data.store.work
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
class LikesViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private class LikesApi : UnusedAppApi() {
        val likes = mutableListOf<Pair<Long, Boolean>>()
        val unlikes = mutableListOf<Long>()
        override suspend fun like(workId: Long, private: Boolean) { likes += workId to private }
        override suspend fun unlike(workId: Long) { unlikes += workId }
    }

    private inner class Fixture(scope: TestScope) {
        val api = LikesApi()
        val store = EntityStore()
        val mutations = Mutations(store, api, Messages(), scope.backgroundScope)
        val calls = mutableListOf<Pair<Long, Boolean>>()

        fun feed(userId: Long, private: Boolean) = Feed(store, {
            calls += userId to private
            if (private) store.markPrivateLikes(listOf(PRIVATE_WORK), private = true)
            page(if (private) PRIVATE_WORK else PUBLIC_WORK)
        }, { error("no next page") })

        fun viewModel() = LikesViewModel(USER, store, ::feed, mutations, Messages(), FeedRegistry())
    }

    private fun page(workId: Long) = WorkPageResult(
        listOf(work(workId).copy(isBookmarked = true, pages = listOf(WorkPage("s", "m", "l", "o")))),
        emptyList(),
        emptyList(),
        null,
    )

    @Test fun private_list_is_not_requested_until_shown() = runTest {
        val f = Fixture(this)
        val viewModel = f.viewModel()
        assertEquals(listOf(USER to false), f.calls)
        viewModel.setShowPrivate(true)
        assertEquals(listOf(USER to false, USER to true), f.calls)
    }

    @Test fun switching_back_keeps_the_public_list_without_a_request() = runTest {
        val f = Fixture(this)
        val viewModel = f.viewModel()
        viewModel.setShowPrivate(true)
        viewModel.setShowPrivate(false)
        viewModel.setShowPrivate(true)
        assertEquals(listOf(USER to false, USER to true), f.calls)
        assertEquals(listOf(PUBLIC_WORK), viewModel.public.state.value.tiles.map { it.id })
    }

    @Test fun unliked_work_stays_in_the_list_with_liked_false() = runTest {
        val f = Fixture(this)
        val viewModel = f.viewModel()
        viewModel.toggleLike(PUBLIC_WORK)
        runCurrent()
        val tiles = viewModel.public.state.value.tiles
        assertEquals(listOf(PUBLIC_WORK), tiles.map { it.id })
        assertEquals(listOf(false), tiles.map { it.liked })
        assertEquals(listOf(PUBLIC_WORK), f.api.unlikes)
    }

    @Test fun relike_in_the_private_list_is_sent_as_private() = runTest {
        val f = Fixture(this)
        val viewModel = f.viewModel()
        viewModel.setShowPrivate(true)
        viewModel.toggleLike(PRIVATE_WORK)
        runCurrent()
        viewModel.toggleLike(PRIVATE_WORK)
        runCurrent()
        assertEquals(listOf(PRIVATE_WORK to true), f.api.likes)
    }

    @Test fun relike_in_the_public_list_is_sent_as_public() = runTest {
        val f = Fixture(this)
        val viewModel = f.viewModel()
        viewModel.setShowPrivate(true)
        viewModel.setShowPrivate(false)
        viewModel.toggleLike(PUBLIC_WORK)
        runCurrent()
        viewModel.toggleLike(PUBLIC_WORK)
        runCurrent()
        assertEquals(listOf(PUBLIC_WORK to false), f.api.likes)
    }

    private companion object {
        const val USER = 5L
        const val PUBLIC_WORK = 1L
        const val PRIVATE_WORK = 2L
    }
}
