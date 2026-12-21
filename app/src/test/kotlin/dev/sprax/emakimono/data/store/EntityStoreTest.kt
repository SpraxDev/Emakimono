package dev.sprax.emakimono.data.store

import dev.sprax.emakimono.data.model.Series
import dev.sprax.emakimono.data.model.User
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.WorkType
import org.junit.Assert.assertEquals
import org.junit.Test

class EntityStoreTest {
    @Test fun merge_adds_works_and_users() {
        val store = EntityStore()
        store.merge(listOf(work(1), work(2)), listOf(user(10)))
        assertEquals(setOf(1L, 2L), store.works.value.keys)
        assertEquals(setOf(10L), store.users.value.keys)
    }

    @Test fun private_follows_start_from_the_given_set_and_are_observable() {
        val store = EntityStore(privateFollows = setOf(5L))
        assertEquals(true, store.isPrivateFollow(5))
        store.markPrivateFollows(listOf(6L), private = true)
        assertEquals(setOf(5L, 6L), store.privateFollows.value)
        store.markPrivateFollows(listOf(5L), private = false)
        assertEquals(setOf(6L), store.privateFollows.value)
        store.clear()
        assertEquals(emptySet<Long>(), store.privateFollows.value)
    }

    @Test fun private_likes_start_from_the_given_set_and_are_observable() {
        val store = EntityStore(privateLikes = setOf(5L))
        assertEquals(true, store.isPrivateLike(5))
        store.markPrivateLikes(listOf(6L), private = true)
        assertEquals(setOf(5L, 6L), store.privateLikes.value)
        store.markPrivateLikes(listOf(5L), private = false)
        assertEquals(setOf(6L), store.privateLikes.value)
        store.clear()
        assertEquals(emptySet<Long>(), store.privateLikes.value)
    }

    @Test fun merge_replaces_existing_work_with_newer_copy() {
        val store = EntityStore()
        store.merge(listOf(work(1, "old")), emptyList())
        store.merge(listOf(work(1, "new")), emptyList())
        assertEquals("new", store.works.value.getValue(1).title)
    }

    @Test fun merge_keeps_unrelated_entries() {
        val store = EntityStore()
        store.merge(listOf(work(1)), listOf(user(10)))
        store.merge(listOf(work(2)), listOf(user(11)))
        assertEquals(setOf(1L, 2L), store.works.value.keys)
        assertEquals(setOf(10L, 11L), store.users.value.keys)
    }

    @Test fun series_with_unknown_watch_keeps_known_watch() {
        val store = EntityStore()
        store.mergeSeries(listOf(series(5, watched = true)))
        store.mergeSeries(listOf(series(5, "renamed", watched = null)))
        assertEquals(true, store.series.value.getValue(5).watched)
        assertEquals("renamed", store.series.value.getValue(5).title)
        store.mergeSeries(listOf(series(5, watched = false)))
        assertEquals(false, store.series.value.getValue(5).watched)
    }

    @Test fun pinned_watch_survives_merge() {
        val store = EntityStore()
        store.mergeSeries(listOf(series(5, watched = false)))
        store.pinWatch(5, true)
        store.updateSeries(5) { it.copy(watched = true) }
        store.mergeSeries(listOf(series(5, "renamed", watched = false)))
        assertEquals(true, store.series.value.getValue(5).watched)
        assertEquals("renamed", store.series.value.getValue(5).title)
        store.pinWatch(5, false)
        store.mergeSeries(listOf(series(5, watched = false)))
        assertEquals(false, store.series.value.getValue(5).watched)
    }

    @Test fun previews_replace_per_user() {
        val store = EntityStore()
        store.mergePreviews(mapOf(10L to listOf(1L, 2L, 3L), 11L to listOf(4L)))
        store.mergePreviews(mapOf(10L to listOf(5L)))
        assertEquals(mapOf(10L to listOf(5L), 11L to listOf(4L)), store.previews.value)
    }

    @Test fun private_likes_are_marked_and_cleared() {
        val store = EntityStore()
        store.markPrivateLikes(listOf(1L, 2L), private = true)
        store.markPrivateLikes(listOf(2L), private = false)
        assertEquals(true, store.isPrivateLike(1))
        assertEquals(false, store.isPrivateLike(2))
        assertEquals(false, store.isPrivateLike(3))
    }

    @Test fun private_follows_are_marked_and_cleared() {
        val store = EntityStore()
        store.markPrivateFollows(listOf(1L, 2L), private = true)
        store.markPrivateFollows(listOf(2L), private = false)
        assertEquals(true, store.isPrivateFollow(1))
        assertEquals(false, store.isPrivateFollow(2))
        assertEquals(false, store.isPrivateFollow(3))
    }

    @Test fun clear_empties_works_users_series_previews_and_marks() {
        val store = EntityStore()
        store.merge(listOf(work(1).copy(isBookmarked = true)), listOf(user(10).copy(isFollowed = true)))
        store.mergeSeries(listOf(series(5, watched = true)))
        store.mergePreviews(mapOf(10L to listOf(1L)))
        store.markPrivateLikes(listOf(1L), private = true)
        store.markPrivateFollows(listOf(10L), private = true)
        store.pinLike(1, true)
        store.pinFollow(10, true)
        store.pinWatch(5, true)

        store.clear()

        assertEquals(emptyMap<Long, Work>(), store.works.value)
        assertEquals(emptyMap<Long, User>(), store.users.value)
        assertEquals(emptyMap<Long, Series>(), store.series.value)
        assertEquals(emptyMap<Long, List<Long>>(), store.previews.value)
        assertEquals(false, store.isPrivateLike(1))
        assertEquals(false, store.isPrivateFollow(10))
        store.merge(listOf(work(1)), listOf(user(10)))
        store.merge(listOf(work(1)), listOf(user(10)))
        store.mergeSeries(listOf(series(5, watched = true)))
        store.mergeSeries(listOf(series(5, watched = false)))
        assertEquals(false, store.works.value.getValue(1).isBookmarked)
        assertEquals(false, store.users.value.getValue(10).isFollowed)
        assertEquals(false, store.series.value.getValue(5).watched)
    }
}

fun series(id: Long, title: String = "s$id", watched: Boolean? = false) =
    Series(id = id, title = title, coverUrl = "", workCount = 3, userId = 10, watched = watched)

fun work(id: Long, title: String = "w$id") = Work(
    id = id, title = title, type = WorkType.Illust, userId = 10, pages = emptyList(),
    width = 1, height = 1, tags = emptyList(), caption = "", createDate = "",
    isBookmarked = false, totalBookmarks = 0, seriesId = null, seriesTitle = null,
)

fun user(id: Long) = User(id = id, name = "u$id", account = "a$id", avatarUrl = "", isFollowed = false)
