package dev.sprax.emakimono.ui.you

import dev.sprax.emakimono.update.UpdateStatus
import org.junit.Assert.assertEquals
import org.junit.Test

private const val SECOND = 1000L
private const val MINUTE = 60 * SECOND
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR

class UpdateStatusLineTest {
    private val now = 1000 * DAY

    private fun ago(millis: Long) = relativeTime(now - millis, now)

    @Test fun under_a_minute_is_just_now() {
        assertEquals("just now", ago(0))
        assertEquals("just now", ago(59 * SECOND))
    }

    @Test fun a_time_in_the_future_is_just_now() {
        assertEquals("just now", relativeTime(now + HOUR, now))
    }

    @Test fun minutes() {
        assertEquals("1 minute ago", ago(60 * SECOND))
        assertEquals("1 minute ago", ago(2 * MINUTE - 1))
        assertEquals("2 minutes ago", ago(2 * MINUTE))
        assertEquals("59 minutes ago", ago(HOUR - 1))
    }

    @Test fun hours() {
        assertEquals("1 hour ago", ago(HOUR))
        assertEquals("2 hours ago", ago(2 * HOUR))
        assertEquals("23 hours ago", ago(DAY - 1))
    }

    @Test fun days() {
        assertEquals("1 day ago", ago(DAY))
        assertEquals("2 days ago", ago(2 * DAY))
        assertEquals("40 days ago", ago(40 * DAY))
    }

    @Test fun never_checked() {
        assertEquals("Never checked", updateStatusLine(UpdateStatus(false, null, false, null), now))
    }

    @Test fun checking_wins_over_the_last_result() {
        assertEquals("Checking…", updateStatusLine(UpdateStatus(true, null, false, null), now))
        assertEquals("Checking…", updateStatusLine(UpdateStatus(true, now - DAY, true, "0.2.0"), now))
    }

    @Test fun up_to_date() {
        assertEquals("Checked just now · up to date", updateStatusLine(UpdateStatus(false, now, false, null), now))
        assertEquals("Checked 5 minutes ago · up to date", updateStatusLine(UpdateStatus(false, now - 5 * MINUTE, false, null), now))
    }

    @Test fun a_newer_version() {
        assertEquals(
            "Checked 5 minutes ago · 0.2.0 available",
            updateStatusLine(UpdateStatus(false, now - 5 * MINUTE, false, "0.2.0"), now),
        )
    }

    @Test fun a_failed_attempt() {
        assertEquals("Couldn't check just now", updateStatusLine(UpdateStatus(false, now, true, null), now))
        assertEquals("Couldn't check 3 hours ago", updateStatusLine(UpdateStatus(false, now - 3 * HOUR, true, "0.2.0"), now))
    }
}
