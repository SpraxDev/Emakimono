package dev.sprax.emakimono.ui.you

import dev.sprax.emakimono.data.settings.LocalSettings
import dev.sprax.emakimono.data.settings.MemoryDataStore
import dev.sprax.emakimono.ui.common.Messages
import dev.sprax.emakimono.update.Updates
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val MINUTE = 60 * 1000L

@OptIn(ExperimentalCoroutinesApi::class)
class YouViewModelTest {
    private val settings = LocalSettings(MemoryDataStore())
    private var now = 1_000_000 * MINUTE
    private var answer = CompletableDeferred<String?>()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = YouViewModel(
        Messages(),
        Updates(settings, { answer.await() }, "0.1.0", MutableStateFlow(true), { now }, CoroutineScope(Dispatchers.Main)),
    )

    @Test fun a_found_version_is_shown_and_marked_seen() = runTest {
        settings.setUpdateFound("0.2.0")
        val vm = viewModel()
        assertEquals("0.1.0", vm.version)
        assertEquals("0.2.0", vm.availableVersion.value)
        vm.markUpdateSeen()
        assertEquals("0.2.0", settings.updateSeen.first())
    }

    @Test fun the_status_line_follows_a_check() = runTest {
        val vm = viewModel()
        assertEquals("Never checked", vm.updateStatusLine.value)
        assertFalse(vm.checkingForUpdates.value)

        vm.checkForUpdates()
        assertEquals("Checking…", vm.updateStatusLine.value)
        assertTrue(vm.checkingForUpdates.value)

        answer.complete("0.1.0")
        assertEquals("Checked just now · up to date", vm.updateStatusLine.value)
        assertFalse(vm.checkingForUpdates.value)
    }

    @Test fun the_relative_time_is_computed_again_only_when_shown() = runTest {
        settings.setUpdateLastAttempt(now)
        val vm = viewModel()
        assertEquals("Checked just now · up to date", vm.updateStatusLine.value)

        now += 5 * MINUTE
        assertEquals("Checked just now · up to date", vm.updateStatusLine.value)
        vm.refreshUpdateStatus()
        assertEquals("Checked 5 minutes ago · up to date", vm.updateStatusLine.value)
    }

    @Test fun a_failed_check_and_a_found_version_are_said() = runTest {
        val vm = viewModel()
        vm.checkForUpdates()
        answer.complete(null)
        assertEquals("Couldn't check just now", vm.updateStatusLine.value)

        answer = CompletableDeferred("0.2.0")
        vm.checkForUpdates()
        assertEquals("Checked just now · 0.2.0 available", vm.updateStatusLine.value)
        assertEquals("0.2.0", vm.availableVersion.value)
    }
}
