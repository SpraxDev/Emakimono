package dev.sprax.emakimono.download

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadNotificationTest {
    @Test
    fun final_text_counts_saved_and_failed() {
        assertEquals("8 saved, 2 failed", finalText(saved = 8, failed = 2))
        assertEquals("0 saved, 1 failed", finalText(saved = 0, failed = 1))
    }

    @Test
    fun final_text_without_failures_has_no_failed_part() {
        assertEquals("10 saved", finalText(saved = 10, failed = 0))
        assertEquals("1 saved", finalText(saved = 1, failed = 0))
    }

    @Test
    fun the_final_notification_needs_unfinished_work_seen_by_this_run() {
        val finished = DownloadStatus(0, 1, 1, saved = 1, failed = 0, 0, null, false, running = false, converting = false)

        assertEquals(true, shouldPostFinal(finished, sawUnfinished = true))
        assertEquals(false, shouldPostFinal(finished, sawUnfinished = false))
    }

    @Test
    fun no_final_notification_while_work_is_left_or_when_nothing_was_saved_or_failed() {
        assertEquals(false, shouldPostFinal(DownloadStatus(1, 1, 1, 0, 0, 0, null, true, running = false, converting = false), sawUnfinished = true))
        assertEquals(false, shouldPostFinal(DownloadStatus(0, 0, 0, 0, 0, 0, null, false, running = false, converting = false), sawUnfinished = true))
    }
}
