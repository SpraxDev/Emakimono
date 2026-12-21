package dev.sprax.emakimono.update

import dev.sprax.emakimono.data.settings.LocalSettings
import dev.sprax.emakimono.data.settings.MemoryDataStore
import dev.sprax.emakimono.data.settings.UpdateInterval
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val DAY = 24 * 60 * 60 * 1000L

class UpdatesTest {
    private val server = MockWebServer()
    private val settings = LocalSettings(MemoryDataStore())
    private val online = MutableStateFlow(true)
    private var now = 1000 * DAY

    @Before fun setUp() = server.start()

    @After fun tearDown() = server.close()

    private fun CoroutineScope.updates(current: String = "0.1.0") = Updates(
        settings,
        ForgeReleases(updateClient(), server.url("/").toString(), current)::latestVersion,
        current,
        online,
        { now },
        this,
    )

    private fun latestIs(tag: String) =
        server.enqueue(MockResponse.Builder().body("""[{"tag_name":"$tag"}]""").build())

    private fun failsWith500() = server.enqueue(MockResponse.Builder().code(500).build())

    @Test fun a_due_check_stores_the_attempt_and_a_newer_version() = runTest {
        latestIs("v0.2.0")
        val updates = updates()
        updates.checkIfDue().join()
        assertEquals(1, server.requestCount)
        assertEquals(now, settings.updateLastAttempt.first())
        assertEquals("0.2.0", updates.available.first())
    }

    @Test fun the_same_or_an_older_version_is_not_available() = runTest {
        latestIs("v0.1.0")
        val updates = updates()
        updates.checkIfDue().join()
        assertNull(updates.available.first())
        now += DAY
        latestIs("v0.0.9")
        updates.checkIfDue().join()
        assertEquals(2, server.requestCount)
        assertNull(updates.available.first())
    }

    @Test fun daily_checks_again_only_after_a_day() = runTest {
        latestIs("v0.1.0")
        latestIs("v0.1.0")
        val updates = updates()
        updates.checkIfDue().join()
        now += DAY - 1
        updates.checkIfDue().join()
        assertEquals(1, server.requestCount)
        now += 1
        updates.checkIfDue().join()
        assertEquals(2, server.requestCount)
    }

    @Test fun weekly_checks_again_only_after_seven_days() = runTest {
        settings.setUpdateInterval(UpdateInterval.Weekly)
        latestIs("v0.1.0")
        latestIs("v0.1.0")
        val updates = updates()
        updates.checkIfDue().join()
        now += 6 * DAY
        updates.checkIfDue().join()
        assertEquals(1, server.requestCount)
        now += DAY
        updates.checkIfDue().join()
        assertEquals(2, server.requestCount)
    }

    @Test fun never_does_not_check_by_itself() = runTest {
        settings.setUpdateInterval(UpdateInterval.Never)
        updates().checkIfDue().join()
        assertEquals(0, server.requestCount)
        assertNull(settings.updateLastAttempt.first())
    }

    @Test fun offline_records_no_attempt() = runTest {
        online.value = false
        updates().checkIfDue().join()
        assertEquals(0, server.requestCount)
        assertNull(settings.updateLastAttempt.first())
    }

    @Test fun a_failed_check_still_stores_the_attempt_and_waits_for_the_interval() = runTest {
        failsWith500()
        val updates = updates()
        updates.checkIfDue().join()
        assertEquals(now, settings.updateLastAttempt.first())
        assertNull(updates.available.first())
        assertEquals(UpdateStatus(false, now, true, null), updates.status.first())
        updates.checkIfDue().join()
        assertEquals(1, server.requestCount)
    }

    @Test fun checking_now_reports_up_to_date_even_with_never() = runTest {
        settings.setUpdateInterval(UpdateInterval.Never)
        latestIs("v0.1.0")
        val updates = updates()
        val job = updates.checkNow()
        assertTrue(updates.status.first().checking)
        job.join()
        assertEquals(UpdateStatus(false, now, false, null), updates.status.first())
    }

    @Test fun checking_now_reports_a_failure() = runTest {
        failsWith500()
        val updates = updates()
        updates.checkNow().join()
        assertEquals(UpdateStatus(false, now, true, null), updates.status.first())
    }

    @Test fun checking_now_finds_a_newer_version() = runTest {
        latestIs("v0.2.0")
        val updates = updates()
        updates.checkNow().join()
        assertEquals(UpdateStatus(false, now, false, "0.2.0"), updates.status.first())
    }

    @Test fun nothing_checked_yet_is_a_status_without_an_attempt() = runTest {
        assertEquals(UpdateStatus(false, null, false, null), updates().status.first())
    }

    @Test fun an_automatic_check_counts_as_checking_while_it_runs() = runTest {
        val answer = CompletableDeferred<String?>()
        val updates = Updates(settings, { answer.await() }, "0.1.0", online, { now }, this)
        val job = updates.checkIfDue()
        testScheduler.runCurrent()
        assertTrue(updates.status.first().checking)
        answer.complete("0.1.0")
        job.join()
        assertFalse(updates.status.first().checking)
    }

    @Test fun a_failure_survives_a_restart_until_a_check_succeeds() = runTest {
        failsWith500()
        updates().checkNow().join()
        val failedAt = now
        now += 5 * 60 * 1000L
        assertEquals(UpdateStatus(false, failedAt, true, null), updates().status.first())

        latestIs("v0.2.0")
        updates().checkNow().join()
        assertEquals(UpdateStatus(false, now, false, "0.2.0"), updates().status.first())
    }

    @Test fun a_found_version_no_longer_newer_after_updating_counts_as_none() = runTest {
        settings.setUpdateFound("0.2.0")
        assertEquals("0.2.0", updates(current = "0.1.0").available.first())
        assertNull(updates(current = "0.2.0").available.first())
        assertFalse(updates(current = "0.2.0").unseen.first())
    }

    @Test fun a_newer_version_is_unseen_until_marked_seen() = runTest {
        latestIs("v0.2.0")
        val updates = updates()
        assertFalse(updates.unseen.first())
        updates.checkIfDue().join()
        assertTrue(updates.unseen.first())
        updates.markSeen()
        assertFalse(updates.unseen.first())
        assertEquals("0.2.0", updates.available.first())

        now += DAY
        latestIs("v0.3.0")
        updates.checkIfDue().join()
        assertTrue(updates.unseen.first())
    }
}
