package dev.sprax.emakimono.ui.viewer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TagLineStickTest {
    private val viewportEnd = 1800
    private val rowIndex = 5

    @Test fun sticks_while_the_row_is_not_yet_composed_below() {
        assertTrue(tagLineSticks(rowIndex, lastVisibleIndex = 2, tagRowBottom = null, viewportEnd = viewportEnd))
    }

    @Test fun sticks_while_the_row_reaches_below_the_viewport() {
        assertTrue(tagLineSticks(rowIndex, lastVisibleIndex = 5, tagRowBottom = viewportEnd + 100, viewportEnd = viewportEnd))
        assertTrue(tagLineSticks(rowIndex, lastVisibleIndex = 5, tagRowBottom = viewportEnd + 1, viewportEnd = viewportEnd))
    }

    @Test fun hands_over_when_the_row_top_reaches_the_fixed_line_top() {
        assertFalse(tagLineSticks(rowIndex, lastVisibleIndex = 6, tagRowBottom = viewportEnd, viewportEnd = viewportEnd))
    }

    @Test fun is_not_fixed_while_the_row_is_fully_visible() {
        assertFalse(tagLineSticks(rowIndex, lastVisibleIndex = 9, tagRowBottom = 900, viewportEnd = viewportEnd))
    }

    @Test fun is_not_fixed_once_scrolled_into_the_details() {
        assertFalse(tagLineSticks(rowIndex, lastVisibleIndex = 12, tagRowBottom = null, viewportEnd = viewportEnd))
    }

    @Test fun is_not_fixed_before_the_list_has_been_laid_out() {
        assertFalse(tagLineSticks(rowIndex, lastVisibleIndex = -1, tagRowBottom = null, viewportEnd = 0))
    }
}
