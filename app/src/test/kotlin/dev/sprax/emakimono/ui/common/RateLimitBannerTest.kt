package dev.sprax.emakimono.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RateLimitBannerTest {
    @Test fun hidden_when_no_gate_has_time_left() {
        assertNull(rateLimitBannerText(emptyList()))
        assertNull(rateLimitBannerText(listOf(0L, 0L)))
    }

    @Test fun shows_the_longest_wait_of_the_closed_gates() {
        assertEquals("Pixiv is limiting requests. Trying again in 0:45", rateLimitBannerText(listOf(0L, 45L)))
        assertEquals("Pixiv is limiting requests. Trying again in 2:05", rateLimitBannerText(listOf(125L, 45L)))
    }
}
