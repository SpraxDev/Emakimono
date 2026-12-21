package dev.sprax.emakimono.ui.search

import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.api.UserPageResult
import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.UserFeed
import dev.sprax.emakimono.data.model.SearchSort
import dev.sprax.emakimono.data.model.SearchTarget
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import dev.sprax.emakimono.ui.common.Messages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ResultsViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private class Fixture(scope: TestScope, val exactTag: Boolean = false, val isPremium: Boolean = false) {
        val store = EntityStore()
        val feeds = FeedRegistry()
        val searches = mutableListOf<Triple<String, SearchSort, SearchTarget>>()
        val userSearches = mutableListOf<String>()
        val mutations = Mutations(store, object : UnusedAppApi() {}, Messages(), scope.backgroundScope)

        fun searchFeed(word: String, sort: SearchSort, target: SearchTarget) = Feed(store, {
            searches += Triple(word, sort, target)
            val illust = work(searches.size.toLong()).copy(pages = listOf(WorkPage("s", "m", "l", "o")))
            WorkPageResult(listOf(illust), emptyList(), emptyList(), null)
        }, { error("no next page") })

        fun searchUsersFeed(word: String) = UserFeed(store, {
            userSearches += word
            UserPageResult(listOf(user(4)), emptyList(), emptyMap(), null)
        }, { error("no next page") })

        val viewModel = ResultsViewModel(
            "landscape",
            exactTag,
            isPremium,
            ::searchFeed,
            ::searchUsersFeed,
            store,
            mutations,
            Messages(),
            feeds,
        )
    }

    @Test fun tag_search_starts_exact() = runTest {
        val f = Fixture(this, exactTag = true)
        assertEquals(SearchOptions(SearchSort.Newest, SearchTarget.ExactTag), f.viewModel.options.value)
        assertEquals(listOf(Triple("landscape", SearchSort.Newest, SearchTarget.ExactTag)), f.searches)
        val plain = Fixture(this)
        assertEquals(SearchOptions(SearchSort.Newest, SearchTarget.PartialTag), plain.viewModel.options.value)
    }

    @Test fun popular_is_offered_only_to_premium() = runTest {
        assertEquals(listOf(SearchSort.Newest, SearchSort.Oldest), Fixture(this).viewModel.sorts)
        assertEquals(
            listOf(SearchSort.Newest, SearchSort.Oldest, SearchSort.Popular),
            Fixture(this, isPremium = true).viewModel.sorts,
        )
    }

    @Test fun changing_sort_starts_a_new_feed_with_both_options_and_releases_the_old_key() = runTest {
        val f = Fixture(this)
        val vm = f.viewModel
        vm.setTarget(SearchTarget.ExactTag)
        val oldKey = vm.works.value.feedKey
        assertNotNull(f.feeds.get(oldKey))
        vm.setSort(SearchSort.Oldest)
        val newPane = vm.works.value
        assertNull(f.feeds.get(oldKey))
        assertNotNull(f.feeds.get(newPane.feedKey))
        assertEquals(SearchOptions(SearchSort.Oldest, SearchTarget.ExactTag), vm.options.value)
        assertEquals(Triple("landscape", SearchSort.Oldest, SearchTarget.ExactTag), f.searches.last())
        assertEquals(listOf(3L), newPane.state.value.tiles.map { it.id })
    }

    @Test fun artists_load_when_first_selected() = runTest {
        val f = Fixture(this)
        assertEquals(emptyList<String>(), f.userSearches)
        f.viewModel.selectTab(ARTISTS_TAB)
        f.viewModel.selectTab(WORKS_TAB)
        f.viewModel.selectTab(ARTISTS_TAB)
        assertEquals(listOf("landscape"), f.userSearches)
        assertEquals(ARTISTS_TAB, f.viewModel.selectedTab.value)
        assertEquals(listOf(4L), f.viewModel.artists.state.value.rows.map { it.id })
        assertEquals(1, f.searches.size)
    }

    @Test fun choosing_the_current_option_again_requests_nothing() = runTest {
        val f = Fixture(this)
        val key = f.viewModel.works.value.feedKey
        f.viewModel.setSort(SearchSort.Newest)
        f.viewModel.setTarget(SearchTarget.PartialTag)
        assertEquals(1, f.searches.size)
        assertEquals(key, f.viewModel.works.value.feedKey)
        assertNotNull(f.feeds.get(key))
    }
}
