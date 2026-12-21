package dev.sprax.emakimono.ui.search

import dev.sprax.emakimono.data.api.TrendingResult
import dev.sprax.emakimono.data.api.TrendingTag
import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.model.Tag
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.settings.LocalSettings
import dev.sprax.emakimono.data.settings.MemoryDataStore
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import dev.sprax.emakimono.ui.common.Messages
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private class SearchApi : UnusedAppApi() {
        val autocompleteCalls = mutableListOf<String>()
        val replies = mutableMapOf<String, CompletableDeferred<List<Tag>>>()
        var trendingCalls = 0
        var trending: suspend () -> TrendingResult = { TrendingResult(emptyList(), emptyList()) }

        override suspend fun autocomplete(word: String): List<Tag> {
            autocompleteCalls += word
            return replies[word]?.await() ?: listOf(Tag("$word-ja", "$word-en"))
        }

        override suspend fun trendingTags(): TrendingResult {
            trendingCalls++
            return trending()
        }
    }

    private class Fixture(scope: TestScope) {
        val api = SearchApi()
        val settings = LocalSettings(MemoryDataStore())
        val store = EntityStore()
        val messages = Messages()
        val shown = mutableListOf<String>().also { list ->
            scope.backgroundScope.launch { messages.events.collect { list += it } }
        }
        val viewModel = SearchViewModel(api, settings, store, messages, scope.backgroundScope)
    }

    private fun TestScope.type(viewModel: SearchViewModel, vararg texts: String) {
        texts.forEach {
            viewModel.setQuery(it)
            advanceTimeBy(50)
        }
    }

    private fun TestScope.settle() {
        advanceTimeBy(1_000)
        runCurrent()
    }

    @Test fun typing_quickly_sends_one_request_after_the_pause() = runTest {
        val f = Fixture(this)
        type(f.viewModel, "l", "la", "lan", "land")
        assertEquals(emptyList<String>(), f.api.autocompleteCalls)
        advanceTimeBy(400)
        runCurrent()
        assertEquals(listOf("land"), f.api.autocompleteCalls)
        assertEquals(listOf(Tag("land-ja", "land-en")), f.viewModel.suggestions.value)
    }

    @Test fun clearing_the_field_sends_nothing_and_empties_suggestions() = runTest {
        val f = Fixture(this)
        f.viewModel.setQuery("land")
        settle()
        assertEquals(1, f.viewModel.suggestions.value.size)
        f.viewModel.setQuery("  ")
        runCurrent()
        assertEquals(emptyList<Tag>(), f.viewModel.suggestions.value)
        f.viewModel.setQuery("")
        settle()
        assertEquals(listOf("land"), f.api.autocompleteCalls)
        assertEquals(emptyList<Tag>(), f.viewModel.suggestions.value)
    }

    @Test fun a_late_reply_for_an_old_query_is_not_shown() = runTest {
        val f = Fixture(this)
        val landReply = CompletableDeferred<List<Tag>>()
        val seaReply = CompletableDeferred<List<Tag>>()
        f.api.replies["land"] = landReply
        f.api.replies["sea"] = seaReply
        f.viewModel.setQuery("land")
        advanceTimeBy(401)
        f.viewModel.setQuery("sea")
        runCurrent()
        landReply.complete(listOf(Tag("陸", "land")))
        runCurrent()
        assertEquals(emptyList<Tag>(), f.viewModel.suggestions.value)
        advanceTimeBy(401)
        seaReply.complete(listOf(Tag("海", "sea")))
        runCurrent()
        assertEquals(listOf("land", "sea"), f.api.autocompleteCalls)
        assertEquals(listOf(Tag("海", "sea")), f.viewModel.suggestions.value)
    }

    @Test fun suggestion_failure_is_silent() = runTest {
        val f = Fixture(this)
        f.api.replies["land"] = CompletableDeferred<List<Tag>>().apply { completeExceptionally(SocketTimeoutException()) }
        f.viewModel.setQuery("land")
        settle()
        assertEquals(emptyList<Tag>(), f.viewModel.suggestions.value)
        assertEquals(listOf("land"), f.api.autocompleteCalls)
        f.viewModel.setQuery("lands")
        settle()
        assertEquals(listOf("land", "lands"), f.api.autocompleteCalls)
        assertEquals(listOf(Tag("lands-ja", "lands-en")), f.viewModel.suggestions.value)
    }

    @Test fun submit_stores_the_trimmed_word_and_ignores_blank() = runTest {
        val f = Fixture(this)
        assertEquals("landscape", f.viewModel.submit("  landscape "))
        assertEquals(null, f.viewModel.submit("   "))
        settle()
        assertEquals(listOf("landscape"), f.settings.recentSearches.first())
        assertEquals(listOf("landscape"), f.viewModel.recent.value)
        f.viewModel.removeRecent("landscape")
        settle()
        assertEquals(emptyList<String>(), f.viewModel.recent.value)
    }

    @Test fun trending_loads_once() = runTest {
        val f = Fixture(this)
        val illust = work(5).copy(pages = listOf(WorkPage("sq5", "m5", "l5", "o5")))
        f.api.trending = { TrendingResult(listOf(TrendingTag(Tag("風景", "landscape"), illust)), listOf(user(10))) }
        settle()
        assertEquals(0, f.api.trendingCalls)
        f.viewModel.load()
        f.viewModel.load()
        settle()
        f.viewModel.load()
        settle()
        assertEquals(1, f.api.trendingCalls)
        val trending = f.viewModel.trending.value
        assertEquals(listOf(TrendingTileUi(Tag("風景", "landscape"), "sq5")), trending.tiles)
        assertEquals(LoadState.Idle, trending.load)
        assertTrue(5L in f.store.works.value)
        assertTrue(10L in f.store.users.value)
    }

    @Test fun failed_trending_can_be_tried_again() = runTest {
        val f = Fixture(this)
        f.api.trending = { throw SocketTimeoutException() }
        f.viewModel.load()
        settle()
        assertTrue(f.viewModel.trending.value.load is LoadState.Failed)
        f.api.trending = { TrendingResult(emptyList(), emptyList()) }
        f.viewModel.load()
        settle()
        assertEquals(2, f.api.trendingCalls)
        assertTrue(f.viewModel.trending.value.isEmpty)
    }

    @Test fun submitting_a_recent_word_sends_no_suggestion_request() = runTest {
        val f = Fixture(this)
        assertEquals("land", f.viewModel.submit("land"))
        settle()
        assertEquals("land", f.viewModel.query.value)
        assertEquals(emptyList<String>(), f.api.autocompleteCalls)
    }

    @Test fun a_word_handed_back_from_results_sends_no_suggestion_request() = runTest {
        val f = Fixture(this)
        f.viewModel.showSubmitted("land")
        settle()
        assertEquals("land", f.viewModel.query.value)
        assertEquals(emptyList<String>(), f.api.autocompleteCalls)
        assertTrue(f.viewModel.showsStart.value)
        assertEquals(emptyList<String>(), f.viewModel.recent.value)
        f.viewModel.setQuery("lands")
        settle()
        assertEquals(listOf("lands"), f.api.autocompleteCalls)
        assertFalse(f.viewModel.showsStart.value)
    }

    @Test fun submitting_within_the_pause_cancels_the_pending_request() = runTest {
        val f = Fixture(this)
        type(f.viewModel, "lan", "land")
        f.viewModel.submit("land")
        settle()
        assertEquals(emptyList<String>(), f.api.autocompleteCalls)
    }

    @Test fun editing_after_a_submit_requests_suggestions_again() = runTest {
        val f = Fixture(this)
        f.viewModel.submit("land")
        settle()
        f.viewModel.setQuery("lands")
        settle()
        assertEquals(listOf("lands"), f.api.autocompleteCalls)
        assertEquals(listOf(Tag("lands-ja", "lands-en")), f.viewModel.suggestions.value)
    }

    @Test fun the_submitted_word_shows_the_start_content_until_it_is_edited() = runTest {
        val f = Fixture(this)
        assertTrue(f.viewModel.showsStart.value)
        f.viewModel.setQuery("lan")
        settle()
        assertFalse(f.viewModel.showsStart.value)
        f.viewModel.submit("land")
        settle()
        assertTrue(f.viewModel.showsStart.value)
        assertEquals(listOf("lan"), f.api.autocompleteCalls)
        f.viewModel.setQuery("lands")
        settle()
        assertFalse(f.viewModel.showsStart.value)
        assertEquals(listOf(Tag("lands-ja", "lands-en")), f.viewModel.suggestions.value)
    }

    @Test fun typing_the_same_word_again_asks_once() = runTest {
        val f = Fixture(this)
        f.viewModel.setQuery("land")
        settle()
        f.viewModel.setQuery("")
        settle()
        f.viewModel.setQuery("land")
        settle()
        assertEquals(listOf("land"), f.api.autocompleteCalls)
        assertEquals(listOf(Tag("land-ja", "land-en")), f.viewModel.suggestions.value)
    }

    @Test fun a_word_whose_request_failed_is_asked_again() = runTest {
        val f = Fixture(this)
        f.api.replies["land"] = CompletableDeferred<List<Tag>>().apply { completeExceptionally(SocketTimeoutException()) }
        f.viewModel.setQuery("land")
        settle()
        f.viewModel.setQuery("")
        settle()
        f.api.replies.remove("land")
        f.viewModel.setQuery("land")
        settle()
        assertEquals(listOf("land", "land"), f.api.autocompleteCalls)
        assertEquals(listOf(Tag("land-ja", "land-en")), f.viewModel.suggestions.value)
    }

    @Test fun duplicate_suggestions_are_shown_once() = runTest {
        val f = Fixture(this)
        f.api.replies["sea"] = CompletableDeferred(listOf(Tag("海", "sea"), Tag("海", "ocean"), Tag("雲海", null)))
        f.viewModel.setQuery("sea")
        settle()
        assertEquals(listOf(Tag("海", "sea"), Tag("雲海", null)), f.viewModel.suggestions.value)
    }

    @Test fun submit_strips_one_leading_hash() = runTest {
        val f = Fixture(this)
        assertEquals("landscape", f.viewModel.submit(" #landscape"))
        assertEquals("#sea", f.viewModel.submit("##sea"))
        assertEquals(null, f.viewModel.submit(" # "))
        settle()
        assertEquals(listOf("#sea", "landscape"), f.viewModel.recent.value)
    }

    @Test fun refreshing_trending_reloads_it_and_keeps_tiles_on_failure() = runTest {
        val f = Fixture(this)
        val first = work(5).copy(pages = listOf(WorkPage("sq5", "m5", "l5", "o5")))
        val second = work(6).copy(pages = listOf(WorkPage("sq6", "m6", "l6", "o6")))
        f.api.trending = { TrendingResult(listOf(TrendingTag(Tag("風景", "landscape"), first)), emptyList()) }
        f.viewModel.load()
        settle()
        f.api.trending = {
            TrendingTag(Tag("海", "sea"), second).let { TrendingResult(listOf(it, it), emptyList()) }
        }
        f.viewModel.refreshTrending()
        settle()
        assertEquals(2, f.api.trendingCalls)
        assertEquals(listOf(TrendingTileUi(Tag("海", "sea"), "sq6")), f.viewModel.trending.value.tiles)
        f.api.trending = { throw SocketTimeoutException() }
        f.viewModel.refreshTrending()
        settle()
        assertEquals(3, f.api.trendingCalls)
        val trending = f.viewModel.trending.value
        assertEquals(listOf(TrendingTileUi(Tag("海", "sea"), "sq6")), trending.tiles)
        assertTrue(trending.load is LoadState.Failed)
        assertEquals(1, f.shown.size)
    }
}
