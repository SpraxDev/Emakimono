package dev.sprax.emakimono

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingLinkTest {
    @Test fun a_link_is_taken_once() {
        val pending = PendingLink()
        pending.offer(PixivLink.Work(1))
        assertEquals(PixivLink.Work(1), pending.link.value)

        assertTrue(pending.take(PixivLink.Work(1)))

        assertNull(pending.link.value)
        assertFalse(pending.take(PixivLink.Work(1)))
    }

    @Test fun a_take_of_a_replaced_link_fails_and_keeps_the_newer_one() {
        val pending = PendingLink()
        pending.offer(PixivLink.Work(1))
        pending.offer(PixivLink.User(2))

        assertFalse(pending.take(PixivLink.Work(1)))

        assertEquals(PixivLink.User(2), pending.link.value)
        assertTrue(pending.take(PixivLink.User(2)))
    }
}
