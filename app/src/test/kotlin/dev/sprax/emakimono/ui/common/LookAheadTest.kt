package dev.sprax.emakimono.ui.common

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LookAheadTest {
    @Test fun takes_the_next_two_rows_after_the_last_visible_item() {
        assertEquals(6..9, lookAheadIndices(lastVisible = 5, itemCount = 40, columns = 2))
        assertEquals(6..11, lookAheadIndices(lastVisible = 5, itemCount = 40, columns = 3))
    }

    @Test fun clips_to_the_end_of_the_list() {
        assertEquals(8..9, lookAheadIndices(lastVisible = 7, itemCount = 10, columns = 2))
    }

    @Test fun takes_nothing_at_the_end_of_the_list() {
        assertTrue(lookAheadIndices(lastVisible = 9, itemCount = 10, columns = 2).isEmpty())
    }

    @Test fun takes_nothing_from_an_empty_list() {
        assertTrue(lookAheadIndices(lastVisible = null, itemCount = 0, columns = 2).isEmpty())
        assertTrue(lookAheadIndices(lastVisible = -1, itemCount = 0, columns = 2).isEmpty())
    }

    @Test fun takes_nothing_while_no_item_is_laid_out() {
        assertTrue(lookAheadIndices(lastVisible = null, itemCount = 40, columns = 2).isEmpty())
    }

    @Test fun starts_at_the_first_item_while_only_a_header_is_visible() {
        assertEquals(0..3, lookAheadIndices(lastVisible = -1, itemCount = 40, columns = 2))
    }

    @Test fun a_burst_of_changes_preloads_only_the_last_position() = runTest {
        val ranges = flow {
            repeat(20) { position ->
                emit(lookAheadIndices(position, itemCount = 100, columns = 2))
                delay(16)
            }
        }
        assertEquals(listOf(20..23), ranges.whenCalm().toList())
    }

    @Test fun waits_for_the_scrolling_to_be_calm() = runTest {
        val seen = mutableListOf<IntRange>()
        val ranges = flow {
            emit(1..4)
            delay(150)
            emit(5..8)
            delay(10_000)
        }
        launch { ranges.whenCalm().collect { seen += it } }
        advanceTimeBy(CALM_MILLIS - 1)
        assertEquals(emptyList<IntRange>(), seen)
        advanceTimeBy(2)
        assertEquals(listOf(1..4), seen)
        advanceUntilIdle()
        assertEquals(listOf(1..4, 5..8), seen)
    }

    @Test fun a_calm_position_seen_again_is_not_preloaded_twice() = runTest {
        val ranges = flow {
            emit(1..4)
            delay(150)
            emit(5..8)
            delay(10)
            emit(1..4)
            delay(150)
        }
        assertEquals(listOf(1..4), ranges.whenCalm().toList())
    }
}
