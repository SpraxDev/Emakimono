package dev.sprax.emakimono.ui

import androidx.lifecycle.ViewModel
import dev.sprax.emakimono.PixivLink
import dev.sprax.emakimono.data.api.ApiError
import dev.sprax.emakimono.data.api.WorkResult
import dev.sprax.emakimono.data.api.formatWait
import dev.sprax.emakimono.data.api.toApiError
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.ui.common.Messages
import dev.sprax.emakimono.ui.common.OneWorkFeeds
import dev.sprax.emakimono.ui.common.message
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class LinkOpener(
    work: suspend (Long) -> WorkResult,
    store: EntityStore,
    feeds: FeedRegistry,
    private val messages: Messages,
) : ViewModel() {
    private val workFeeds = OneWorkFeeds(work, store, feeds)
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    suspend fun open(link: PixivLink): Destination? = when (link) {
        is PixivLink.User -> Profile(link.id)
        is PixivLink.Work -> openWork(link.id)
    }

    private suspend fun openWork(workId: Long): Viewer? = try {
        _loading.value = workFeeds.needsLoad(workId)
        Viewer(workFeeds.keyFor(workId), workId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.show("Couldn't open the link: ${e.toApiError().reason()}")
        null
    } finally {
        _loading.value = false
    }

    override fun onCleared() = workFeeds.releaseAll()
}

private fun ApiError.reason(): String {
    if (this !is ApiError.RateLimited) return message()
    val wait = retryAfterSeconds?.takeIf { it > 0 }?.let(::formatWait)
    return "Pixiv is limiting requests, try again ${wait?.let { "in $it" } ?: "later"}"
}
