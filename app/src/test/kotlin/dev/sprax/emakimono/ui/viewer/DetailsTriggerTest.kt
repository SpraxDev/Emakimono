package dev.sprax.emakimono.ui.viewer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailsTriggerTest {
    private val viewport = 2000

    @Test fun not_scrolled_never_requests() {
        assertFalse(
            shouldRequestDetails(
                scrolled = false, endVisible = false, lastVisibleIndex = 3, lastVisibleBottom = 1200,
                viewportHeight = viewport, pageCount = 1, averagePageHeight = 1200,
            ),
        )
    }

    @Test fun not_scrolled_with_the_end_of_the_list_on_screen_requests() {
        assertTrue(
            shouldRequestDetails(
                scrolled = false, endVisible = true, lastVisibleIndex = 2, lastVisibleBottom = 1500,
                viewportHeight = viewport, pageCount = 1, averagePageHeight = 700,
            ),
        )
    }

    @Test fun tall_single_page_within_one_screen_of_its_end_requests() {
        assertTrue(
            shouldRequestDetails(
                scrolled = true, endVisible = false, lastVisibleIndex = 0, lastVisibleBottom = 3500,
                viewportHeight = viewport, pageCount = 1, averagePageHeight = 6000,
            ),
        )
    }

    @Test fun tall_single_page_far_from_its_end_does_not_request() {
        assertFalse(
            shouldRequestDetails(
                scrolled = true, endVisible = false, lastVisibleIndex = 0, lastVisibleBottom = 4500,
                viewportHeight = viewport, pageCount = 1, averagePageHeight = 6000,
            ),
        )
    }

    @Test fun small_pages_less_than_one_screen_below_request() {
        assertTrue(
            shouldRequestDetails(
                scrolled = true, endVisible = false, lastVisibleIndex = 5, lastVisibleBottom = 2100,
                viewportHeight = viewport, pageCount = 10, averagePageHeight = 300,
            ),
        )
    }

    @Test fun pages_more_than_one_screen_below_do_not_request() {
        assertFalse(
            shouldRequestDetails(
                scrolled = true, endVisible = false, lastVisibleIndex = 5, lastVisibleBottom = 2100,
                viewportHeight = viewport, pageCount = 20, averagePageHeight = 300,
            ),
        )
    }

    @Test fun visible_details_request() {
        assertTrue(
            shouldRequestDetails(
                scrolled = true, endVisible = false, lastVisibleIndex = 4, lastVisibleBottom = 1900,
                viewportHeight = viewport, pageCount = 3, averagePageHeight = 500,
            ),
        )
    }
}
