package dev.sprax.emakimono.ui.common

import dev.sprax.emakimono.data.api.WorkResult
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.store.EntityStore

class OneWorkFeeds(
    private val loadWork: suspend (Long) -> WorkResult,
    private val store: EntityStore,
    feeds: FeedRegistry,
) {
    private val keys = FixedFeedKeys(store, feeds)

    fun needsLoad(workId: Long): Boolean = workId !in store.works.value

    suspend fun keyFor(workId: Long): String {
        if (needsLoad(workId)) {
            val result = loadWork(workId)
            store.merge(listOf(result.work), listOf(result.user))
        }
        return keys.keyFor(OPENED_WORK, listOf(workId))
    }

    fun releaseAll() = keys.releaseAll()

    private companion object {
        const val OPENED_WORK = "opened"
    }
}
