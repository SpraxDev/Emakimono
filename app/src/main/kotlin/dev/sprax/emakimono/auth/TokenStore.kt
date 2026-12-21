package dev.sprax.emakimono.auth

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class TokenStore(private val dataStore: DataStore<Preferences>) {
    private val activeUserId = longPreferencesKey("active_user_id")

    val session: Flow<Session?> = dataStore.data.map { prefs ->
        val id = prefs[activeUserId] ?: return@map null
        Session(
            userId = id,
            userName = prefs[userNameKey(id)] ?: return@map null,
            accessToken = prefs[accessTokenKey(id)] ?: return@map null,
            refreshToken = prefs[refreshTokenKey(id)] ?: return@map null,
            expiresAtMillis = prefs[expiresAtKey(id)] ?: 0,
            isPremium = prefs[premiumKey(id)] ?: false,
        )
    }

    suspend fun save(session: Session) {
        dataStore.edit { prefs ->
            prefs[activeUserId] = session.userId
            prefs[userNameKey(session.userId)] = session.userName
            prefs[accessTokenKey(session.userId)] = session.accessToken
            prefs[refreshTokenKey(session.userId)] = session.refreshToken
            prefs[expiresAtKey(session.userId)] = session.expiresAtMillis
            prefs[premiumKey(session.userId)] = session.isPremium
        }
    }

    suspend fun clear() {
        dataStore.edit { prefs ->
            val id = prefs[activeUserId] ?: return@edit
            prefs.remove(userNameKey(id))
            prefs.remove(accessTokenKey(id))
            prefs.remove(refreshTokenKey(id))
            prefs.remove(expiresAtKey(id))
            prefs.remove(premiumKey(id))
            prefs.remove(activeUserId)
        }
    }

    private fun userNameKey(id: Long) = stringPreferencesKey("user_name_$id")
    private fun accessTokenKey(id: Long) = stringPreferencesKey("access_token_$id")
    private fun refreshTokenKey(id: Long) = stringPreferencesKey("refresh_token_$id")
    private fun expiresAtKey(id: Long) = longPreferencesKey("expires_at_$id")
    private fun premiumKey(id: Long) = booleanPreferencesKey("is_premium_$id")
}
