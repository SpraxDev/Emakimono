package dev.sprax.emakimono

import dev.sprax.emakimono.data.settings.LocalSettings
import dev.sprax.emakimono.data.settings.MemoryDataStore
import dev.sprax.emakimono.data.store.EntityStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PrivateFollowsWriteBackTest {
    @Test fun every_change_of_the_marks_is_stored_and_a_clear_empties_the_stored_set() = runTest(UnconfinedTestDispatcher()) {
        val settings = LocalSettings(MemoryDataStore())
        settings.setPrivateFollows(setOf(1L))
        val store = EntityStore(settings.privateFollows())
        val writeBack = backgroundScope.storePrivateFollows(store, settings)

        store.markPrivateFollows(listOf(2L), private = true)
        assertEquals(setOf(1L, 2L), settings.privateFollows())

        store.markPrivateFollows(listOf(1L), private = false)
        assertEquals(setOf(2L), settings.privateFollows())

        settings.setPrivateFollows(emptySet())
        store.markPrivateFollows(listOf(3L), private = true)
        store.clear()
        assertEquals(emptySet<Long>(), settings.privateFollows())
        writeBack.cancel()
    }
}
