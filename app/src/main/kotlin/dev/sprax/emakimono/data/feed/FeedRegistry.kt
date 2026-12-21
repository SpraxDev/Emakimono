package dev.sprax.emakimono.data.feed

import java.util.UUID

class FeedRegistry {
    private val feeds = mutableMapOf<String, Feed>()
    private val prefix = UUID.randomUUID().toString()
    private var nextKey = 0L

    @Synchronized
    fun register(feed: Feed): String = "feed-$prefix-${nextKey++}".also { feeds[it] = feed }

    @Synchronized
    fun get(key: String): Feed? = feeds[key]

    @Synchronized
    fun release(key: String) {
        feeds.remove(key)
    }

    @Synchronized
    fun clear() = feeds.clear()
}
