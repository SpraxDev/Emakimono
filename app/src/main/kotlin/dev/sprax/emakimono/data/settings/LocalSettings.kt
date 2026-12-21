package dev.sprax.emakimono.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private const val MAX_RECENT_SEARCHES = 20
private const val DEFAULT_PARALLEL_DOWNLOADS = 2

class LocalSettings(private val dataStore: DataStore<Preferences>) {
    private val lastHomeTabKey = intPreferencesKey("last_home_tab")
    private val recentSearchesKey = stringPreferencesKey("recent_searches")
    private val notificationAskedKey = booleanPreferencesKey("notification_asked")
    private val homeStartKey = stringPreferencesKey("home_start")
    private val fileNamingKey = stringPreferencesKey("file_naming")
    private val parallelDownloadsKey = intPreferencesKey("parallel_downloads")
    private val cacheSizeKey = stringPreferencesKey("cache_size")
    private val preloadKey = stringPreferencesKey("preload")
    private val animationFormatKey = stringPreferencesKey("animation_format")
    private val privateFollowsKey = stringSetPreferencesKey("private_follows")
    private val privateLikesKey = stringSetPreferencesKey("private_likes")
    private val updateIntervalKey = stringPreferencesKey("update_interval")
    private val updateLastAttemptKey = longPreferencesKey("update_last_attempt")
    private val updateLastFailedKey = booleanPreferencesKey("update_last_failed")
    private val updateFoundKey = stringPreferencesKey("update_found")
    private val updateSeenKey = stringPreferencesKey("update_seen")

    private val data: Flow<Preferences> =
        dataStore.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }

    val lastHomeTab: Flow<Int> = data.map { it[lastHomeTabKey] ?: 0 }

    val recentSearches: Flow<List<String>> = data.map { it.recentSearches() }

    val homeStart: Flow<HomeStart> = data.map { it.enum(homeStartKey, HomeStart.LastUsed) }

    val fileNaming: Flow<FileNaming> = data.map { it.enum(fileNamingKey, FileNaming.ArtistIdTitle) }

    val parallelDownloads: Flow<Int> = data.map { prefs ->
        prefs[parallelDownloadsKey]?.takeIf { it in 1..4 } ?: DEFAULT_PARALLEL_DOWNLOADS
    }

    val cacheSize: Flow<CacheSize> = data.map { it.enum(cacheSizeKey, CacheSize.Medium) }

    val preload: Flow<Preload> = data.map { it.enum(preloadKey, Preload.Always) }

    val animationFormat: Flow<AnimationFormat> = data.map { it.enum(animationFormatKey, AnimationFormat.Mp4) }

    val updateInterval: Flow<UpdateInterval> = data.map { it.enum(updateIntervalKey, UpdateInterval.Daily) }

    val updateLastAttempt: Flow<Long?> = data.map { it[updateLastAttemptKey] }

    val updateLastFailed: Flow<Boolean> = data.map { it[updateLastFailedKey] ?: false }

    val updateFound: Flow<String?> = data.map { it[updateFoundKey] }

    val updateSeen: Flow<String?> = data.map { it[updateSeenKey] }

    suspend fun atStart(): StartSettings =
        StartSettings(parallelDownloads.first(), fileNaming.first(), cacheSize.first(), privateFollows(), privateLikes())

    suspend fun setHomeStart(v: HomeStart) = edit { it[homeStartKey] = v.name }

    suspend fun setFileNaming(v: FileNaming) = edit { it[fileNamingKey] = v.name }

    suspend fun setParallelDownloads(v: Int) = edit { it[parallelDownloadsKey] = v }

    suspend fun setCacheSize(v: CacheSize) = edit { it[cacheSizeKey] = v.name }

    suspend fun setPreload(v: Preload) = edit { it[preloadKey] = v.name }

    suspend fun setAnimationFormat(v: AnimationFormat) = edit { it[animationFormatKey] = v.name }

    suspend fun setUpdateInterval(v: UpdateInterval) = edit { it[updateIntervalKey] = v.name }

    suspend fun setUpdateLastAttempt(time: Long) = edit { it[updateLastAttemptKey] = time }

    suspend fun setUpdateLastFailed(failed: Boolean) = edit { it[updateLastFailedKey] = failed }

    suspend fun setUpdateFound(version: String) = edit { it[updateFoundKey] = version }

    suspend fun setUpdateSeen(version: String) = edit { it[updateSeenKey] = version }

    suspend fun privateFollows(): Set<Long> =
        data.first()[privateFollowsKey].orEmpty().mapNotNullTo(mutableSetOf()) { it.toLongOrNull() }

    suspend fun setPrivateFollows(ids: Set<Long>) = edit { prefs ->
        if (ids.isEmpty()) prefs.remove(privateFollowsKey) else prefs[privateFollowsKey] = ids.mapTo(mutableSetOf()) { "$it" }
    }

    suspend fun privateLikes(): Set<Long> =
        data.first()[privateLikesKey].orEmpty().mapNotNullTo(mutableSetOf()) { it.toLongOrNull() }

    suspend fun setPrivateLikes(ids: Set<Long>) = edit { prefs ->
        if (ids.isEmpty()) prefs.remove(privateLikesKey) else prefs[privateLikesKey] = ids.mapTo(mutableSetOf()) { "$it" }
    }

    suspend fun notificationAsked(): Boolean = data.first()[notificationAskedKey] ?: false

    suspend fun setNotificationAsked() = edit { it[notificationAskedKey] = true }

    suspend fun setLastHomeTab(index: Int) = edit { it[lastHomeTabKey] = index }

    suspend fun addRecentSearch(word: String) = editRecentSearches { recent ->
        (listOf(word) + recent.filterNot { it.equals(word, ignoreCase = true) }).take(MAX_RECENT_SEARCHES)
    }

    suspend fun removeRecentSearch(word: String) = editRecentSearches { recent -> recent - word }

    suspend fun clearRecentSearches() = edit { it.remove(recentSearchesKey) }

    private suspend fun editRecentSearches(change: (List<String>) -> List<String>) = edit { prefs ->
        prefs[recentSearchesKey] = Json.encodeToString(change(prefs.recentSearches()))
    }

    private suspend fun edit(change: (MutablePreferences) -> Unit) {
        try {
            dataStore.edit(change)
        } catch (_: IOException) {
        }
    }

    private inline fun <reified T : Enum<T>> Preferences.enum(key: Preferences.Key<String>, default: T): T =
        enumValues<T>().firstOrNull { it.name == this[key] } ?: default

    private fun Preferences.recentSearches(): List<String> {
        val stored = this[recentSearchesKey] ?: return emptyList()
        return try {
            Json.decodeFromString<List<String>>(stored)
        } catch (_: SerializationException) {
            emptyList()
        }
    }
}
