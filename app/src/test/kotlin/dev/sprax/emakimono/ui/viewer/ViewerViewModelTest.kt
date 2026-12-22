package dev.sprax.emakimono.ui.viewer

import dev.sprax.emakimono.data.api.SeriesPlaceResult
import dev.sprax.emakimono.data.api.UnusedAppApi
import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.model.SeriesPlace
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.model.WorkType
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.data.store.series
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import dev.sprax.emakimono.download.JobRow
import dev.sprax.emakimono.download.JobState
import dev.sprax.emakimono.download.JobWithPages
import dev.sprax.emakimono.download.PageRow
import dev.sprax.emakimono.download.PageState
import dev.sprax.emakimono.download.Progress
import dev.sprax.emakimono.ui.common.Messages
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ViewerViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @get:Rule val folder = TemporaryFolder()

    private class GatedApi : UnusedAppApi() {
        val calls = mutableListOf<String>()
        private suspend fun call(text: String) {
            calls += text
            CompletableDeferred<Unit>().await()
        }
        override suspend fun like(workId: Long, private: Boolean) = call("like $workId ${if (private) "private" else "public"}")
        override suspend fun unlike(workId: Long) = call("unlike $workId")
        override suspend fun follow(userId: Long, private: Boolean) = call("follow $userId${if (private) " private" else ""}")
        override suspend fun unfollow(userId: Long) = call("unfollow $userId")
    }

    private fun works(ids: LongRange) = ids.map { work(it) }

    private companion object {
        fun illustrated(id: Long, title: String = "w$id") = work(id, title).copy(pages = listOf(WorkPage("s", "m", "l", "o")))
    }

    private fun result(works: List<Work>, nextUrl: String? = null) =
        WorkPageResult(works, listOf(user(10)), emptyList(), nextUrl)

    private suspend fun loadedFeed(
        store: EntityStore,
        first: List<Work>,
        nextUrl: String? = null,
        next: suspend (String) -> WorkPageResult = { error("no next page") },
    ) = Feed(store, { result(first, nextUrl) }, next).also { it.refresh() }

    private class FakeDownloads {
        data class Enqueued(val workId: Long, val artistName: String, val pages: List<Int>, val again: Boolean)

        val enqueued = mutableListOf<Enqueued>()
        var queuedCount: (List<Int>) -> Int = { it.size }
        val saved = mutableMapOf<Long, Map<Int, String>>()
        val jobs = MutableStateFlow<List<JobWithPages>>(emptyList())
        val transfers = MutableStateFlow<Map<String, Progress>>(emptyMap())

        suspend fun enqueue(work: Work, artistName: String, pages: List<Int>, again: Boolean): Int {
            enqueued += Enqueued(work.id, artistName, pages, again)
            return queuedCount(pages)
        }
    }

    private fun TestScope.viewModel(
        feed: Feed?,
        start: Long,
        store: EntityStore,
        mutations: Mutations? = null,
        downloads: FakeDownloads = FakeDownloads(),
        messages: Messages = Messages(),
        cachedFile: suspend (String) -> File? = { null },
        headSize: suspend (String) -> Long? = { null },
    ) = ViewerViewModel(
        feed,
        start,
        store,
        mutations ?: Mutations(store, GatedApi(), Messages(), backgroundScope),
        messages,
        FeedRegistry(),
        relatedFeed = { error("unused") },
        userWorksFeed = { error("unused") },
        seriesPlace = { error("unused") },
        enqueue = downloads::enqueue,
        downloadJobs = downloads.jobs,
        transfers = downloads.transfers,
        savedPages = { downloads.saved[it].orEmpty() },
        cachedFile = cachedFile,
        headSize = headSize,
    )

    private class DetailsSources(val store: EntityStore, val place: suspend (Long) -> SeriesPlaceResult) {
        val placeCalls = mutableListOf<Long>()
        var relatedCalls = 0
        var moreFromCalls = 0
        val registry = FeedRegistry()

        fun page(vararg ids: Long) = WorkPageResult(ids.map { illustrated(it) }, listOf(user(10)), emptyList(), null)

        fun viewModel(scope: TestScope, feed: Feed) = ViewerViewModel(
            feed,
            feed.state.value.ids.first(),
            store,
            Mutations(store, GatedApi(), Messages(), scope.backgroundScope),
            Messages(),
            registry,
            relatedFeed = { Feed(store, { relatedCalls++; page(20, 21) }, { error("no next page") }) },
            userWorksFeed = { Feed(store, { moreFromCalls++; page(30, 31) }, { error("no next page") }) },
            seriesPlace = { id -> placeCalls += id; place(id) },
            enqueue = { _, _, _, _ -> 0 },
            downloadJobs = MutableStateFlow(emptyList()),
            transfers = MutableStateFlow(emptyMap()),
            savedPages = { emptyMap() },
        )
    }

    private fun placeResult(part: Int, previous: Work?, next: Work?) = SeriesPlaceResult(
        SeriesPlace(series(5, "Saga", watched = false), part, previous?.id, next?.id),
        listOfNotNull(previous, next),
        listOf(user(10)),
    )

    @Test fun starts_at_the_opened_work() = runTest {
        val store = EntityStore()
        val vm = viewModel(loadedFeed(store, works(1L..5L)), start = 3, store = store)
        assertEquals(2, vm.state.value.startIndex)
        assertEquals(3L, vm.currentWorkId.value)
    }

    @Test fun works_follow_feed_order_and_store_changes() = runTest {
        val store = EntityStore()
        val mutations = Mutations(store, GatedApi(), Messages(), backgroundScope)
        val vm = viewModel(loadedFeed(store, listOf(work(3), work(1), work(2))), start = 1, store = store, mutations)
        val state = vm.state.value
        assertEquals(listOf(3L, 1L, 2L), state.works.map { it.id })
        assertEquals("u10", state.works[0].artistName)
        assertFalse(state.works[1].liked)
        mutations.toggleLike(1)
        assertTrue(vm.state.value.works[1].liked)
        assertEquals(1, vm.state.value.works[1].likeCount)
    }

    @Test fun showing_a_work_near_the_end_loads_more() = runTest {
        val store = EntityStore()
        val pending = CompletableDeferred<WorkPageResult>()
        var calls = 0
        val feed = loadedFeed(store, works(1L..10L), nextUrl = "next") { calls++; pending.await() }
        val vm = viewModel(feed, start = 1, store = store)
        vm.onWorkShown(5)
        vm.onWorkShown(6)
        assertEquals(1, calls)
        pending.complete(result(works(11L..12L)))
        assertEquals((1L..12L).toList(), vm.state.value.works.map { it.id })
        assertTrue(vm.state.value.endReached)
    }

    @Test fun showing_works_near_the_end_of_a_stalled_feed_does_not_load() = runTest {
        val store = EntityStore()
        var calls = 0
        val feed = loadedFeed(store, works(1L..10L), nextUrl = "next") { calls++; result(works(1L..2L), nextUrl = "next") }
        feed.loadMore()
        assertTrue(feed.state.value.stalled)
        calls = 0
        val vm = viewModel(feed, start = 1, store = store)
        vm.onWorkShown(8)
        vm.onWorkShown(9)
        assertEquals(0, calls)
        vm.loadMore()
        assertEquals(1, calls)
    }

    @Test fun showing_an_early_work_does_not_load() = runTest {
        val store = EntityStore()
        var calls = 0
        val feed = loadedFeed(store, works(1L..10L), nextUrl = "next") { calls++; result(emptyList()) }
        val vm = viewModel(feed, start = 1, store = store)
        vm.onWorkShown(0)
        vm.onWorkShown(4)
        assertEquals(0, calls)
    }

    @Test fun current_work_id_tracks_shown_work() = runTest {
        val store = EntityStore()
        val vm = viewModel(loadedFeed(store, works(1L..10L)), start = 2, store = store)
        vm.onWorkShown(6)
        assertEquals(7L, vm.currentWorkId.value)
        vm.onWorkShown(0)
        assertEquals(1L, vm.currentWorkId.value)
    }

    @Test fun missing_feed_shows_single_work() = runTest {
        val store = EntityStore().apply { merge(works(1L..3L), listOf(user(10))) }
        val vm = viewModel(null, start = 2, store = store)
        val state = vm.state.value
        assertEquals(listOf(2L), state.works.map { it.id })
        assertEquals(0, state.startIndex)
        assertTrue(state.endReached)
        vm.onWorkShown(0)
        assertEquals(2L, vm.currentWorkId.value)
    }

    @Test fun work_missing_from_store_is_skipped_without_shifting_start() = runTest {
        val feedStore = EntityStore()
        val feed = loadedFeed(feedStore, works(1L..5L))
        val viewStore = EntityStore().apply { merge(listOf(work(1), work(3), work(4), work(5)), listOf(user(10))) }
        val vm = viewModel(feed, start = 4, store = viewStore)
        val state = vm.state.value
        assertEquals(listOf(1L, 3L, 4L, 5L), state.works.map { it.id })
        assertEquals(4L, state.works[state.startIndex].id)
    }

    @Test fun like_privately_sends_private_restrict() = runTest {
        val store = EntityStore()
        val api = GatedApi()
        val vm = viewModel(loadedFeed(store, works(1L..2L)), 1, store, Mutations(store, api, Messages(), backgroundScope))
        vm.likePrivately(2)
        assertTrue(vm.state.value.works[1].liked)
        runCurrent()
        assertEquals(listOf("like 2 private"), api.calls)
    }

    @Test fun remove_like_unlikes() = runTest {
        val store = EntityStore()
        val api = GatedApi()
        val feed = loadedFeed(store, listOf(work(1).copy(isBookmarked = true, totalBookmarks = 1)))
        val vm = viewModel(feed, 1, store, Mutations(store, api, Messages(), backgroundScope))
        vm.removeLike(1)
        assertFalse(vm.state.value.works[0].liked)
        runCurrent()
        assertEquals(listOf("unlike 1"), api.calls)
    }

    @Test fun follow_toggle_updates_all_works_of_that_artist() = runTest {
        val store = EntityStore()
        val api = GatedApi()
        val vm = viewModel(loadedFeed(store, works(1L..2L)), 1, store, Mutations(store, api, Messages(), backgroundScope))
        vm.toggleFollow(10)
        assertEquals(listOf(true, true), vm.state.value.works.map { it.followed })
        runCurrent()
        assertEquals(listOf("follow 10"), api.calls)
        vm.toggleFollow(10)
        assertEquals(listOf(false, false), vm.state.value.works.map { it.followed })
    }

    @Test fun follow_menu_choices_go_through_mutations() = runTest {
        val store = EntityStore()
        val api = GatedApi()
        val vm = viewModel(loadedFeed(store, works(1L..2L)), 1, store, Mutations(store, api, Messages(), backgroundScope))
        vm.followPrivately(10)
        assertEquals(listOf(true, true), vm.state.value.works.map { it.followed })
        runCurrent()
        assertEquals(listOf("follow 10 private"), api.calls)
        vm.unfollow(10)
        assertEquals(listOf(false, false), vm.state.value.works.map { it.followed })
        vm.followPublicly(10)
        assertEquals(listOf(true, true), vm.state.value.works.map { it.followed })
    }

    @Test fun series_place_is_requested_with_the_details_only_for_series_works() = runTest {
        val store = EntityStore()
        val sources = DetailsSources(store) { placeResult(2, illustrated(1), illustrated(3)) }
        val feed = loadedFeed(store, listOf(illustrated(1), illustrated(2).copy(seriesId = 5, seriesTitle = "Saga")))
        val vm = sources.viewModel(this, feed)
        vm.onWorkShown(0)
        vm.onWorkShown(1)
        assertTrue(sources.placeCalls.isEmpty())
        vm.requestDetails(1)
        assertTrue(sources.placeCalls.isEmpty())
        assertNull(vm.details.value.getValue(1).state.value.series)
        vm.requestDetails(2)
        vm.requestDetails(2)
        assertEquals(listOf(2L), sources.placeCalls)
        assertEquals(2, sources.relatedCalls)
        assertEquals(2, sources.moreFromCalls)
        val place = vm.details.value.getValue(2).state.value.series
        assertEquals(2, place?.part)
        assertEquals(1L, place?.previousId)
        assertEquals(3L, place?.nextId)
        assertEquals(listOf(1L, 2L, 3L), sources.registry.get(place!!.feedKey)?.state?.value?.ids)
        assertEquals(false, store.series.value.getValue(5).watched)
    }

    @Test fun series_place_failure_leaves_more_from_and_related_intact() = runTest {
        val store = EntityStore()
        val sources = DetailsSources(store) { throw IOException("offline") }
        val vm = sources.viewModel(this, loadedFeed(store, listOf(illustrated(2).copy(seriesId = 5, seriesTitle = "Saga"))))
        vm.requestDetails(2)
        assertEquals(listOf(2L), sources.placeCalls)
        val state = vm.details.value.getValue(2).state.value
        assertNull(state.series)
        assertEquals(LoadState.Idle, state.moreFromLoad)
        assertEquals(listOf(30L, 31L), state.moreFrom.map { it.id })
        assertEquals(LoadState.Idle, state.relatedLoad)
        assertEquals(listOf(20L, 21L), state.related.map { it.id })
    }

    @Test fun first_part_has_no_previous_link() = runTest {
        val store = EntityStore()
        val sources = DetailsSources(store) { placeResult(1, previous = null, next = illustrated(3, "next part")) }
        val vm = sources.viewModel(this, loadedFeed(store, listOf(illustrated(2).copy(seriesId = 5, seriesTitle = "Saga"))))
        vm.requestDetails(2)
        val place = vm.details.value.getValue(2).state.value.series!!
        assertEquals(1, place.part)
        assertNull(place.previousId)
        assertEquals(3L, place.nextId)
        assertEquals(listOf(2L, 3L), sources.registry.get(place.feedKey)?.state?.value?.ids)
        assertEquals("next part", store.works.value.getValue(3).title)
    }

    @Test fun share_url_for_work() {
        assertEquals("https://www.pixiv.net/artworks/5", artworkUrl(5))
    }

    private fun paged(id: Long, pages: Int) =
        work(id).copy(pages = List(pages) { WorkPage("s$it", "m$it", "l$it", "o$it") })

    private suspend fun TestScope.downloadFixture(work: Work, downloads: FakeDownloads = FakeDownloads()): Pair<ViewerViewModel, Messages> {
        val store = EntityStore()
        val messages = Messages()
        val vm = viewModel(loadedFeed(store, listOf(work)), start = work.id, store = store, downloads = downloads, messages = messages)
        return vm to messages
    }

    private fun <T> TestScope.observed(flow: StateFlow<T>): StateFlow<T> = flow.also { backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { it.collect {} } }

    @Test fun download_of_a_single_page_work_enqueues_page_0() = runTest {
        val downloads = FakeDownloads()
        val (vm, messages) = downloadFixture(paged(1, 1), downloads)
        vm.download(1, null, again = false, DownloadFeedback.Message)
        assertEquals(listOf(FakeDownloads.Enqueued(1, "u10", listOf(0), again = false)), downloads.enqueued)
        assertEquals("Added to downloads", messages.events.first())
    }

    @Test fun a_download_from_the_button_shows_no_message() = runTest {
        val downloads = FakeDownloads()
        val (vm, messages) = downloadFixture(paged(1, 1), downloads)
        vm.download(1, null, again = false, DownloadFeedback.Button)
        vm.download(1, null, again = false, DownloadFeedback.Message)
        assertEquals(2, downloads.enqueued.size)
        assertEquals("Added to downloads", messages.events.first())
        assertNull(withTimeoutOrNull(1_000) { messages.events.first() })
    }

    @Test fun download_all_enqueues_every_page() = runTest {
        val downloads = FakeDownloads()
        val (vm, _) = downloadFixture(paged(1, 3), downloads)
        vm.download(1, null, again = false, DownloadFeedback.Message)
        vm.download(1, listOf(2), again = false, DownloadFeedback.Message)
        assertEquals(listOf(listOf(0, 1, 2), listOf(2)), downloads.enqueued.map { it.pages })
    }

    @Test fun download_again_passes_again() = runTest {
        val downloads = FakeDownloads()
        val (vm, _) = downloadFixture(paged(1, 2), downloads)
        vm.download(1, null, again = true, DownloadFeedback.Message)
        assertEquals(listOf(FakeDownloads.Enqueued(1, "u10", listOf(0, 1), again = true)), downloads.enqueued)
    }

    @Test fun an_already_saved_work_reports_already_saved() = runTest {
        val downloads = FakeDownloads().apply {
            queuedCount = { 0 }
            saved[1] = mapOf(0 to "content://media/1", 1 to "content://media/2")
        }
        val (vm, messages) = downloadFixture(paged(1, 2), downloads)
        val state = observed(vm.downloadState(1))
        vm.download(1, null, again = false, DownloadFeedback.Message)
        assertEquals("Already saved", messages.events.first())
        assertEquals(WorkDownload.Saved("content://media/1"), state.value)

        downloads.saved[1] = mapOf(0 to "content://media/1")
        vm.download(1, null, again = false, DownloadFeedback.Message)
        assertEquals("Already in downloads", messages.events.first())
        assertEquals(WorkDownload.None, state.value)
    }

    private fun animated(id: Long) = work(id).copy(
        type = WorkType.Ugoira,
        pages = listOf(WorkPage("s", "m", "l", "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/${id}_ugoira0.jpg")),
    )

    @Test fun downloading_an_animation_queues_one_page() = runTest {
        val downloads = FakeDownloads()
        val (vm, messages) = downloadFixture(animated(1), downloads)
        vm.download(1, null, again = false, DownloadFeedback.Message)
        assertEquals(listOf(FakeDownloads.Enqueued(1, "u10", listOf(0), again = false)), downloads.enqueued)
        assertEquals("Added to downloads", messages.events.first())
    }

    @Test fun an_animation_has_share_video_and_no_image_share_items() = runTest {
        var sizeRequests = 0
        val store = EntityStore()
        val vm = viewModel(loadedFeed(store, listOf(animated(1), paged(2, 1))), 1, store, headSize = { sizeRequests++; 1L })
        val shared = mutableListOf<ShareKind>()
        fun actionsFor(index: Int) = workActions(
            vm, vm.state.value.works[index], 0, emptyMap(),
            share = { _, _, kind -> shared += kind },
            openInBrowser = {},
            onOpenArtist = {},
            download = { _, _, _ -> },
        )

        val animation = actionsFor(0)
        assertNull(animation.onShareImage)
        assertNull(animation.onShareOriginal)
        assertNull(animation.onDownloadAll)
        animation.onShareVideo!!()
        assertEquals(listOf(ShareKind.Video), shared)
        animation.onMenuOpened()
        assertEquals(0, sizeRequests)

        val image = actionsFor(1)
        assertNull(image.onShareVideo)
        image.onShareImage!!()
        image.onShareOriginal!!()
        assertEquals(listOf(ShareKind.Video, ShareKind.Image, ShareKind.Original), shared)
        image.onMenuOpened()
        assertEquals(2, sizeRequests)
    }

    @Test fun a_saved_animation_shows_saved() = runTest {
        val downloads = FakeDownloads().apply { saved[1] = mapOf(0 to "content://media/external/video/media/1") }
        val (vm, _) = downloadFixture(animated(1), downloads)
        val state = observed(vm.downloadState(1))
        vm.refreshSaved(1)
        assertEquals(WorkDownload.Saved("content://media/external/video/media/1"), state.value)
    }

    @Test fun saved_pages_are_looked_up_when_shown_and_after_a_job_finishes_not_per_emission() = runTest {
        val store = EntityStore()
        var lookups = 0
        val downloads = FakeDownloads()
        val feed = loadedFeed(store, listOf(paged(1, 1), paged(2, 1), paged(3, 1), paged(4, 1)))
        val vm = ViewerViewModel(
            feed, 1, store, Mutations(store, GatedApi(), Messages(), backgroundScope), Messages(), FeedRegistry(),
            relatedFeed = { error("unused") },
            userWorksFeed = { error("unused") },
            seriesPlace = { error("unused") },
            enqueue = downloads::enqueue,
            downloadJobs = downloads.jobs,
            transfers = downloads.transfers,
            savedPages = { lookups++; downloads.saved[it].orEmpty() },
        )
        val state = observed(vm.downloadState(1))
        vm.onWorkShown(0)
        assertEquals(2, lookups)
        downloads.transfers.value = mapOf("o0" to Progress(1, 2))
        downloads.transfers.value = mapOf("o0" to Progress(2, 2))
        assertEquals(2, lookups)
        downloads.saved[1] = mapOf(0 to "content://media/1")
        downloads.jobs.value = listOf(doneJob(1))
        assertEquals(3, lookups)
        assertEquals(WorkDownload.Saved("content://media/1"), state.value)
    }

    private fun TestScope.sizeFixture(cached: Map<String, File> = emptyMap()): ViewerViewModel {
        val client = OkHttpClient()
        return viewModel(null, 1, EntityStore(), cachedFile = { cached[it] }, headSize = { headSize(client, it) })
    }

    @Test fun size_of_a_cached_original_needs_no_request() = runTest {
        MockWebServer().use { server ->
            server.start()
            val url = server.url("/img-original/1000_p0.png").toString()
            val file = folder.newFile().apply { writeBytes(ByteArray(412)) }
            val vm = sizeFixture(mapOf(url to file))
            assertEquals(412L, vm.sizeOf(url))
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun size_of_an_uncached_original_is_one_head_request() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().setHeader("Content-Length", "3500000").build())
            server.start()
            val url = server.url("/img-original/1000_p0.png").toString()
            assertEquals(3_500_000L, sizeFixture().sizeOf(url))
            assertEquals(1, server.requestCount)
            assertEquals("HEAD", server.takeRequest().method)
        }
    }

    @Test fun a_failed_size_request_is_null() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().code(500).build())
            server.start()
            val vm = sizeFixture()
            assertNull(vm.sizeOf(server.url("/img-original/1000_p0.png").toString()))
            val unreachable = server.url("/img-original/1000_p1.png").toString()
            server.close()
            assertNull(vm.sizeOf(unreachable))
        }
    }

    @Test fun sizes_are_requested_once_per_url() = runTest {
        var requests = 0
        val vm = viewModel(null, 1, EntityStore(), headSize = { requests++; 3_500_000L })
        vm.requestSizes(listOf("v", "o"))
        vm.requestSizes(listOf("o"))
        assertEquals(mapOf("v" to 3_500_000L, "o" to 3_500_000L), vm.sizes.value)
        assertEquals(2, requests)
    }

    private fun doneJob(workId: Long) = JobWithPages(
        JobRow(7, workId, "t", "a", "", 1, JobState.Done, null),
        listOf(PageRow(7, 0, "o0", PageState.Done, "content://media/1")),
    )
}
