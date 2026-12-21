package dev.sprax.emakimono.ui

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.sprax.emakimono.PixivLink
import dev.sprax.emakimono.data.api.RateLimitedException
import dev.sprax.emakimono.data.api.WorkResult
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import dev.sprax.emakimono.ui.common.Messages
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class LinkOpenerTest {
    private val store = EntityStore()
    private val feeds = FeedRegistry()
    private val messages = Messages()
    private val calls = mutableListOf<Long>()
    private var failure: Exception? = null
    private var gate: CompletableDeferred<Unit>? = null
    private val loadingSeen = mutableListOf<Boolean>()

    private val opener = LinkOpener(
        { id ->
            calls += id
            loadingSeen += loadingNow()
            gate?.await()
            failure?.let { throw it }
            WorkResult(work(id), user(10))
        },
        store,
        feeds,
        messages,
    )

    @Test
    fun a_work_link_registers_a_feed_of_one_and_returns_its_viewer() = runTest {
        val destination = opener.open(PixivLink.Work(5)) as Viewer

        assertEquals(5L, destination.workId)
        assertEquals(listOf(5L), feeds.get(destination.feedKey)?.state?.value?.ids)
        assertNotNull(store.works.value[5L])
        assertNotNull(store.users.value[10L])
        assertEquals(listOf(5L), calls)
        assertEquals(destination, opener.open(PixivLink.Work(5)))
    }

    private fun loadingNow(): Boolean = opener.loading.value

    @Test
    fun loading_is_shown_while_a_work_link_loads_and_ends_with_it() = runTest(UnconfinedTestDispatcher()) {
        gate = CompletableDeferred()
        assertFalse(opener.loading.value)

        val opening = async { opener.open(PixivLink.Work(5)) }
        assertTrue(opener.loading.value)

        gate!!.complete(Unit)
        assertNotNull(opening.await())
        assertFalse(opener.loading.value)
    }

    @Test
    fun loading_ends_when_the_load_fails_or_is_cancelled() = runTest(UnconfinedTestDispatcher()) {
        failure = SocketTimeoutException()
        assertNull(opener.open(PixivLink.Work(1)))
        assertEquals(listOf(true), loadingSeen)
        assertFalse(opener.loading.value)

        failure = null
        gate = CompletableDeferred()
        val opening = launch { opener.open(PixivLink.Work(2)) }
        assertTrue(opener.loading.value)
        opening.cancel()
        assertFalse(opener.loading.value)
    }

    @Test
    fun links_that_need_no_loading_never_show_loading() = runTest {
        store.merge(listOf(work(5)), listOf(user(10)))

        opener.open(PixivLink.Work(5))
        opener.open(PixivLink.User(45))

        assertEquals(emptyList<Boolean>(), loadingSeen)
        assertFalse(opener.loading.value)
    }

    @Test
    fun clearing_the_opener_releases_the_feeds_it_registered() = runTest {
        val owner = ViewModelStore()
        val factory = viewModelFactory { initializer { opener } }
        val held = ViewModelProvider.create(owner, factory)[LinkOpener::class]
        val destination = held.open(PixivLink.Work(5)) as Viewer

        owner.clear()

        assertNull(feeds.get(destination.feedKey))
    }

    @Test
    fun a_user_link_returns_the_profile() = runTest {
        assertEquals(Profile(45), opener.open(PixivLink.User(45)))
        assertEquals(emptyList<Long>(), calls)
    }

    @Test
    fun a_work_that_cannot_be_loaded_reports_and_returns_null() = runTest(UnconfinedTestDispatcher()) {
        val shown = collectMessages()
        failure = HttpException(Response.error<Any>(404, "{}".toResponseBody()))

        assertNull(opener.open(PixivLink.Work(1)))

        assertEquals(listOf("Couldn't open the link: Pixiv no longer has this"), shown)
        assertNull(store.works.value[1L])
    }

    @Test
    fun a_rate_limited_load_reports_the_wait() = runTest(UnconfinedTestDispatcher()) {
        val shown = collectMessages()
        failure = RateLimitedException(90)

        assertNull(opener.open(PixivLink.Work(1)))

        assertEquals(listOf("Couldn't open the link: Pixiv is limiting requests, try again in 1:30"), shown)
    }

    private fun TestScope.collectMessages(): List<String> {
        val shown = mutableListOf<String>()
        backgroundScope.launch { messages.events.collect { shown += it } }
        return shown
    }
}
