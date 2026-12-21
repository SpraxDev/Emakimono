package dev.sprax.emakimono.data.api

import dev.sprax.emakimono.data.model.RankingMode
import dev.sprax.emakimono.data.model.SearchSort
import dev.sprax.emakimono.data.model.SearchTarget
import dev.sprax.emakimono.data.model.Tag
import dev.sprax.emakimono.data.model.UserWorkType
import dev.sprax.emakimono.data.model.WorkType
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Assert.assertTrue
import org.junit.Test

class AppApiTest {
    private val server = MockWebServer()
    private lateinit var api: AppApi

    @Before fun setUp() {
        server.start()
        api = appApi(OkHttpClient(), server.url("/").toString())
    }

    private fun enqueueFixture(name: String) = server.enqueue(
        MockResponse.Builder().body(javaClass.getResource("/fixtures/$name.json")!!.readText()).build(),
    )

    private fun enqueueEmptyObject(times: Int = 1) =
        repeat(times) { server.enqueue(MockResponse.Builder().body("{}").build()) }

    @After fun tearDown() = server.close()

    @Test fun recommended_query() {
        enqueueFixture("recommended")
        val result = runBlocking { api.recommended() }
        val req = server.takeRequest()
        assertEquals("/v1/illust/recommended?filter=for_android&include_ranking_illusts=true", req.target)
        assertEquals(3, result.works.size)
    }

    @Test fun next_requests_url_verbatim() {
        enqueueFixture("recommended")
        val path = "/v1/illust/recommended?filter=for_android&include_ranking_illusts=false&viewed%5B0%5D=1&offset=30"
        runBlocking { api.next(server.url(path).toString()) }
        assertEquals(path, server.takeRequest().target)
    }

    private fun formBody(request: mockwebserver3.RecordedRequest) =
        request.body!!.utf8().split("&").associate { it.substringBefore("=") to it.substringAfter("=") }

    @Test fun like_posts_form_with_restrict() {
        enqueueEmptyObject(2)
        runBlocking { api.like(5, private = false) }
        runBlocking { api.like(5, private = true) }
        val public = server.takeRequest()
        assertEquals("POST", public.method)
        assertEquals("/v2/illust/bookmark/add", public.target)
        assertEquals(mapOf("illust_id" to "5", "restrict" to "public"), formBody(public))
        assertEquals(mapOf("illust_id" to "5", "restrict" to "private"), formBody(server.takeRequest()))
    }

    @Test fun unlike_posts_form() {
        enqueueEmptyObject()
        runBlocking { api.unlike(5) }
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1/illust/bookmark/delete", req.target)
        assertEquals(mapOf("illust_id" to "5"), formBody(req))
    }

    @Test fun follow_posts_public_restrict() {
        enqueueEmptyObject()
        runBlocking { api.follow(7, private = false) }
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1/user/follow/add", req.target)
        assertEquals(mapOf("user_id" to "7", "restrict" to "public"), formBody(req))
    }

    @Test fun private_follow_posts_private_restrict() {
        enqueueEmptyObject()
        runBlocking { api.follow(7, private = true) }
        assertEquals(mapOf("user_id" to "7", "restrict" to "private"), formBody(server.takeRequest()))
    }

    @Test fun unfollow_posts_form() {
        enqueueEmptyObject()
        runBlocking { api.unfollow(7) }
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1/user/follow/delete", req.target)
        assertEquals(mapOf("user_id" to "7"), formBody(req))
    }

    @Test fun mutation_accepts_empty_object_body() {
        enqueueEmptyObject()
        runBlocking { api.unlike(5) }
        assertEquals(1, server.requestCount)
    }

    @Test fun related_requests_filter_and_id() {
        enqueueFixture("related")
        val result = runBlocking { api.related(5) }
        assertEquals("/v2/illust/related?filter=for_android&illust_id=5", server.takeRequest().target)
        assertEquals(3, result.works.size)
        assertEquals(3, result.users.size)
        assertTrue(result.nextUrl!!.contains("seed_illust_ids"))
    }

    @Test fun user_works_requests_illust_type() {
        enqueueFixture("related")
        runBlocking { api.userWorks(7, UserWorkType.Illust) }
        assertEquals("/v1/user/illusts?filter=for_android&user_id=7&type=illust", server.takeRequest().target)
    }

    @Test fun user_works_requests_manga_type() {
        enqueueFixture("related")
        runBlocking { api.userWorks(7, UserWorkType.Manga) }
        assertEquals("/v1/user/illusts?filter=for_android&user_id=7&type=manga", server.takeRequest().target)
    }

    @Test fun following_requests_all() {
        enqueueFixture("related")
        val result = runBlocking { api.following() }
        assertEquals("/v2/illust/follow?restrict=all", server.takeRequest().target)
        assertEquals(3, result.works.size)
    }

