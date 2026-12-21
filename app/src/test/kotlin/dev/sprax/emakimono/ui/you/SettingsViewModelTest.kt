package dev.sprax.emakimono.ui.you

import dev.sprax.emakimono.data.settings.AnimationFormat
import dev.sprax.emakimono.data.settings.CacheSize
import dev.sprax.emakimono.data.settings.FileNaming
import dev.sprax.emakimono.data.settings.HomeStart
import dev.sprax.emakimono.data.settings.LocalSettings
import dev.sprax.emakimono.data.settings.MemoryDataStore
import dev.sprax.emakimono.data.settings.Preload
import dev.sprax.emakimono.download.JobRow
import dev.sprax.emakimono.download.JobState
import dev.sprax.emakimono.download.JobWithPages
import dev.sprax.emakimono.data.settings.UpdateInterval
import dev.sprax.emakimono.ui.common.Messages
import java.io.IOException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun state_reflects_the_store() = runTest {
        val settings = LocalSettings(MemoryDataStore())
        val vm = viewModel(settings)
        assertEquals(SettingsUi(HomeStart.LastUsed, FileNaming.ArtistIdTitle, 2, CacheSize.Medium, Preload.Always), vm.state.value)

        settings.setHomeStart(HomeStart.Artists)
        settings.setFileNaming(FileNaming.Title)
        settings.setParallelDownloads(3)
        settings.setCacheSize(CacheSize.Large)
        settings.setPreload(Preload.Never)
        assertEquals(SettingsUi(HomeStart.Artists, FileNaming.Title, 3, CacheSize.Large, Preload.Never), vm.state.value)
    }

    @Test fun state_is_null_until_the_stored_settings_are_read() = runTest {
        val gate = CompletableDeferred<Unit>()
        val vm = viewModel(LocalSettings(GatedDataStore(gate)))
        assertNull(vm.state.value)

        gate.complete(Unit)
        assertEquals(SettingsUi(HomeStart.LastUsed, FileNaming.ArtistIdTitle, 2, CacheSize.Medium, Preload.Always), vm.state.value)
    }

    @Test fun a_choice_is_written_to_the_store() = runTest {
        val settings = LocalSettings(MemoryDataStore())
        val vm = viewModel(settings)
        vm.setHomeStart(HomeStart.Following)
        vm.setFileNaming(FileNaming.ArtistId)
        vm.setParallelDownloads(1)
        vm.setCacheSize(CacheSize.Small)
        vm.setPreload(Preload.WifiOnly)
        assertEquals(HomeStart.Following, settings.homeStart.first())
        assertEquals(FileNaming.ArtistId, settings.fileNaming.first())
        assertEquals(1, settings.parallelDownloads.first())
        assertEquals(CacheSize.Small, settings.cacheSize.first())
        assertEquals(Preload.WifiOnly, settings.preload.first())
        assertEquals(SettingsUi(HomeStart.Following, FileNaming.ArtistId, 1, CacheSize.Small, Preload.WifiOnly), vm.state.value)
    }

    @Test fun the_restart_note_shows_only_when_the_size_differs() {
        val vm = viewModel(LocalSettings(MemoryDataStore()), startedCacheSize = CacheSize.Medium)
        assertFalse(vm.cacheAppliesAtNextStart(CacheSize.Medium))
        assertTrue(vm.cacheAppliesAtNextStart(CacheSize.Large))
        assertTrue(vm.cacheAppliesAtNextStart(CacheSize.Small))
    }

    @Test fun clear_is_unavailable_while_a_job_is_active() {
        val jobs = MutableStateFlow(listOf(job(1, JobState.Done), job(2, JobState.Paused), job(3, JobState.Failed)))
        var cleared = 0
        val vm = viewModel(LocalSettings(MemoryDataStore()), jobs = jobs, clear = { cleared++ })
        assertTrue(vm.canClearCache.value)

        jobs.value += job(4, JobState.Waiting)
        assertFalse(vm.canClearCache.value)
        vm.clearCache()
        assertEquals(0, cleared)

        jobs.value = jobs.value.dropLast(1) + job(4, JobState.Downloading)
        assertFalse(vm.canClearCache.value)

        jobs.value = jobs.value.dropLast(1) + job(4, JobState.Done)
        assertTrue(vm.canClearCache.value)
        vm.clearCache()
        assertEquals(1, cleared)
    }

    @Test fun the_use_is_read_again_after_a_clear() = runTest {
        var use = 183L shl 20
        val messages = Messages()
        val vm = viewModel(LocalSettings(MemoryDataStore()), use = { use }, clear = { use = 4096 }, messages = messages)
        assertNull(vm.cacheUse.value)

        vm.refreshCacheUse()
        assertEquals(183L shl 20, vm.cacheUse.value)

        vm.clearCache()
        assertEquals(4096L, vm.cacheUse.value)
        assertEquals("Cache cleared", messages.events.first())
    }

    @Test fun a_failed_clear_says_so_and_reads_the_use_again() = runTest {
        var use = 183L shl 20
        val messages = Messages()
        val clear: suspend () -> Unit = {
            use = 100L shl 20
            throw IOException("disk")
        }
        val vm = viewModel(LocalSettings(MemoryDataStore()), use = { use }, clear = clear, messages = messages)

        vm.clearCache()

        assertEquals("Couldn't clear the cache", messages.events.first())
        assertEquals(100L shl 20, vm.cacheUse.value)
    }

    @Test fun the_update_interval_is_shown_and_stored() = runTest {
        val settings = LocalSettings(MemoryDataStore())
        val vm = viewModel(settings)
        assertEquals(UpdateInterval.Daily, vm.updateInterval.value)
        vm.setUpdateInterval(UpdateInterval.Weekly)
        assertEquals(UpdateInterval.Weekly, settings.updateInterval.first())
        assertEquals(UpdateInterval.Weekly, vm.updateInterval.value)
    }

    @Test fun the_animation_format_is_shown_and_stored() = runTest {
        val settings = LocalSettings(MemoryDataStore())
        val vm = viewModel(settings)
        assertEquals(AnimationFormat.Mp4, vm.animationFormat.value)
        vm.setAnimationFormat(AnimationFormat.Mp4OriginalSize)
        assertEquals(AnimationFormat.Mp4OriginalSize, settings.animationFormat.first())
        assertEquals(AnimationFormat.Mp4OriginalSize, vm.animationFormat.value)
    }

    @Test fun only_original_size_has_a_note() {
        assertNull(animationFormatNote(AnimationFormat.Mp4))
        assertEquals("Larger animations are fetched frame by frame", animationFormatNote(AnimationFormat.Mp4OriginalSize))
        assertEquals(listOf("MP4", "MP4, original size"), AnimationFormat.entries.map { it.label })
    }

    private fun viewModel(
        settings: LocalSettings,
        startedCacheSize: CacheSize = CacheSize.Medium,
        jobs: StateFlow<List<JobWithPages>> = MutableStateFlow(emptyList()),
        use: suspend () -> Long = { 0 },
        clear: suspend () -> Unit = {},
        messages: Messages = Messages(),
    ) = SettingsViewModel(settings, startedCacheSize, jobs, use, clear, messages)

    private fun job(id: Long, state: JobState) = JobWithPages(
        JobRow(
            id = id,
            workId = id,
            title = "Title $id",
            artistName = "Artist $id",
            thumbUrl = "",
            pageCount = 1,
            state = state,
            error = null,
        ),
        emptyList(),
    )
}

private class GatedDataStore(private val gate: CompletableDeferred<Unit>) : DataStore<Preferences> {
    private val memory = MemoryDataStore()

    override val data: Flow<Preferences> = flow {
        gate.await()
        emitAll(memory.data)
    }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        memory.updateData(transform)
}
