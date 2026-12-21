package dev.sprax.emakimono.ui.common

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CalmFetcherTest {
    @Test
    fun an_uncached_tile_image_waits_before_the_network() = runTest {
        waitBeforeNetwork(waits = true) { false }
        assertEquals(CALM_MILLIS, currentTime)
    }

    @Test
    fun a_cached_tile_image_does_not_wait() = runTest {
        waitBeforeNetwork(waits = true) { true }
        assertEquals(0, currentTime)
    }

    @Test
    fun other_images_do_not_wait_and_are_not_looked_up() = runTest {
        var lookedUp = false
        waitBeforeNetwork(waits = false) { lookedUp = true; false }
        assertEquals(0, currentTime)
        assertFalse(lookedUp)
    }

    @Test
    fun a_tile_that_leaves_during_the_wait_never_reaches_the_network() = runTest {
        var fetched = false
        val tile = launch {
            waitBeforeNetwork(waits = true) { false }
            fetched = true
        }
        advanceTimeBy(CALM_MILLIS - 1)
        tile.cancelAndJoin()
        runCurrent()
        assertFalse(fetched)
        assertTrue(tile.isCancelled)
    }
}
