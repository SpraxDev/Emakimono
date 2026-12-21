package dev.sprax.emakimono.ui.viewer

import dev.sprax.emakimono.data.model.UserWorkType
import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import dev.sprax.emakimono.ui.common.Messages
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WorkDetailsTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun caption_breaks_become_newlines() {
        assertEquals("a\nb\nc", captionToText("a<br />b<BR>c"))
    }

    @Test fun caption_links_keep_their_text() {
        assertEquals("see site now", captionToText("see <a href=\"https://x.example\" target=\"_blank\">site</a> now"))
    }

    @Test fun caption_entities_are_decoded() {
        assertEquals("a & <b> 'c' \"d\"", captionToText("a &amp; &lt;b&gt; &#39;c&#39; &quot;d&quot;"))
    }

    @Test fun caption_strips_other_tags() {
        assertEquals("x and y", captionToText("<strong>x</strong> and <span class=\"s\">y</span>"))
    }

    @Test fun date_is_formatted_in_english() {
        assertEquals("20 December 2026", formatDate("2026-12-20T09:15:00+09:00"))
    }

    private class DetailsApi(
        val relatedPage: () -> WorkPageResult = { WorkPageResult(emptyList(), emptyList(), emptyList(), null) },
        val userWorksPage: () -> WorkPageResult = { WorkPageResult(emptyList(), emptyList(), emptyList(), null) },
    ) : UnusedAppApi() {
        var relatedCalls = 0
        var userWorksCalls = 0
        override suspend fun related(workId: Long): WorkPageResult = relatedPage().also { relatedCalls++ }
        override suspend fun userWorks(userId: Long, type: UserWorkType): WorkPageResult = userWorksPage().also { userWorksCalls++ }
    }

    private fun illustrated(id: Long): Work = work(id).copy(pages = listOf(WorkPage("s$id", "m$id", "l$id", "o$id")))

    private fun page(works: List<Work>) = WorkPageResult(works, listOf(user(10)), emptyList(), null)

    private suspend fun loadedFeed(store: EntityStore, works: List<Work>) =
        Feed(store, { page(works) }, { error("no next page") }).also { it.refresh() }

    private fun TestScope.viewModel(store: EntityStore, feed: Feed, api: DetailsApi, registry: FeedRegistry = FeedRegistry()) =
        ViewerViewModel(
            feed = feed,
            startWorkId = 1,
            store = store,
            mutations = Mutations(store, api, Messages(), backgroundScope),
            messages = Messages(),
            feeds = registry,
            relatedFeed = { id -> Feed(store, { api.related(id) }, api::next) },
            userWorksFeed = { id -> Feed(store, { api.userWorks(id, UserWorkType.Illust) }, api::next) },
            seriesPlace = { error("unused") },
            enqueue = { _, _, _, _ -> 0 },
            downloadJobs = MutableStateFlow(emptyList()),
            transfers = MutableStateFlow(emptyMap()),
            savedPages = { emptyMap() },
        )

    @Test fun details_are_not_loaded_when_work_is_shown() = runTest {
        val store = EntityStore()
        val api = DetailsApi()
        val vm = viewModel(store, loadedFeed(store, (1L..5L).map(::illustrated)), api)
        (0..4).forEach(vm::onWorkShown)
        assertEquals(0, api.relatedCalls)
        assertEquals(0, api.userWorksCalls)
        assertTrue(vm.details.value.isEmpty())
    }

    @Test fun details_load_once_when_requested() = runTest {
        val store = EntityStore()
        val api = DetailsApi()
        val vm = viewModel(store, loadedFeed(store, (1L..5L).map(::illustrated)), api)
        vm.requestDetails(2)
        vm.requestDetails(2)
        assertEquals(1, api.relatedCalls)
        assertEquals(1, api.userWorksCalls)
        assertNotNull(vm.details.value[2])
    }

    @Test fun more_from_excludes_the_shown_work_and_caps_at_ten() = runTest {
        val store = EntityStore()
        val artistWorks = (1L..12L).map(::illustrated)
        val api = DetailsApi(userWorksPage = { page(artistWorks) })
        val vm = viewModel(store, loadedFeed(store, listOf(illustrated(3))), api)
        vm.requestDetails(3)
        val moreFrom = vm.details.value.getValue(3).state.value.moreFrom
        assertEquals(listOf(1L, 2L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L), moreFrom.map { it.id })
        assertEquals("s4", moreFrom[2].imageUrl)
    }

    @Test fun related_failure_does_not_affect_more_from() = runTest {
        val store = EntityStore()
        val api = DetailsApi(
            relatedPage = { throw IOException("offline") },
            userWorksPage = { page(listOf(illustrated(7), illustrated(8))) },
        )
        val vm = viewModel(store, loadedFeed(store, listOf(illustrated(1))), api)
        vm.requestDetails(1)
        val state = vm.details.value.getValue(1).state.value
        assertTrue(state.relatedLoad is LoadState.Failed)
        assertEquals(LoadState.Idle, state.moreFromLoad)
        assertEquals(listOf(7L, 8L), state.moreFrom.map { it.id })
    }

    @Test fun details_beyond_ten_release_the_oldest_not_opened() = runTest {
        val store = EntityStore()
        val registry = FeedRegistry()
        val vm = viewModel(store, loadedFeed(store, (1L..12L).map(::illustrated)), DetailsApi(), registry)
        vm.requestDetails(1)
        vm.requestDetails(2)
        val first = vm.details.value.getValue(1).state.value
        val second = vm.details.value.getValue(2).state.value
        vm.markOpened(first.relatedFeedKey)
        (3L..11L).forEach(vm::requestDetails)
        assertEquals(10, vm.details.value.size)
        assertNull(vm.details.value[2])
        assertNull(registry.get(second.relatedFeedKey))
        assertNull(registry.get(second.moreFromFeedKey))
        assertNotNull(registry.get(first.relatedFeedKey))
    }
}
