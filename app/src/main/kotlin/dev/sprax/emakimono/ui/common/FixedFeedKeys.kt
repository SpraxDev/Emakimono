package dev.sprax.emakimono.ui.common

import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.fixedFeed
import dev.sprax.emakimono.data.store.EntityStore

class FixedFeedKeys(private val store: EntityStore, private val feeds: FeedRegistry) {
    private class Entry(val ids: List<Long>, val key: String)

    private val entries = mutableMapOf<Any, Entry>()

    fun keyFor(owner: Any, ids: List<Long>): String {
        val current = entries[owner]
        if (current?.ids == ids) return current.key
        current?.let { feeds.release(it.key) }
        return feeds.register(fixedFeed(store, ids)).also { entries[owner] = Entry(ids, it) }
    }

    fun releaseAll() {
        entries.values.forEach { feeds.release(it.key) }
        entries.clear()
    }
}
