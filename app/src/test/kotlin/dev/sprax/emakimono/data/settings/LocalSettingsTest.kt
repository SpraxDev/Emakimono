package dev.sprax.emakimono.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalSettingsTest {
    @get:Rule val folder = TemporaryFolder()

    private val dataStore by lazy {
        PreferenceDataStoreFactory.create(produceFile = { folder.root.resolve("settings.preferences_pb") })
    }

    private fun settings() = LocalSettings(dataStore)

    @Test fun recent_searches_are_newest_first_without_duplicates_and_capped_at_20() = runTest {
        val settings = settings()
        assertEquals(emptyList<String>(), settings.recentSearches.first())
        settings.addRecentSearch("land")
        settings.addRecentSearch("sea")
        settings.addRecentSearch("Land")
        assertEquals(listOf("Land", "sea"), settings.recentSearches.first())

        repeat(25) { settings.addRecentSearch("word $it") }
        val recent = settings.recentSearches.first()
        assertEquals(20, recent.size)
        assertEquals("word 24", recent.first())
        assertEquals("word 5", recent.last())

        settings.removeRecentSearch("word 24")
        assertEquals("word 23", settings.recentSearches.first().first())
    }

    @Test fun last_home_tab_round_trips() = runTest {
        val settings = settings()
        assertEquals(0, settings.lastHomeTab.first())
        settings.setLastHomeTab(2)
        assertEquals(2, settings.lastHomeTab.first())
    }

    @Test fun corrupt_recent_searches_read_as_empty() = runTest {
        dataStore.edit { it[stringPreferencesKey("recent_searches")] = "not json" }
        val settings = settings()
        assertEquals(emptyList<String>(), settings.recentSearches.first())
        settings.addRecentSearch("sea")
        assertEquals(listOf("sea"), settings.recentSearches.first())
    }

    @Test fun clear_recent_searches_empties_the_list() = runTest {
        val settings = settings()
        settings.addRecentSearch("land")
        settings.addRecentSearch("sea")
        settings.setLastHomeTab(2)
        settings.clearRecentSearches()
        assertEquals(emptyList<String>(), settings.recentSearches.first())
        assertEquals(2, settings.lastHomeTab.first())
    }

    @Test fun a_failed_write_is_dropped() = runTest {
        val settings = LocalSettings(FailingDataStore())
        settings.setLastHomeTab(2)
        settings.addRecentSearch("sea")
        settings.removeRecentSearch("sea")
        settings.clearRecentSearches()
        settings.setPrivateFollows(setOf(1L))
        settings.setPrivateLikes(setOf(1L))
    }

    @Test fun a_failed_read_yields_defaults() = runTest {
        val settings = LocalSettings(FailingDataStore())
        assertEquals(0, settings.lastHomeTab.first())
        assertEquals(emptyList<String>(), settings.recentSearches.first())
        assertEquals(false, settings.notificationAsked())
        assertEquals(HomeStart.LastUsed, settings.homeStart.first())
        assertEquals(2, settings.parallelDownloads.first())
        assertEquals(emptySet<Long>(), settings.privateFollows())
        assertEquals(emptySet<Long>(), settings.privateLikes())
        settings.setNotificationAsked()
        settings.setParallelDownloads(3)
    }

    @Test fun notification_asked_round_trips() = runTest {
        val settings = settings()
        assertEquals(false, settings.notificationAsked())
        settings.setNotificationAsked()
        assertEquals(true, settings.notificationAsked())
    }

    @Test fun defaults_when_nothing_is_stored() = runTest {
        val settings = settings()
        assertEquals(HomeStart.LastUsed, settings.homeStart.first())
        assertEquals(FileNaming.ArtistIdTitle, settings.fileNaming.first())
        assertEquals(2, settings.parallelDownloads.first())
        assertEquals(CacheSize.Medium, settings.cacheSize.first())
        assertEquals(Preload.Always, settings.preload.first())
    }

    @Test fun each_setting_round_trips() = runTest {
        val settings = settings()
        settings.setHomeStart(HomeStart.Rankings)
        settings.setFileNaming(FileNaming.Id)
        settings.setParallelDownloads(4)
        settings.setCacheSize(CacheSize.Huge)
        settings.setPreload(Preload.WifiOnly)
        val reread = settings()
        assertEquals(HomeStart.Rankings, reread.homeStart.first())
        assertEquals(FileNaming.Id, reread.fileNaming.first())
        assertEquals(4, reread.parallelDownloads.first())
        assertEquals(CacheSize.Huge, reread.cacheSize.first())
        assertEquals(Preload.WifiOnly, reread.preload.first())
    }

    @Test fun update_check_values_default_and_round_trip() = runTest {
        val settings = settings()
        assertEquals(UpdateInterval.Daily, settings.updateInterval.first())
        assertEquals(null, settings.updateLastAttempt.first())
        assertFalse(settings.updateLastFailed.first())
        assertEquals(null, settings.updateFound.first())
        assertEquals(null, settings.updateSeen.first())
        settings.setUpdateInterval(UpdateInterval.Weekly)
        settings.setUpdateLastAttempt(1234L)
        settings.setUpdateLastFailed(true)
        settings.setUpdateFound("0.2.0")
        settings.setUpdateSeen("0.2.0")
        val reread = settings()
        assertEquals(UpdateInterval.Weekly, reread.updateInterval.first())
        assertEquals(1234L, reread.updateLastAttempt.first())
        assertTrue(reread.updateLastFailed.first())
        assertEquals("0.2.0", reread.updateFound.first())
        assertEquals("0.2.0", reread.updateSeen.first())
    }

    @Test fun the_values_read_at_start_are_the_stored_ones() = runTest {
        assertEquals(StartSettings(2, FileNaming.ArtistIdTitle, CacheSize.Medium, emptySet(), emptySet()), settings().atStart())
        settings().setParallelDownloads(4)
        settings().setFileNaming(FileNaming.Id)
        settings().setCacheSize(CacheSize.Small)
        settings().setPrivateFollows(setOf(7L))
        settings().setPrivateLikes(setOf(8L))
        assertEquals(StartSettings(4, FileNaming.Id, CacheSize.Small, setOf(7L), setOf(8L)), settings().atStart())
    }

    @Test fun private_follows_round_trip_and_an_empty_set_removes_the_key() = runTest {
        assertEquals(emptySet<Long>(), settings().privateFollows())
        settings().setPrivateFollows(setOf(95934181L, 12L))
        assertEquals(setOf(95934181L, 12L), settings().privateFollows())
        settings().setPrivateFollows(emptySet())
        assertEquals(emptySet<Long>(), settings().privateFollows())
        assertEquals(false, stringSetPreferencesKey("private_follows") in dataStore.data.first())
    }

    @Test fun private_likes_round_trip_and_an_empty_set_removes_the_key() = runTest {
        assertEquals(emptySet<Long>(), settings().privateLikes())
        settings().setPrivateLikes(setOf(152913197L, 12L))
        assertEquals(setOf(152913197L, 12L), settings().privateLikes())
        settings().setPrivateLikes(emptySet())
        assertEquals(emptySet<Long>(), settings().privateLikes())
        assertEquals(false, stringSetPreferencesKey("private_likes") in dataStore.data.first())
    }

    @Test fun unparsable_private_likes_are_dropped() = runTest {
        dataStore.edit { it[stringSetPreferencesKey("private_likes")] = setOf("12", "x", "", "3") }
        assertEquals(setOf(12L, 3L), settings().privateLikes())
    }

    @Test fun unparsable_private_follows_are_dropped() = runTest {
        dataStore.edit { it[stringSetPreferencesKey("private_follows")] = setOf("12", "x", "", "-", "99999999999999999999", "3") }
        assertEquals(setOf(12L, 3L), settings().privateFollows())
    }

    @Test fun an_unknown_enum_name_reads_as_the_default() = runTest {
        dataStore.edit {
            it[stringPreferencesKey("file_naming")] = "Bogus"
            it[stringPreferencesKey("home_start")] = "Bogus"
            it[stringPreferencesKey("cache_size")] = "Bogus"
            it[stringPreferencesKey("preload")] = "Bogus"
        }
        val settings = settings()
        assertEquals(FileNaming.ArtistIdTitle, settings.fileNaming.first())
        assertEquals(HomeStart.LastUsed, settings.homeStart.first())
        assertEquals(CacheSize.Medium, settings.cacheSize.first())
        assertEquals(Preload.Always, settings.preload.first())
    }

    @Test fun animation_format_defaults_to_mp4_round_trips_and_reads_an_unknown_value_as_mp4() = runTest {
        val settings = settings()
        assertEquals(AnimationFormat.Mp4, settings.animationFormat.first())

        settings.setAnimationFormat(AnimationFormat.Mp4OriginalSize)
        assertEquals(AnimationFormat.Mp4OriginalSize, settings.animationFormat.first())
        assertEquals("Mp4OriginalSize", dataStore.data.first()[stringPreferencesKey("animation_format")])

        dataStore.edit { it[stringPreferencesKey("animation_format")] = "Gif" }
        assertEquals(AnimationFormat.Mp4, settings.animationFormat.first())
    }

    @Test fun parallel_downloads_outside_1_to_4_reads_as_2() = runTest {
        val settings = settings()
        dataStore.edit { it[intPreferencesKey("parallel_downloads")] = 9 }
        assertEquals(2, settings.parallelDownloads.first())
        dataStore.edit { it[intPreferencesKey("parallel_downloads")] = 0 }
        assertEquals(2, settings.parallelDownloads.first())
    }
}

private class FailingDataStore : DataStore<Preferences> {
    override val data: Flow<Preferences> = flow { throw IOException("disk") }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        throw IOException("disk")
}
