package dev.sprax.emakimono.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackBarTest {
    @Test fun the_bar_shows_how_far_the_current_loop_is() {
        assertEquals(0f, loopShare(startedAtMs = 1_000, loopMs = 4_000, nowMs = 1_000), 0f)
        assertEquals(0.25f, loopShare(startedAtMs = 1_000, loopMs = 4_000, nowMs = 2_000), 0f)
        assertEquals(0.5f, loopShare(startedAtMs = 1_000, loopMs = 4_000, nowMs = 11_000), 0f)
        assertEquals(0f, loopShare(startedAtMs = 1_000, loopMs = 4_000, nowMs = 500), 0f)
    }
}
