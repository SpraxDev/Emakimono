package dev.sprax.emakimono.auth

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TokenStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: TokenStore

    @Before fun setUp() {
        dataStore = PreferenceDataStoreFactory.create(produceFile = { folder.newFile("session.preferences_pb") })
        store = TokenStore(dataStore)
    }

    @Test fun starts_empty() = runTest { assertNull(store.session.first()) }

    @Test fun save_then_read() = runTest {
        store.save(Session(7, "name", "a", "r", 5_000))
        assertEquals(Session(7, "name", "a", "r", 5_000), store.session.first())
    }

    @Test fun save_overwrites_tokens_for_same_user() = runTest {
        store.save(Session(7, "name", "a", "r", 5_000))
        store.save(Session(7, "name", "a2", "r", 5_000))
        assertEquals("a2", store.session.first()!!.accessToken)
    }

    @Test fun clear_removes_session() = runTest {
        store.save(Session(7, "name", "a", "r", 5_000))
        store.clear()
        assertNull(store.session.first())
    }

    @Test fun stored_session_without_expiry_reads_as_expired() = runTest {
        dataStore.edit { prefs ->
            prefs[longPreferencesKey("active_user_id")] = 7
            prefs[stringPreferencesKey("user_name_7")] = "name"
            prefs[stringPreferencesKey("access_token_7")] = "a"
            prefs[stringPreferencesKey("refresh_token_7")] = "r"
        }
        assertEquals(Session(7, "name", "a", "r", 0), store.session.first())
    }

    @Test fun survives_a_new_store_instance_on_the_same_file() = runTest {
        store.save(Session(7, "name", "a", "r", 5_000))
        assertEquals(Session(7, "name", "a", "r", 5_000), TokenStore(dataStore).session.first())
    }

    @Test fun premium_flag_round_trips() = runTest {
        store.save(Session(7, "name", "a", "r", 5_000, isPremium = true))
        assertEquals(true, store.session.first()!!.isPremium)
    }

    @Test fun session_saved_without_premium_flag_restores_as_free() = runTest {
        dataStore.edit { prefs ->
            prefs[longPreferencesKey("active_user_id")] = 7
            prefs[stringPreferencesKey("user_name_7")] = "name"
            prefs[stringPreferencesKey("access_token_7")] = "a"
            prefs[stringPreferencesKey("refresh_token_7")] = "r"
            prefs[longPreferencesKey("expires_at_7")] = 5_000
        }
        assertEquals(false, store.session.first()!!.isPremium)
    }

    @Test fun clear_forgets_the_premium_flag() = runTest {
        store.save(Session(7, "name", "a", "r", 5_000, isPremium = true))
        store.clear()
        store.save(Session(7, "name", "a", "r", 5_000))
        assertEquals(false, store.session.first()!!.isPremium)
    }
}
