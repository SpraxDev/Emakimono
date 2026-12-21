package dev.sprax.emakimono.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class FollowLabelTest {
    @Test fun a_known_private_follow_reads_following_privately() {
        assertEquals("Following privately", followLabel(followed = true, private = true))
    }

    @Test fun a_public_or_unknown_follow_reads_following() {
        assertEquals("Following", followLabel(followed = true, private = false))
    }

    @Test fun not_followed_reads_follow_whatever_the_mark() {
        assertEquals("Follow", followLabel(followed = false, private = false))
        assertEquals("Follow", followLabel(followed = false, private = true))
    }
}
