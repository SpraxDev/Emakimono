package dev.sprax.emakimono.data.feed

import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.model.WorkType
import dev.sprax.emakimono.data.store.EntityStore

private const val MAX_ARTISTS = 50
private const val FRESH_FOR_MS = 10 * 60 * 1000L

// One list of an artist's works for the viewer's "More from" and the profile, kept while the app runs.
class ArtistFeeds(
    private val store: EntityStore,
    private val firstPage: suspend (userId: Long) -> WorkPageResult,
    private val next: suspend (String) -> WorkPageResult,
    private val awaitGate: suspend () -> Unit,
    private val now: () -> Long,
) {
    private class Entry {
        lateinit var feed: Feed
        var loadedAtMs: Long? = null
        var newestKnownId = 0L
    }

    private val entries = object : LinkedHashMap<Long, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Entry>) = size > MAX_ARTISTS
    }

    fun feed(userId: Long): Feed = entry(userId).feed

    suspend fun refreshIfStale(userId: Long) {
        val entry = entry(userId)
        if (entry.feed.state.value.refresh == LoadState.Loading || !isStale(userId, entry)) return
        entry.feed.refresh()
    }

    @Synchronized
    fun clear() = entries.clear()

    @Synchronized
    private fun entry(userId: Long): Entry = entries.getOrPut(userId) {
        Entry().also { entry -> entry.feed = Feed(store, { load(userId, entry) }, next, awaitGate) }
    }

    private suspend fun load(userId: Long, entry: Entry): WorkPageResult {
        val page = firstPage(userId)
        entry.loadedAtMs = now()
        entry.newestKnownId = maxOf(page.works.maxOfOrNull { it.id } ?: 0, newestStoredId(userId))
        return page
    }

    // A work the list has not seen, met in another feed, means the artist posted since.
    private fun isStale(userId: Long, entry: Entry): Boolean {
        val loadedAt = entry.loadedAtMs ?: return true
        return now() - loadedAt >= FRESH_FOR_MS || newestStoredId(userId) > entry.newestKnownId
    }

    private fun newestStoredId(userId: Long): Long =
        store.works.value.values.filter { it.userId == userId && it.type != WorkType.Manga }.maxOfOrNull { it.id } ?: 0
}
