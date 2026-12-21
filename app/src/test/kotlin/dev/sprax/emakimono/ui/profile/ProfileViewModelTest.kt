package dev.sprax.emakimono.ui.profile

import dev.sprax.emakimono.data.api.ApiError
import dev.sprax.emakimono.data.api.ProfileResult
import dev.sprax.emakimono.data.api.SeriesListResult
import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.model.UserProfile
import dev.sprax.emakimono.data.model.UserWorkType
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.data.store.series
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import dev.sprax.emakimono.ui.common.Messages
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private val artistId = 7L

    private class ProfileApi : UnusedAppApi() {
        var detailCalls = 0
        var detail: suspend () -> ProfileResult = { CompletableDeferred<ProfileResult>().await() }
        val follows = mutableListOf<Long>()
        val privateFollows = mutableListOf<Long>()

        override suspend fun userDetail(userId: Long): ProfileResult {
            detailCalls++
            return detail()
        }

        override suspend fun follow(userId: Long, private: Boolean) {
            follows += userId
            if (private) privateFollows += userId
            CompletableDeferred<Unit>().await()
        }

        var seriesCalls = 0
        override suspend fun userSeries(userId: Long): SeriesListResult {
            seriesCalls++
            return SeriesListResult(
                listOf(series(41, "Saga", watched = null), series(42, "Tale", watched = null).copy(workCount = 1)),
                listOf(user(userId)),
                "next-series",
            )
        }

        val nextSeriesCalls = mutableListOf<String>()
        var nextSeriesFails = false
        override suspend fun nextSeries(url: String): SeriesListResult {
            nextSeriesCalls += url
            if (nextSeriesFails) throw java.io.IOException("offline")
            return SeriesListResult(listOf(series(43, "Epic", watched = null)), emptyList(), null)
        }

        override suspend fun watch(seriesId: Long) = CompletableDeferred<Unit>().await()
        override suspend fun unwatch(seriesId: Long) = CompletableDeferred<Unit>().await()
    }

    private inner class Fixture(scope: TestScope) {
        val api = ProfileApi()
        val store = EntityStore()
        val mutations = Mutations(store, api, Messages(), scope.backgroundScope)
        val workCalls = mutableListOf<Pair<Long, UserWorkType>>()
        val bookmarkCalls = mutableListOf<Pair<Long, Boolean>>()

        fun userWorksFeed(userId: Long, type: UserWorkType) = Feed(store, {
            workCalls += userId to type
            page(if (type == UserWorkType.Illust) 1 else 2)
        }, { error("no next page") })

        fun bookmarksFeed(userId: Long, private: Boolean) = Feed(store, {
            bookmarkCalls += userId to private
            page(3)
        }, { error("no next page") })

        fun viewModel() = ProfileViewModel(
            artistId,
            store,
            api,
            ::userWorksFeed,
            ::bookmarksFeed,
            mutations,
            Messages(),
            FeedRegistry(),
        )
    }

    private fun page(workId: Long) = WorkPageResult(
        listOf(work(workId).copy(pages = listOf(WorkPage("s", "m", "l", "o")))),
        emptyList(),
        emptyList(),
        null,
    )

    private fun profileResult(illusts: Int = 1828, manga: Int = 0) =
        ProfileResult(user(artistId), UserProfile(illusts, manga, 2))

    @Test fun header_shows_the_stored_user_before_detail_arrives() = runTest {
        val f = Fixture(this)
        f.store.merge(emptyList(), listOf(user(artistId).copy(isFollowed = true)))
        val header = f.viewModel().header.value
        assertEquals("u7", header.name)
        assertEquals("a7", header.account)
        assertTrue(header.known)
        assertTrue(header.followed)
        assertEquals(LoadState.Loading, header.load)
        assertEquals(listOf("Illustrations", "Manga", "Series", "Likes"), header.tabLabels)
    }

    @Test fun detail_failure_keeps_tabs_usable_and_can_be_retried() = runTest {
        val f = Fixture(this)
        f.api.detail = { throw SocketTimeoutException() }
        val vm = f.viewModel()
        assertEquals(LoadState.Failed(ApiError.Timeout), vm.header.value.load)
        assertFalse(vm.header.value.known)
        assertEquals(listOf(1L), vm.illustrations.state.value.tiles.map { it.id })
        vm.selectTab(MANGA_TAB)
        assertEquals(listOf(2L), vm.manga.state.value.tiles.map { it.id })

        f.api.detail = { profileResult() }
        vm.retryHeader()
        assertEquals(2, f.api.detailCalls)
        assertEquals(LoadState.Idle, vm.header.value.load)
        assertEquals("u7", vm.header.value.name)
        assertEquals(MANGA_TAB, vm.selectedTab.value)
    }

    @Test fun refreshing_a_tab_retries_only_a_failed_header() = runTest {
        val f = Fixture(this)
        f.api.detail = { throw SocketTimeoutException() }
        val vm = f.viewModel()
        f.api.detail = { profileResult() }
        vm.refresh(ILLUSTRATIONS_TAB)
        assertEquals(2, f.api.detailCalls)
        assertEquals(2, f.workCalls.size)
        assertEquals(LoadState.Idle, vm.header.value.load)
        vm.refresh(ILLUSTRATIONS_TAB)
        assertEquals(2, f.api.detailCalls)
        assertEquals(3, f.workCalls.size)
    }

    @Test fun only_the_first_tab_loads_at_start() = runTest {
        val f = Fixture(this)
        val vm = f.viewModel()
        runCurrent()
        assertEquals(ILLUSTRATIONS_TAB, vm.selectedTab.value)
        assertEquals(listOf(artistId to UserWorkType.Illust), f.workCalls)
        assertTrue(f.bookmarkCalls.isEmpty())
        assertEquals(1, f.api.detailCalls)
    }

    @Test fun manga_and_likes_load_when_first_selected() = runTest {
        val f = Fixture(this)
        val vm = f.viewModel()
        vm.selectTab(MANGA_TAB)
        assertEquals(listOf(artistId to UserWorkType.Illust, artistId to UserWorkType.Manga), f.workCalls)
        assertTrue(f.bookmarkCalls.isEmpty())
        vm.selectTab(LIKES_TAB)
        assertEquals(listOf(artistId to false), f.bookmarkCalls)
        assertEquals(listOf(3L), vm.likes.state.value.tiles.map { it.id })
        vm.selectTab(ILLUSTRATIONS_TAB)
        vm.selectTab(MANGA_TAB)
        vm.selectTab(LIKES_TAB)
        assertEquals(2, f.workCalls.size)
        assertEquals(1, f.bookmarkCalls.size)
        assertEquals(LIKES_TAB, vm.selectedTab.value)
    }

    @Test fun follow_toggles_through_mutations_and_shows_in_header() = runTest {
        val f = Fixture(this)
        f.store.merge(emptyList(), listOf(user(artistId)))
        val vm = f.viewModel()
        assertFalse(vm.header.value.followed)
        vm.toggleFollow()
        runCurrent()
        assertTrue(vm.header.value.followed)
        assertEquals(listOf(artistId), f.api.follows)
    }

    @Test fun follow_privately_from_the_menu_sends_private_and_shows_in_header() = runTest {
        val f = Fixture(this)
        f.store.merge(emptyList(), listOf(user(artistId)))
        val vm = f.viewModel()
        vm.followPrivately()
        runCurrent()
        assertTrue(vm.header.value.followed)
        assertEquals(listOf(artistId), f.api.privateFollows)
    }

    @Test fun counts_appear_in_tab_labels() = runTest {
        val f = Fixture(this)
        val gate = CompletableDeferred<ProfileResult>()
        f.api.detail = { gate.await() }
        val vm = f.viewModel()
        assertEquals(listOf("Illustrations", "Manga", "Series", "Likes"), vm.header.value.tabLabels)
        gate.complete(profileResult(illusts = 1828, manga = 0))
        runCurrent()
        assertEquals(listOf("Illustrations 1,828", "Manga 0", "Series 2", "Likes"), vm.header.value.tabLabels)
        assertEquals("u7", f.store.users.value.getValue(artistId).name)
    }

    @Test fun more_series_load_page_by_page_until_there_is_no_next_page() = runTest {
        val f = Fixture(this)
        val vm = f.viewModel()
        vm.loadMoreSeries()
        runCurrent()
        assertEquals(emptyList<String>(), f.api.nextSeriesCalls)

        vm.selectTab(SERIES_TAB)
        runCurrent()
        f.api.nextSeriesFails = true
        vm.loadMoreSeries()
        runCurrent()
        assertTrue(vm.series.value.append is LoadState.Failed)
        assertEquals(listOf(41L, 42L), vm.series.value.rows.map { it.id })

        f.api.nextSeriesFails = false
        vm.loadMoreSeries()
        runCurrent()
        assertEquals(listOf(41L, 42L, 43L), vm.series.value.rows.map { it.id })
        assertEquals(LoadState.Idle, vm.series.value.append)

        vm.loadMoreSeries()
        runCurrent()
        assertEquals(listOf("next-series", "next-series"), f.api.nextSeriesCalls)

        vm.refresh(SERIES_TAB)
        runCurrent()
        assertEquals(listOf(41L, 42L), vm.series.value.rows.map { it.id })
    }

    @Test fun series_tab_loads_when_first_selected() = runTest {
        val f = Fixture(this)
        val vm = f.viewModel()
        vm.selectTab(MANGA_TAB)
        vm.selectTab(LIKES_TAB)
        assertEquals(0, f.api.seriesCalls)
        assertTrue(vm.series.value.rows.isEmpty())
        vm.selectTab(SERIES_TAB)
        assertEquals(1, f.api.seriesCalls)
        assertEquals(
            listOf(SeriesRowUi(41, "Saga", "", 3, null), SeriesRowUi(42, "Tale", "", 1, null)),
            vm.series.value.rows,
        )
        assertEquals(LoadState.Idle, vm.series.value.load)
        vm.selectTab(ILLUSTRATIONS_TAB)
        vm.selectTab(SERIES_TAB)
        assertEquals(1, f.api.seriesCalls)
        vm.refresh(SERIES_TAB)
        assertEquals(2, f.api.seriesCalls)
    }

    @Test fun watch_made_elsewhere_shows_in_the_strip() = runTest {
        val f = Fixture(this)
        f.store.mergeSeries(listOf(series(42, "Tale", watched = true)))
        val vm = f.viewModel()
        vm.selectTab(SERIES_TAB)
        assertEquals(listOf(null, true), vm.series.value.rows.map { it.watched })
        f.mutations.setWatched(41, true)
        assertEquals(listOf(true, true), vm.series.value.rows.map { it.watched })
        vm.toggleWatch(42)
        assertEquals(listOf(true, false), vm.series.value.rows.map { it.watched })
    }
}
