package dev.sprax.emakimono.ui.series

import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.data.store.series
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import dev.sprax.emakimono.ui.common.Messages
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SeriesViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private val seriesId = 5L

    private class WatchApi : UnusedAppApi() {
        val calls = mutableListOf<String>()
        var result = CompletableDeferred<Unit>()
        override suspend fun watch(seriesId: Long) {
            calls += "watch $seriesId"
            result.await()
        }
        override suspend fun unwatch(seriesId: Long) {
            calls += "unwatch $seriesId"
            result.await()
        }
    }

    private inner class Fixture(scope: TestScope) {
        val api = WatchApi()
        val store = EntityStore()
        val messages = Messages()
        val shown = mutableListOf<String>()
        val feedCalls = mutableListOf<Long>()
        val mutations = Mutations(store, api, messages, scope.backgroundScope)

        init {
            scope.backgroundScope.launch { messages.events.collect { shown += it } }
        }

        fun seriesFeed(id: Long) = Feed(store, {
            feedCalls += id
            WorkPageResult(
                works = (3L downTo 1L).map { work(it).copy(pages = listOf(WorkPage("s", "m", "l", "o")), seriesId = seriesId) },
                users = listOf(user(10)),
                ranking = emptyList(),
                nextUrl = null,
                series = series(seriesId, "Saga", watched = false).copy(workCount = 6),
            )
        }, { error("no next page") })

        fun viewModel() = SeriesViewModel(seriesId, store, ::seriesFeed, mutations, messages, FeedRegistry())
    }

    @Test fun header_comes_from_the_series_page() = runTest {
        val f = Fixture(this)
        val vm = f.viewModel()
        assertEquals(listOf(seriesId), f.feedCalls)
        val header = vm.header.value
        assertTrue(header.known)
        assertEquals("Saga", header.title)
        assertEquals(10L, header.artistId)
        assertEquals("u10", header.artistName)
        assertEquals(6, header.partCount)
        assertEquals(false, header.watched)
        assertEquals(listOf(3L, 2L, 1L), vm.grid.value.tiles.map { it.id })
        assertEquals(listOf("Part 6", "Part 5", "Part 4"), vm.grid.value.tiles.map { it.badge })
    }

    @Test fun watch_toggles_through_mutations() = runTest {
        val f = Fixture(this)
        val vm = f.viewModel()
        vm.toggleWatch()
        assertEquals(true, vm.header.value.watched)
        runCurrent()
        assertEquals(listOf("watch $seriesId"), f.api.calls)
        f.api.result.complete(Unit)
        runCurrent()
        assertEquals(true, f.store.series.value.getValue(seriesId).watched)
    }

    @Test fun watch_failure_restores_the_button_and_reports() = runTest {
        val f = Fixture(this)
        val vm = f.viewModel()
        vm.toggleWatch()
        runCurrent()
        f.api.result.completeExceptionally(IOException())
        runCurrent()
        assertEquals(false, vm.header.value.watched)
        assertEquals(1, f.shown.size)
        assertTrue(f.shown.single().startsWith("Couldn't watch Saga"))
    }
}