    @Test fun ranking_sends_mode() {
        enqueueFixture("related")
        enqueueFixture("related")
        enqueueFixture("related")
        runBlocking {
            api.ranking(RankingMode.Daily)
            api.ranking(RankingMode.Weekly)
            api.ranking(RankingMode.Monthly)
        }
        assertEquals("/v1/illust/ranking?filter=for_android&mode=day", server.takeRequest().target)
        assertEquals("/v1/illust/ranking?filter=for_android&mode=week", server.takeRequest().target)
        assertEquals("/v1/illust/ranking?filter=for_android&mode=month", server.takeRequest().target)
    }

    @Test fun bookmarks_public_sends_restrict_public() {
        enqueueFixture("related")
        runBlocking { api.bookmarks(7, private = false) }
        assertEquals("/v1/user/bookmarks/illust?filter=for_android&user_id=7&restrict=public", server.takeRequest().target)
    }

    @Test fun bookmarks_private_sends_restrict_private() {
        enqueueFixture("related")
        runBlocking { api.bookmarks(7, private = true) }
        assertEquals("/v1/user/bookmarks/illust?filter=for_android&user_id=7&restrict=private", server.takeRequest().target)
    }

    @Test fun search_works_sends_sort_and_target() {
        enqueueFixture("related")
        enqueueFixture("related")
        runBlocking {
            api.searchWorks("sea", SearchSort.Popular, SearchTarget.ExactTag)
            api.searchWorks("sea", SearchSort.Oldest, SearchTarget.TitleAndCaption)
        }
        val base = "/v1/search/illust?filter=for_android&include_translated_tag_results=true" +
            "&merge_plain_keyword_results=true&word=sea"
        assertEquals("$base&sort=popular_desc&search_target=exact_match_for_tags", server.takeRequest().target)
        assertEquals("$base&sort=date_asc&search_target=title_and_caption", server.takeRequest().target)
    }

    @Test fun search_works_sends_partial_tag_target_and_newest_sort() {
        enqueueFixture("related")
        runBlocking { api.searchWorks("sea", SearchSort.Newest, SearchTarget.PartialTag) }
        assertTrue(server.takeRequest().target.endsWith("&sort=date_desc&search_target=partial_match_for_tags"))
    }

    @Test fun series_works_carries_series_with_watched() {
        enqueueFixture("series")
        val result = runBlocking { api.seriesWorks(353775) }
        assertEquals("/v1/illust/series?filter=for_android&illust_series_id=353775", server.takeRequest().target)
        val series = result.series!!
        assertEquals(12476425L, series.id)
        assertEquals("Title 7", series.title)
        assertEquals(6, series.workCount)
        assertEquals(4011L, series.userId)
        assertTrue(series.coverUrl.contains("illust-series-cover-original"))
        assertEquals(false, series.watched)
        assertEquals(listOf(178684869L, 169634184L, 161974469L), result.works.map { it.id })
        assertEquals(listOf(4011L), result.users.map { it.id })
    }

    @Test fun plain_work_pages_have_no_series() {
        enqueueFixture("related")
        assertNull(runBlocking { api.related(5) }.series)
    }

    @Test fun user_previews_map_each_user_to_their_work_ids() {
        enqueueFixture("user_previews")
        val result = runBlocking { api.recommendedUsers() }
        assertEquals("/v1/user/recommended?filter=for_android", server.takeRequest().target)
        assertEquals(listOf(60471827L, 71699946L), result.users.map { it.id })
        assertEquals(
            mapOf(
                60471827L to listOf(163794574L, 161040186L, 153613410L),
                71699946L to listOf(136012708L, 133097929L, 130635525L),
            ),
            result.previews,
        )
        assertEquals(result.previews.values.flatten().toSet(), result.works.map { it.id }.toSet())
        assertTrue(result.works.all { w -> result.users.any { it.id == w.userId } })
        assertTrue(result.nextUrl!!.contains("offset=30"))
    }

    @Test fun search_users_sends_word() {
        enqueueFixture("user_previews")
        runBlocking { api.searchUsers("sea") }
        assertEquals("/v1/search/user?filter=for_android&word=sea", server.takeRequest().target)
    }

    @Test fun followed_users_sends_restrict() {
        enqueueFixture("user_previews")
        enqueueFixture("user_previews")
        runBlocking {
            api.followedUsers(7, private = false)
            api.followedUsers(7, private = true)
        }
        assertEquals("/v1/user/following?filter=for_android&user_id=7&restrict=public", server.takeRequest().target)
        assertEquals("/v1/user/following?filter=for_android&user_id=7&restrict=private", server.takeRequest().target)
    }

    @Test fun follow_list_all_is_never_sent() {
        enqueueFixture("user_previews")
        enqueueFixture("user_previews")
        runBlocking {
            api.followedUsers(7, private = false)
            api.followedUsers(7, private = true)
        }
        repeat(2) { assertFalse(server.takeRequest().target.contains("restrict=all")) }
    }

