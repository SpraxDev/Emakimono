package dev.sprax.emakimono.data.api

import dev.sprax.emakimono.data.model.Tag
import dev.sprax.emakimono.data.model.WorkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class DtosTest {
    private val json = javaClass.getResource("/fixtures/recommended.json")!!.readText()
    private fun parse(text: String = json) = PixivJson.decodeFromString<RecommendedDto>(text).toResult()

    @Test fun maps_single_page_work() {
        val work = parse().works.first { it.pages.size == 1 }
        assertEquals(WorkType.Illust, work.type)
        assertTrue(work.pages[0].originalUrl.startsWith("https://i.pximg.net/img-original/"))
        assertTrue(work.pages[0].mediumUrl.contains("540x540"))
        assertTrue(work.pages[0].squareUrl.contains("square"))
    }

    @Test fun maps_multi_page_work() {
        val work = parse().works.first { it.pages.size > 1 }
        assertEquals(2, work.pages.size)
        work.pages.forEach { page ->
            listOf(page.squareUrl, page.mediumUrl, page.largeUrl, page.originalUrl).forEach {
                assertTrue(it.startsWith("https://i.pximg.net/"))
            }
            assertTrue(page.originalUrl.startsWith("https://i.pximg.net/img-original/"))
        }
        assertEquals(work.pages.size, work.pages.map { it.originalUrl }.distinct().size)
    }

    @Test fun maps_ugoira_type() {
        val ugoira = parse().works.firstOrNull { it.type == WorkType.Ugoira }
        assumeTrue("recorded feed had no ugoira", ugoira != null)
        assertEquals(1, ugoira!!.pages.size)
    }

    @Test fun maps_series_and_metadata() {
        val text = """{"illusts":[{"id":5,"title":"t","type":"manga","image_urls":{"square_medium":"s","medium":"m","large":"l"},
            "user":{"id":9,"name":"n","account":"a","profile_image_urls":{"medium":"av"},"is_followed":true},
            "series":{"id":77,"title":"Saga"},"tags":[{"name":"風景","translated_name":"scenery"}],"is_bookmarked":true,"total_bookmarks":3}]}"""
        val result = parse(text)
        val work = result.works.single()
        assertEquals(WorkType.Manga, work.type)
        assertEquals(77L, work.seriesId)
        assertEquals("Saga", work.seriesTitle)
        assertEquals(listOf(Tag("風景", "scenery")), work.tags)
        assertTrue(work.isBookmarked)
        assertTrue(result.users.single().isFollowed)
    }

    @Test fun nulls_on_defaulted_fields_keep_the_work() {
        val text = """{"illusts":[{"id":5,"title":"t","image_urls":{"square_medium":"s","medium":"m","large":"l"},
            "user":{"id":9,"name":"n","account":"a","profile_image_urls":{"medium":"av"},"is_followed":null},
            "caption":null,"width":null}]}"""
        val result = parse(text)
        val work = result.works.single()
        assertEquals("", work.caption)
        assertEquals(0, work.width)
        assertFalse(result.users.single().isFollowed)
    }

    @Test fun tag_display_prefers_translation() {
        assertEquals("scenery", Tag("風景", "scenery").display)
        assertEquals("風景", Tag("風景", null).display)
    }

    @Test fun collects_users_once() {
        val users = parse().users
        assertEquals(users.map { it.id }.distinct(), users.map { it.id })
        val result = parse()
        assertTrue((result.works + result.ranking).all { w -> users.any { it.id == w.userId } })
    }

    @Test fun ranking_is_mapped_separately() {
        val result = parse()
        assertEquals(2, result.ranking.size)
        assertTrue(result.works.none { w -> result.ranking.any { it.id == w.id } })
    }

    @Test fun broken_item_is_skipped_not_fatal() {
        val result = parse()
        assertEquals(3, result.works.size)
        assertTrue(result.works.none { it.id == 1L })
    }

    @Test fun unknown_fields_are_ignored() {
        val result = parse(json.replaceFirst("{", """{"brand_new_field":{"a":1},"""))
        assertEquals(3, result.works.size)
    }

    @Test fun missing_next_url_is_null() {
        assertNull(parse("""{"illusts":[]}""").nextUrl)
        assertTrue(parse().nextUrl!!.contains("viewed%5B0%5D=1"))
    }

    @Test fun a_malformed_preview_work_is_skipped_without_losing_the_user() {
        val work = """{"id":5,"title":"t","image_urls":{"square_medium":"s","medium":"m","large":"l"},
            "user":{"id":9,"name":"n","account":"a","profile_image_urls":{"medium":"av"}}}"""
        val text = """{"user_previews":[{"user":{"id":9,"name":"n","account":"a","profile_image_urls":{"medium":"av"},"is_followed":true},
            "illusts":[$work,{"id":6,"title":"broken"}]}]}"""
        val result = PixivJson.decodeFromString<UserPreviewsDto>(text).toResult()
        assertEquals(listOf(9L), result.users.map { it.id })
        assertTrue(result.users.single().isFollowed)
        assertEquals(mapOf(9L to listOf(5L)), result.previews)
        assertEquals(listOf(5L), result.works.map { it.id })
    }
}
