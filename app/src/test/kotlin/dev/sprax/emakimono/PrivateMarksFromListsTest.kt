package dev.sprax.emakimono

import dev.sprax.emakimono.data.api.UserPageResult
import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.user
import dev.sprax.emakimono.data.store.work
import org.junit.Assert.assertEquals
import org.junit.Test

class PrivateMarksFromListsTest {
    private fun works(vararg ids: Long) = WorkPageResult(ids.map { work(it) }, emptyList(), emptyList(), null)

    private fun users(vararg ids: Long) = UserPageResult(ids.map { user(it) }, emptyList(), emptyMap(), null)

    @Test fun a_page_of_my_private_likes_marks_its_works_and_a_page_of_my_public_likes_unmarks_them() {
        val store = EntityStore(privateLikes = setOf(1L, 3L))
        works(2).markedPrivate(store::markPrivateLikes, private = true, mine = true)
        assertEquals(setOf(1L, 2L, 3L), store.privateLikes.value)
        works(1, 2).markedPrivate(store::markPrivateLikes, private = false, mine = true)
        assertEquals(setOf(3L), store.privateLikes.value)
    }

    @Test fun a_page_of_my_private_following_marks_its_artists_and_a_page_of_my_public_following_unmarks_them() {
        val store = EntityStore(privateFollows = setOf(10L, 30L))
        users(20).markedPrivate(store::markPrivateFollows, private = true, mine = true)
        assertEquals(setOf(10L, 20L, 30L), store.privateFollows.value)
        users(10, 20).markedPrivate(store::markPrivateFollows, private = false, mine = true)
        assertEquals(setOf(30L), store.privateFollows.value)
    }

    @Test fun another_user_s_public_likes_and_following_leave_my_marks_alone() {
        val store = EntityStore(privateFollows = setOf(10L), privateLikes = setOf(1L))
        works(1).markedPrivate(store::markPrivateLikes, private = false, mine = false)
        users(10).markedPrivate(store::markPrivateFollows, private = false, mine = false)
        assertEquals(setOf(1L), store.privateLikes.value)
        assertEquals(setOf(10L), store.privateFollows.value)
    }
}
