package dev.sprax.emakimono.update

import dev.sprax.emakimono.data.settings.UpdateInterval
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

private const val HOUR = 60 * 60 * 1000L
private const val DAY = 24 * HOUR

class UpdateCheckTest {
    private val server = MockWebServer()
    private lateinit var releases: ForgeReleases

    @Before fun setUp() {
        server.start()
        releases = ForgeReleases(updateClient(), server.url("/").toString(), "0.1.0")
    }

    @After fun tearDown() = server.close()

    private fun respond(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test fun a_tag_counts_only_as_v_dotted_digits_and_an_optional_pre_release_part() {
        assertEquals("0.1.0", versionOfTag("v0.1.0"))
        assertEquals("2", versionOfTag("v2"))
        assertEquals("1.10.3.4", versionOfTag("v1.10.3.4"))
        assertEquals("1.0.0-rc.1", versionOfTag("v1.0.0-rc.1"))
        assertEquals("0.1.0-beta", versionOfTag("v0.1.0-beta"))
        listOf("0.1.0", "v", "v1..2", "v1.", "release-1", "V1.0", " v1.0", "v1.a", "v1.0.0-", "v1.0.0-rc..1", "v1.0.0-rc_1").forEach {
            assertNull(it, versionOfTag(it))
        }
    }

    @Test fun pre_releases_order_as_semantic_versioning_says() {
        val ascending = listOf("1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-beta", "1.0.0-rc.1", "1.0.0-rc.2", "1.0.0-rc.10", "1.0.0", "1.0.1-rc.1", "1.0.1")
        ascending.zipWithNext().forEach { (older, newer) ->
            assertTrue("$newer > $older", isNewer(newer, older))
            assertFalse("$older > $newer", isNewer(older, newer))
        }
        assertFalse(isNewer("1.0.0-rc.1", "1.0.0-rc.1"))
        assertTrue(isNewer("1.0.0-rc.1", "1.0.0-1"))
    }

    @Test fun the_newest_release_skips_pre_releases_unless_one_is_running() {
        val tags = listOf("v1.1.0-rc.1", "nightly", "v1.0.0", "v1.0.0-rc.2", "v0.9.0")
        assertEquals("1.0.0", newestRelease(tags, current = "0.9.0"))
        assertEquals("1.0.0", newestRelease(tags, current = "1.0.0"))
        assertEquals("1.1.0-rc.1", newestRelease(tags, current = "1.0.0-rc.2"))
        assertEquals("1.0.0", newestRelease(listOf("v1.0.0", "v1.0.0-rc.2"), current = "1.0.0-rc.2"))
        assertEquals("1.0.0-rc.1", newestRelease(listOf("v1.0.0-rc.1"), current = "1.0.0-rc.1"))
        assertEquals("0.9.0", newestRelease(emptyList(), current = "0.9.0"))
    }

    @Test fun newer_compares_each_part_as_a_number() {
        assertTrue(isNewer("0.2.0", "0.1.0"))
        assertFalse(isNewer("0.1.0", "0.1.0"))
        assertFalse(isNewer("0.0.9", "0.1.0"))
        assertTrue(isNewer("0.10.0", "0.9.1"))
        assertFalse(isNewer("0.9.1", "0.10.0"))
        assertFalse(isNewer("1.0", "1.0.0"))
        assertTrue(isNewer("1.0.1", "1.0"))
        assertTrue(isNewer("1", "0.99.99"))
    }

    @Test fun a_check_is_due_after_the_interval_since_the_last_attempt() {
        val now = 100 * DAY
        assertTrue(isCheckDue(UpdateInterval.Daily, null, now))
        assertFalse(isCheckDue(UpdateInterval.Daily, now - 23 * HOUR, now))
        assertTrue(isCheckDue(UpdateInterval.Daily, now - DAY, now))
        assertTrue(isCheckDue(UpdateInterval.Weekly, null, now))
        assertFalse(isCheckDue(UpdateInterval.Weekly, now - 6 * DAY, now))
        assertTrue(isCheckDue(UpdateInterval.Weekly, now - 7 * DAY, now))
        assertFalse(isCheckDue(UpdateInterval.Never, null, now))
        assertFalse(isCheckDue(UpdateInterval.Never, now - 365 * DAY, now))
    }

    @Test fun a_stored_found_version_counts_only_while_newer_than_the_running_one() {
        assertEquals("0.2.0", newerOrNull("0.2.0", "0.1.0"))
        assertNull(newerOrNull("0.2.0", "0.2.0"))
        assertNull(newerOrNull("0.2.0", "0.3.0"))
        assertNull(newerOrNull(null, "0.1.0"))
    }

    @Test fun the_newest_release_tag_gives_its_version() = runTest {
        respond("""[{"id":2,"tag_name":"v0.2.0","name":"Emakimono 0.2.0","body":""},{"id":1,"tag_name":"v0.1.0"}]""")
        assertEquals("0.2.0", releases.latestVersion())
        assertEquals("/api/v1/repos/Sprax/Emakimono/releases?limit=10", server.takeRequest().target)
    }

    @Test fun the_request_names_the_app_and_carries_no_login_or_pixiv_header() = runTest {
        respond("""[{"tag_name":"v0.1.0"}]""")
        releases.latestVersion()
        val headers = server.takeRequest().headers
        assertEquals("Emakimono/0.1.0 (+https://git.teamflux.de/Sprax/Emakimono#readme)", headers["User-Agent"])
        val names = headers.names().map { it.lowercase() }.toSet()
        listOf("authorization", "app-os", "app-os-version", "app-version", "x-client-time", "x-client-hash", "referer")
            .forEach { assertFalse(it, it in names) }
    }

    @Test fun an_odd_tag_is_passed_over() = runTest {
        respond("""[{"tag_name":"nightly"}]""")
        assertEquals("0.1.0", releases.latestVersion())
    }

    @Test fun bad_json_is_a_failed_check() = runTest {
        respond("<html>not json</html>")
        assertNull(releases.latestVersion())
        respond("""[{"name":"no tag"}]""")
        assertNull(releases.latestVersion())
        respond("""{"tag_name":"v0.2.0"}""")
        assertNull(releases.latestVersion())
    }

    @Test fun an_http_error_is_a_failed_check() = runTest {
        respond("""[{"tag_name":"v0.2.0"}]""", code = 500)
        assertNull(releases.latestVersion())
    }

    @Test fun no_connection_is_a_failed_check() = runTest {
        val url = server.url("/").toString()
        server.close()
        assertNull(ForgeReleases(updateClient(), url, "0.1.0").latestVersion())
    }

    @Test fun the_release_page_is_the_tag_page_on_the_forge() {
        assertEquals("https://git.teamflux.de/Sprax/Emakimono/releases/tag/v0.2.0", releasePageUrl("0.2.0"))
    }
}
