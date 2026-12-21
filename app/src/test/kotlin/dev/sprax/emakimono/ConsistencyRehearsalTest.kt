package dev.sprax.emakimono

import dev.sprax.emakimono.data.api.ProfileResult
import dev.sprax.emakimono.data.api.SeriesListResult
import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.api.UserPageResult
import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.RecommendedFeed
import dev.sprax.emakimono.data.feed.UserFeed
import dev.sprax.emakimono.data.model.RankingMode
import dev.sprax.emakimono.data.model.UserProfile
import dev.sprax.emakimono.data.model.UserWorkType
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.settings.LocalSettings
import dev.sprax.emakimono.data.settings.MemoryDataStore
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.data.store.series
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import dev.sprax.emakimono.ui.common.Messages
import dev.sprax.emakimono.ui.home.ARTISTS_TAB
import dev.sprax.emakimono.ui.home.HomeViewModel
import dev.sprax.emakimono.ui.profile.ProfileViewModel
import dev.sprax.emakimono.ui.profile.SERIES_TAB
import dev.sprax.emakimono.ui.series.SeriesViewModel
import dev.sprax.emakimono.ui.viewer.ViewerViewModel
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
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
class ConsistencyRehearsalTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private val artist = user(ARTIST).copy(name = "Invented Artist")
    private val shared = work(WORK, "Invented Title").copy(
        userId = ARTIST,
        pages = listOf(WorkPage("s", "m", "l", "o")),
        seriesId = SERIES,
        seriesTitle = "Invented Series",
    )
    private val other = work(OTHER_WORK).copy(userId = ARTIST, pages = listOf(WorkPage("s2", "m2", "l2", "o2")))
    private val seriesOfArtist = series(SERIES, "Invented Series").copy(userId = ARTIST, watched = false)

    private inner class FakeApi : UnusedAppApi() {
        val calls = mutableListOf<Pair<String, CompletableDeferred<Unit>>>()

        private suspend fun record(text: String) = CompletableDeferred<Unit>().also { calls += text to it }.await()

        override suspend fun recommended() = WorkPageResult(listOf(shared, other), listOf(artist), listOf(shared), null)
        override suspend fun recommendedUsers() = UserPageResult(listOf(artist), listOf(shared), mapOf(ARTIST to listOf(WORK)), null)
        override suspend fun userWorks(userId: Long, type: UserWorkType) =
            WorkPageResult(if (type == UserWorkType.Illust) listOf(shared) else emptyList(), listOf(artist), emptyList(), null)
        override suspend fun userDetail(userId: Long) = ProfileResult(artist, UserProfile(1, 0, 1))
        override suspend fun userSeries(userId: Long) = SeriesListResult(listOf(seriesOfArtist), listOf(artist), null)
        override suspend fun seriesWorks(seriesId: Long) =
            WorkPageResult(listOf(shared), listOf(artist), emptyList(), null, seriesOfArtist)

        override suspend fun like(workId: Long, private: Boolean) = record("like $workId")
        override suspend fun unlike(workId: Long) = record("unlike $workId")
        override suspend fun follow(userId: Long, private: Boolean) = record("follow $userId")
        override suspend fun unfollow(userId: Long) = record("unfollow $userId")
        override suspend fun watch(seriesId: Long) = record("watch $seriesId")
        override suspend fun unwatch(seriesId: Long) = record("unwatch $seriesId")
    }

    private inner class Surfaces(scope: TestScope) {
        val store = EntityStore()
        val api = FakeApi()
        val messages = Messages()
        val shown = mutableListOf<String>()
        val feeds = FeedRegistry()
        val mutations = Mutations(store, api, messages, scope.backgroundScope)

        val home = HomeViewModel(
            RecommendedFeed(store, api::recommended, api::next),
            Feed(store, api::following, api::next),
            { mode: RankingMode -> Feed(store, { api.ranking(mode) }, api::next) },
            UserFeed(store, api::recommendedUsers, api::nextUsers),
            store, mutations, messages, feeds, LocalSettings(MemoryDataStore()), MutableStateFlow(true),
        )
        val profile = ProfileViewModel(
            ARTIST, store, api,
            { id, type -> Feed(store, { api.userWorks(id, type) }, api::next) },
            { id, private -> Feed(store, { api.bookmarks(id, private) }, api::next) },
            mutations, messages, feeds,
        )
        val series = SeriesViewModel(SERIES, store, { id -> Feed(store, { api.seriesWorks(id) }, api::next) }, mutations, messages, feeds)
        val viewer: ViewerViewModel

        init {
            scope.backgroundScope.launch { messages.events.collect { shown += it } }
            home.selectTab(ARTISTS_TAB)
            profile.selectTab(SERIES_TAB)
            scope.runCurrent()
            viewer = ViewerViewModel(
                feeds.get(home.forYou.feedKey), WORK, store, mutations, messages, feeds,
                { error("no related works") }, { error("no works of the artist") }, { error("no series place") },
                { _, _, _, _ -> 0 }, MutableStateFlow(emptyList()), MutableStateFlow(emptyMap()), { emptyMap() },
            )
        }

        fun liked(): Map<String, Boolean?> = mapOf(
            "For you" to home.forYou.state.value.tiles.find { it.id == WORK }?.liked,
            "ranking row" to home.ranking.value.find { it.id == WORK }?.liked,
            "artist previews" to home.artists.state.value.rows.single().previews.find { it.id == WORK }?.liked,
            "profile grid" to profile.illustrations.state.value.tiles.find { it.id == WORK }?.liked,
            "series" to series.grid.value.tiles.find { it.id == WORK }?.liked,
            "viewer" to viewer.state.value.works.find { it.id == WORK }?.liked,
        )

        fun followed(): Map<String, Boolean?> = mapOf(
            "artist list" to home.artists.state.value.rows.single().followed,
            "profile header" to profile.header.value.followed,
            "viewer work" to viewer.state.value.works.find { it.id == WORK }?.followed,
        )

        fun watched(): Map<String, Boolean?> = mapOf(
            "series page" to series.header.value.watched,
            "profile strip" to profile.series.value.rows.single().watched,
        )
    }

    private fun everywhere(surfaces: Map<String, Boolean?>, value: Boolean) = surfaces.mapValues { value }

    @Test fun like_made_on_one_surface_shows_on_all_five() = runTest {
        val s = Surfaces(this)
        assertEquals(everywhere(s.liked(), false), s.liked())

        s.profile.toggleLike(WORK)
        assertEquals(everywhere(s.liked(), true), s.liked())

        runCurrent()
        assertEquals(listOf("like $WORK"), s.api.calls.map { it.first })
        s.api.calls.single().second.complete(Unit)
        runCurrent()
        assertEquals(everywhere(s.liked(), true), s.liked())
        assertEquals(emptyList<String>(), s.shown)
    }

    @Test fun follow_made_in_the_artist_list_shows_in_profile_header_and_viewer_work() = runTest {
        val s = Surfaces(this)
        assertEquals(everywhere(s.followed(), false), s.followed())

        s.home.artists.toggleFollow(ARTIST)
        assertEquals(everywhere(s.followed(), true), s.followed())

        runCurrent()
        s.api.calls.single().second.complete(Unit)
        runCurrent()
        assertEquals(listOf("follow $ARTIST"), s.api.calls.map { it.first })
        assertEquals(everywhere(s.followed(), true), s.followed())
    }

    @Test fun watch_made_on_the_series_page_shows_in_the_profile_strip() = runTest {
        val s = Surfaces(this)
        assertEquals(everywhere(s.watched(), false), s.watched())

        s.series.toggleWatch()
        assertEquals(everywhere(s.watched(), true), s.watched())

        runCurrent()
        s.api.calls.single().second.complete(Unit)
        runCurrent()
        assertEquals(listOf("watch $SERIES"), s.api.calls.map { it.first })
        assertEquals(everywhere(s.watched(), true), s.watched())
    }

    @Test fun failed_like_returns_on_all_five() = runTest {
        val s = Surfaces(this)

        s.home.toggleLike(WORK)
        assertEquals(everywhere(s.liked(), true), s.liked())

        runCurrent()
        s.api.calls.single().second.completeExceptionally(IOException())
        runCurrent()
        assertEquals(everywhere(s.liked(), false), s.liked())
        assertEquals(listOf("Couldn't like Invented Title: No connection"), s.shown)
    }

    private companion object {
        const val WORK = 1L
        const val OTHER_WORK = 2L
        const val ARTIST = 20L
        const val SERIES = 30L
    }
}
