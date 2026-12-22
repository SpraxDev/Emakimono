package dev.sprax.emakimono.ui.home

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.sprax.emakimono.data.api.ApiError
import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.api.UserPageResult
import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.feed.RecommendedFeed
import dev.sprax.emakimono.data.feed.UserFeed
import dev.sprax.emakimono.data.model.RankingMode
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.model.WorkType
import dev.sprax.emakimono.data.settings.HomeStart
import dev.sprax.emakimono.data.settings.LocalSettings
import dev.sprax.emakimono.data.settings.MemoryDataStore
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import dev.sprax.emakimono.ui.common.Messages
import dev.sprax.emakimono.ui.common.PreviewUi
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun page(index: Int) = WorkPage("s$index", "m$index", "l$index", "o$index")

    private fun tileWork(id: Long, pages: Int = 1, width: Int = 1000, height: Int = 1000) =
        work(id).copy(pages = List(pages) { page(it) }, width = width, height = height)

    private class GatedApi : UnusedAppApi() {
        val likes = mutableListOf<CompletableDeferred<Unit>>()
        override suspend fun like(workId: Long, private: Boolean) = CompletableDeferred<Unit>().also { likes += it }.await()
    }

    private inner class Sources(val store: EntityStore) {
        var forYouCalls = 0
        var followingCalls = 0
        var artistCalls = 0
        val rankingCalls = mutableMapOf<RankingMode, Int>()
        var forYouRanking: List<Work> = emptyList()
        var followingFails = false
        var offline = false

        private fun checkOnline() {
            if (offline) throw IOException()
        }

        val forYou = RecommendedFeed(store, {
            forYouCalls++
            checkOnline()
            WorkPageResult(listOf(tileWork(1)), emptyList(), forYouRanking, null)
        }, { error("no next page") })

        val following = Feed(store, {
            followingCalls++
            checkOnline()
            if (followingFails) throw SocketTimeoutException()
            result(listOf(tileWork(2)))
        }, { error("no next page") })

        fun ranking(mode: RankingMode) = Feed(store, {
            rankingCalls.merge(mode, 1, Int::plus)
            checkOnline()
            result(listOf(tileWork(3)))
        }, { error("no next page") })

        val artists = UserFeed(store, {
            artistCalls++
            checkOnline()
            UserPageResult(listOf(user(4)), emptyList(), emptyMap(), null)
        }, { error("no next page") })
    }

    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    private fun homeViewModel(
        forYou: RecommendedFeed,
        store: EntityStore,
        mutations: Mutations = Mutations(store, GatedApi(), Messages(), GlobalScope),
        messages: Messages = Messages(),
        feeds: FeedRegistry = FeedRegistry(),
        settings: LocalSettings = LocalSettings(MemoryDataStore()),
        sources: Sources = Sources(store),
        online: Flow<Boolean> = MutableStateFlow(true),
    ) = HomeViewModel(forYou, sources.following, sources::ranking, sources.artists, store, mutations, messages, feeds, settings, online)

    private fun homeViewModel(
        sources: Sources,
        feeds: FeedRegistry = FeedRegistry(),
        settings: LocalSettings = LocalSettings(MemoryDataStore()),
        online: Flow<Boolean> = MutableStateFlow(true),
    ) = homeViewModel(sources.forYou, sources.store, feeds = feeds, settings = settings, sources = sources, online = online)

    private fun viewModel(store: EntityStore = EntityStore(), first: suspend () -> WorkPageResult): HomeViewModel {
        val feed = RecommendedFeed(store, first, { error("no next page") })
        return homeViewModel(feed, store)
    }

    private fun TestScope.collect(messages: Messages) =
        mutableListOf<String>().also { shown -> backgroundScope.launch { messages.events.collect { shown += it } } }

    private fun result(works: List<Work>) = WorkPageResult(works, emptyList(), emptyList(), null)

    private fun tileFor(work: Work) = viewModel { result(listOf(work)) }.forYou.state.value.tiles.single()

    @Test fun for_you_loads_again_when_the_connection_comes_back_after_no_connection() = runTest {
        val store = EntityStore()
        val online = MutableStateFlow(false)
        var calls = 0
        val feed = RecommendedFeed(store, {
            calls++
            if (calls == 1) throw IOException() else result(listOf(tileWork(1)))
        }, { error("no next page") })
        val vm = homeViewModel(feed, store, online = online)
        assertEquals(LoadState.Failed(ApiError.NoConnection), vm.forYou.state.value.refresh)

        online.value = true

        assertEquals(2, calls)
        assertEquals(listOf(1L), vm.forYou.state.value.tiles.map { it.id })
        online.value = false
        online.value = true
        assertEquals(2, calls)
    }

    @Test fun every_opened_tab_that_failed_for_no_connection_loads_again_when_back_online() = runTest {
        val sources = Sources(EntityStore()).apply { offline = true }
        val online = MutableStateFlow(false)
        val vm = homeViewModel(sources, online = online)
        vm.selectTab(FOLLOWING_TAB)
        vm.selectTab(RANKINGS_TAB)
        vm.selectTab(ARTISTS_TAB)
        assertEquals(LoadState.Failed(ApiError.NoConnection), vm.following.state.value.refresh)
        assertEquals(LoadState.Failed(ApiError.NoConnection), vm.artists.state.value.refresh)

        sources.offline = false
        online.value = true

        assertEquals(listOf(1L), vm.forYou.state.value.tiles.map { it.id })
        assertEquals(listOf(2L), vm.following.state.value.tiles.map { it.id })
        assertEquals(listOf(3L), vm.rankingPane(RankingMode.Daily).state.value.tiles.map { it.id })
        assertEquals(listOf(4L), vm.artists.state.value.rows.map { it.id })
        assertEquals(2, sources.followingCalls)
        assertEquals(mapOf(RankingMode.Daily to 2), sources.rankingCalls)
        assertEquals(2, sources.artistCalls)
    }

    @Test fun tabs_never_opened_stay_unloaded_when_back_online() = runTest {
        val sources = Sources(EntityStore()).apply { offline = true }
        val online = MutableStateFlow(false)
        homeViewModel(sources, online = online)

        sources.offline = false
        online.value = true

        assertEquals(2, sources.forYouCalls)
        assertEquals(0, sources.followingCalls)
        assertEquals(emptyMap<RankingMode, Int>(), sources.rankingCalls)
        assertEquals(0, sources.artistCalls)
    }

    @Test fun a_tab_failed_for_another_reason_is_left_alone_when_back_online() = runTest {
        val sources = Sources(EntityStore()).apply { followingFails = true }
        val online = MutableStateFlow(false)
        val vm = homeViewModel(sources, online = online)
        vm.selectTab(FOLLOWING_TAB)

        online.value = true

        assertEquals(1, sources.followingCalls)
        assertEquals(LoadState.Failed(ApiError.Timeout), vm.following.state.value.refresh)
    }

    @Test fun shown_content_after_a_failed_refresh_stays_when_back_online() = runTest {
        val sources = Sources(EntityStore())
        val online = MutableStateFlow(true)
        val vm = homeViewModel(sources, online = online)
        vm.selectTab(FOLLOWING_TAB)
        sources.offline = true
        online.value = false
        vm.forYou.refresh()
        vm.following.refresh()
        assertEquals(LoadState.Failed(ApiError.NoConnection), vm.forYou.state.value.refresh)

        sources.offline = false
        online.value = true

        assertEquals(2, sources.forYouCalls)
        assertEquals(2, sources.followingCalls)
        assertEquals(listOf(1L), vm.forYou.state.value.tiles.map { it.id })
        assertEquals(listOf(2L), vm.following.state.value.tiles.map { it.id })
    }

    @Test fun refreshes_on_creation_and_exposes_tiles() = runTest {
        var calls = 0
        val vm = viewModel { calls++; result(listOf(tileWork(1, pages = 2), tileWork(2))) }
        val state = vm.forYou.state.value
        assertEquals(1, calls)
        assertEquals(listOf(1L, 2L), state.tiles.map { it.id })
        assertEquals("m0", state.tiles.first().imageUrl)
        assertEquals(LoadState.Idle, state.refresh)
    }

    @Test fun tile_reflects_store_changes() = runTest {
        val store = EntityStore()
        val work = tileWork(1)
        val vm = viewModel(store) { result(listOf(work)) }
        assertFalse(vm.forYou.state.value.tiles.single().liked)
        store.merge(listOf(work.copy(isBookmarked = true)), emptyList())
        assertTrue(vm.forYou.state.value.tiles.single().liked)
    }

    @Test fun badge_rules() = runTest {
        assertNull(tileFor(tileWork(1).copy(type = WorkType.Ugoira)).badge)
        assertEquals(true, tileFor(tileWork(1).copy(type = WorkType.Ugoira)).animated)
        assertEquals("Series", tileFor(tileWork(1).copy(seriesId = 5)).badge)
        assertEquals("4 images", tileFor(tileWork(1, pages = 4)).badge)
        assertNull(tileFor(tileWork(1)).badge)
        assertEquals("Series", tileFor(tileWork(1).copy(type = WorkType.Ugoira, seriesId = 5)).badge)
    }

    @Test fun aspect_ratio_is_clamped() = runTest {
        assertEquals(0.5f, tileFor(tileWork(1, width = 1679, height = 3917)).aspectRatio)
        assertEquals(2.0f, tileFor(tileWork(1, width = 4000, height = 1000)).aspectRatio)
        assertEquals(1.0f, tileFor(tileWork(1, width = 1000, height = 1000)).aspectRatio)
    }

    @Test fun empty_feed_sets_isEmpty_only_after_a_successful_load() = runTest {
        val gate = CompletableDeferred<WorkPageResult>()
        val loading = viewModel { gate.await() }
        assertEquals(LoadState.Loading, loading.forYou.state.value.refresh)
        assertFalse(loading.forYou.state.value.isEmpty)
        gate.complete(result(emptyList()))
        assertEquals(LoadState.Idle, loading.forYou.state.value.refresh)
        assertTrue(loading.forYou.state.value.isEmpty)

        val failed = viewModel { throw SocketTimeoutException() }
        assertEquals(LoadState.Failed(ApiError.Timeout), failed.forYou.state.value.refresh)
        assertFalse(failed.forYou.state.value.isEmpty)
    }

    @Test fun ids_missing_from_store_are_skipped() = runTest {
        val feedStore = EntityStore()
        val feed = RecommendedFeed(feedStore, { result(listOf(tileWork(1), tileWork(2), tileWork(3))) }, {
            error("no next page")
        })
        val viewStore = EntityStore().apply { merge(listOf(tileWork(1), tileWork(3)), emptyList()) }
        val vm = homeViewModel(feed, viewStore)
        assertEquals(listOf(1L, 3L), vm.forYou.state.value.tiles.map { it.id })
    }

    @Test fun toggle_like_flips_tile_heart_at_once() = runTest {
        val store = EntityStore()
        val api = GatedApi()
        val mutations = Mutations(store, api, Messages(), backgroundScope)
        val feed = RecommendedFeed(store, { result(listOf(tileWork(1))) }, { error("no next page") })
        val vm = homeViewModel(feed, store, mutations)
        vm.toggleLike(1)
        assertTrue(vm.forYou.state.value.tiles.single().liked)
        runCurrent()
        assertEquals(1, api.likes.size)
        assertFalse(api.likes.single().isCompleted)
    }

    @Test fun refresh_failure_with_tiles_sends_one_message() = runTest {
        val store = EntityStore()
        val messages = Messages()
        val shown = collect(messages)
        var fail = false
        val feed = RecommendedFeed(store, { if (fail) throw SocketTimeoutException() else result(listOf(tileWork(1))) }, {
            error("no next page")
        })
        val vm = homeViewModel(feed, store, messages = messages)
        fail = true
        vm.forYou.refresh()
        runCurrent()
        assertEquals(listOf("Pixiv took too long to answer"), shown)
        assertEquals(1, vm.forYou.state.value.tiles.size)
    }

    @Test fun first_load_failure_sends_no_message() = runTest {
        val store = EntityStore()
        val messages = Messages()
        val shown = collect(messages)
        val feed = RecommendedFeed(store, { throw SocketTimeoutException() }, { error("no next page") })
        val vm = homeViewModel(feed, store, messages = messages)
        runCurrent()
        assertTrue(vm.forYou.state.value.refresh is LoadState.Failed)
        assertEquals(emptyList<String>(), shown)
    }

    @Test fun view_model_registers_and_releases_its_feed() = runTest {
        val store = EntityStore()
        val feeds = FeedRegistry()
        val feed = RecommendedFeed(store, { result(emptyList()) }, { error("no next page") })
        val owner = ViewModelStore()
        val factory = viewModelFactory { initializer { homeViewModel(feed, store, feeds = feeds) } }
        val vm = ViewModelProvider.create(owner, factory)[HomeViewModel::class]
        assertSame(feed.feed, feeds.get(vm.forYou.feedKey))
        owner.clear()
        assertNull(feeds.get(vm.forYou.feedKey))
    }

    @Test fun stalled_feed_is_exposed() = runTest {
        val store = EntityStore()
        val page = WorkPageResult(listOf(tileWork(1)), emptyList(), emptyList(), "next")
        val feed = RecommendedFeed(store, { page }, { page })
        val vm = homeViewModel(feed, store)
        assertFalse(vm.forYou.state.value.stalled)
        vm.forYou.loadMore()
        assertTrue(vm.forYou.state.value.stalled)
    }

    @Test fun only_the_restored_tab_loads_at_start() = runTest {
        val sources = Sources(EntityStore())
        val settings = LocalSettings(MemoryDataStore()).apply { setLastHomeTab(2) }
        val vm = homeViewModel(sources, settings = settings)
        assertEquals(2, vm.selectedTab.value)
        assertEquals(0, sources.forYouCalls)
        assertEquals(0, sources.followingCalls)
        assertEquals(0, sources.artistCalls)
        assertEquals(mapOf(RankingMode.Daily to 1), sources.rankingCalls)
        assertEquals(listOf(3L), vm.rankingPane(RankingMode.Daily).state.value.tiles.map { it.id })
    }

    @Test fun home_opens_on_the_chosen_tab() = runTest {
        val settings = LocalSettings(MemoryDataStore()).apply {
            setHomeStart(HomeStart.Rankings)
            setLastHomeTab(0)
        }
        val vm = homeViewModel(Sources(EntityStore()), settings = settings)
        assertEquals(RANKINGS_TAB, vm.selectedTab.value)
    }

    @Test fun last_used_restores_the_stored_tab() = runTest {
        val settings = LocalSettings(MemoryDataStore()).apply {
            setHomeStart(HomeStart.LastUsed)
            setLastHomeTab(ARTISTS_TAB)
        }
        val vm = homeViewModel(Sources(EntityStore()), settings = settings)
        assertEquals(ARTISTS_TAB, vm.selectedTab.value)
    }

    @Test fun selecting_following_loads_it_once() = runTest {
        val sources = Sources(EntityStore())
        val vm = homeViewModel(sources)
        assertEquals(0, sources.followingCalls)
        vm.selectTab(1)
        vm.selectTab(0)
        vm.selectTab(1)
        assertEquals(1, sources.followingCalls)
        assertEquals(1, sources.forYouCalls)
        assertEquals(listOf(2L), vm.following.state.value.tiles.map { it.id })
    }

    @Test fun ranking_mode_change_loads_that_mode_once_and_keeps_the_others() = runTest {
        val sources = Sources(EntityStore())
        val vm = homeViewModel(sources)
        vm.selectTab(2)
        val daily = vm.rankingPane(RankingMode.Daily)
        vm.setRankingMode(RankingMode.Weekly)
        assertEquals(RankingMode.Weekly, vm.rankingMode.value)
        vm.setRankingMode(RankingMode.Daily)
        vm.setRankingMode(RankingMode.Weekly)
        assertEquals(mapOf(RankingMode.Daily to 1, RankingMode.Weekly to 1), sources.rankingCalls)
        assertSame(daily, vm.rankingPane(RankingMode.Daily))
        assertEquals(listOf(3L), daily.state.value.tiles.map { it.id })
    }

    @Test fun selected_tab_is_stored() = runTest {
        val settings = LocalSettings(MemoryDataStore())
        val vm = homeViewModel(Sources(EntityStore()), settings = settings)
        vm.selectTab(3)
        assertEquals(3, settings.lastHomeTab.first())
        assertEquals(3, vm.selectedTab.value)
    }

    @Test fun ranking_row_comes_from_the_for_you_response_without_a_request() = runTest {
        val sources = Sources(EntityStore()).apply { forYouRanking = listOf(tileWork(7), tileWork(8)) }
        val vm = homeViewModel(sources)
        assertEquals(listOf(PreviewUi(7, "s0", false, false), PreviewUi(8, "s0", false, false)), vm.ranking.value)
        assertEquals(1, sources.forYouCalls)
        assertEquals(emptyMap<RankingMode, Int>(), sources.rankingCalls)
    }

    @Test fun open_ranking_registers_a_fixed_feed_of_the_row() = runTest {
        val sources = Sources(EntityStore()).apply { forYouRanking = listOf(tileWork(7), tileWork(8)) }
        val feeds = FeedRegistry()
        val owner = ViewModelStore()
        val factory = viewModelFactory { initializer { homeViewModel(sources, feeds = feeds) } }
        val vm = ViewModelProvider.create(owner, factory)[HomeViewModel::class]
        val key = vm.openRanking()
        assertEquals(listOf(7L, 8L), feeds.get(key)!!.state.value.ids)
        assertEquals(key, vm.openRanking())
        owner.clear()
        assertNull(feeds.get(key))
    }

    @Test fun following_first_load_failure_is_in_its_pane_state() = runTest {
        val sources = Sources(EntityStore()).apply { followingFails = true }
        val vm = homeViewModel(sources)
        vm.selectTab(1)
        assertEquals(LoadState.Failed(ApiError.Timeout), vm.following.state.value.refresh)
        assertTrue(vm.following.state.value.tiles.isEmpty())
        assertFalse(vm.following.state.value.isEmpty)
        assertEquals(LoadState.Idle, vm.forYou.state.value.refresh)
        assertEquals(listOf(1L), vm.forYou.state.value.tiles.map { it.id })
    }
}