    @Test fun next_users_requests_url_verbatim() {
        enqueueFixture("user_previews")
        val path = "/v1/user/recommended?filter=for_android&offset=30"
        val result = runBlocking { api.nextUsers(server.url(path).toString()) }
        assertEquals(path, server.takeRequest().target)
        assertEquals(2, result.users.size)
    }

    @Test fun user_detail_maps_profile_counts() {
        enqueueFixture("user_detail")
        val result = runBlocking { api.userDetail(11) }
        assertEquals("/v1/user/detail?filter=for_android&user_id=11", server.takeRequest().target)
        assertEquals(4011L, result.user.id)
        assertTrue(result.user.isFollowed)
        val profile = result.profile
        assertEquals(1828, profile.illustCount)
        assertEquals(775, profile.mangaCount)
        assertEquals(2, profile.seriesCount)
    }

    @Test fun user_series_has_null_watched() {
        enqueueFixture("user_series")
        val result = runBlocking { api.userSeries(11) }
        assertEquals("/v1/user/illust-series?filter=for_android&user_id=11", server.takeRequest().target)
        assertEquals(listOf(12476425L, 12375555L), result.series.map { it.id })
        assertTrue(result.series.all { it.watched == null })
        assertEquals(listOf(6, 5), result.series.map { it.workCount })
        assertEquals(listOf(4011L), result.users.map { it.id })
        assertNull(result.nextUrl)
    }

    @Test fun series_place_has_part_and_neighbours() {
        enqueueFixture("series_context")
        val result = runBlocking { api.seriesPlace(169634184) }
        assertEquals("/v1/illust-series/illust?filter=for_android&illust_id=169634184", server.takeRequest().target)
        assertEquals(4, result.place.part)
        assertEquals(156684156L, result.place.previousId)
        assertEquals(169634184L, result.place.nextId)
        assertEquals(12476425L, result.place.series.id)
        assertEquals(false, result.place.series.watched)
        assertEquals(listOf(156684156L, 169634184L), result.works.map { it.id })
        assertTrue(result.users.any { it.id == 4011L })
    }

    @Test fun work_detail_maps_one_work() {
        enqueueFixture("work-detail")
        val result = runBlocking { api.work(1000) }
        assertEquals("/v1/illust/detail?filter=for_android&illust_id=1000", server.takeRequest().target)
        assertEquals(1000L, result.work.id)
        assertEquals("Detail work", result.work.title)
        assertEquals(WorkType.Manga, result.work.type)
        assertEquals(2000L, result.work.userId)
        assertEquals(
            listOf(
                "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/1000_p0.png",
                "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/1000_p1.png",
            ),
            result.work.pages.map { it.originalUrl },
        )
        assertTrue(result.work.isBookmarked)
        assertEquals(2000L, result.user.id)
        assertEquals("Artist D", result.user.name)
        assertTrue(result.user.isFollowed)
    }

    @Test fun series_place_at_first_part_has_no_previous() {
        enqueueFixture("series_context_first")
        val place = runBlocking { api.seriesPlace(5) }.place
        assertEquals(1, place.part)
        assertNull(place.previousId)
        assertEquals(169634184L, place.nextId)
    }

    @Test fun watch_posts_series_id() {
        enqueueEmptyObject(2)
        runBlocking {
            api.watch(9)
            api.unwatch(9)
        }
        val add = server.takeRequest()
        assertEquals("POST", add.method)
        assertEquals("/v1/watchlist/manga/add", add.target)
        assertEquals(mapOf("series_id" to "9"), formBody(add))
        val delete = server.takeRequest()
        assertEquals("POST", delete.method)
        assertEquals("/v1/watchlist/manga/delete", delete.target)
        assertEquals(mapOf("series_id" to "9"), formBody(delete))
    }

    @Test fun trending_tags_pair_each_tag_with_its_work() {
        enqueueFixture("trending_tags")
        val result = runBlocking { api.trendingTags() }
        assertEquals("/v1/trending-tags/illust?filter=for_android", server.takeRequest().target)
        assertEquals(listOf(Tag("tag85", null), Tag("tag89", "translation 90")), result.tags.map { it.tag })
        assertEquals(listOf(183176195L, 182993250L), result.tags.map { it.work.id })
        assertTrue(result.tags.all { t -> result.users.any { it.id == t.work.userId } })
    }

    @Test fun autocomplete_keeps_null_translation() {
        enqueueFixture("autocomplete")
        val tags = runBlocking { api.autocomplete("land") }
        assertEquals("/v2/search/autocomplete?merge_plain_keyword_results=true&word=land", server.takeRequest().target)
        assertEquals(Tag("tag96", "translation 97"), tags[0])
        assertEquals(Tag("tag98", null), tags[1])
        assertEquals(3, tags.size)
    }
}
