package dev.sprax.emakimono.data.store

import dev.sprax.emakimono.data.api.ApiError
import dev.sprax.emakimono.data.api.AppApi
import dev.sprax.emakimono.data.api.formatWait
import dev.sprax.emakimono.data.api.toApiError
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.ui.common.Messages
import dev.sprax.emakimono.ui.common.message
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class Mutations(
    private val store: EntityStore,
    private val api: AppApi,
    private val messages: Messages,
    scope: CoroutineScope,
    private val rateLimitWait: () -> String? = { null },
) {
    private data class Like(val liked: Boolean, val private: Boolean?)

    private data class Follow(val followed: Boolean, val private: Boolean?)

    private data class Watch(val watched: Boolean?)

    private val likeMarks = ConfirmedMarks(store::isPrivateLike, ::markPrivateLike)

    private val followMarks = ConfirmedMarks(store::isPrivateFollow, ::markPrivateFollow)

    private val likes = Reconciler<Like>(
        scope,
        current = { id -> store.works.value[id]?.let { Like(it.isBookmarked, null) } },
        apply = { id, like ->
            store.updateWork(id) { it.withLiked(like.liked) }
            if (like.private == true) markPrivateLike(id, true)
        },
        pin = { id, pinned ->
            store.pinLike(id, pinned)
            likeMarks.track(id, pinned)
        },
        send = { id, like -> sendLike(id, like) },
        reportFailure = { id, like, error -> report(error, likeFailure(id, like.liked)) },
    )

    private val follows = Reconciler<Follow>(
        scope,
        current = { id -> store.users.value[id]?.let { Follow(it.isFollowed, null) } },
        apply = { id, follow ->
            store.updateUser(id) { it.copy(isFollowed = follow.followed) }
            if (follow.private == true) markPrivateFollow(id, true)
        },
        pin = { id, pinned ->
            store.pinFollow(id, pinned)
            followMarks.track(id, pinned)
        },
        send = { id, follow -> sendFollow(id, follow) },
        reportFailure = { id, follow, error -> report(error, followFailure(id, follow.followed)) },
    )

    private val watches = Reconciler<Watch>(
        scope,
        current = { id -> store.series.value[id]?.let { Watch(it.watched) } },
        apply = { id, watch -> store.updateSeries(id) { it.copy(watched = watch.watched) } },
        pin = store::pinWatch,
        send = { id, watch -> if (watch.watched == true) api.watch(id) else api.unwatch(id) },
        reportFailure = { id, watch, error -> report(error, watchFailure(id, watch.watched == true)) },
    )

    fun setLiked(workId: Long, liked: Boolean, private: Boolean = false) =
        likes.set(workId, Like(liked, private.takeIf { liked }))

    fun toggleLike(workId: Long) {
        val work = store.works.value[workId] ?: return
        val private = !work.isBookmarked && store.isPrivateLike(workId)
        setLiked(workId, !work.isBookmarked, private)
        if (private) messages.show("Liked privately, as before")
    }

    fun setFollowed(userId: Long, followed: Boolean, private: Boolean = false) =
        follows.set(userId, Follow(followed, private.takeIf { followed }))

    fun toggleFollow(userId: Long) {
        val user = store.users.value[userId] ?: return
        val private = !user.isFollowed && store.isPrivateFollow(userId)
        setFollowed(userId, !user.isFollowed, private)
        if (private) messages.show("Followed privately, as before")
    }

    fun listedLikes(workIds: Collection<Long>, private: Boolean) {
        store.markPrivateLikes(workIds, private)
        workIds.forEach { likeMarks.confirm(it, private) }
    }

    fun listedFollows(userIds: Collection<Long>, private: Boolean) {
        store.markPrivateFollows(userIds, private)
        userIds.forEach { followMarks.confirm(it, private) }
    }

    fun setWatched(seriesId: Long, watched: Boolean) = watches.set(seriesId, Watch(watched))

    fun toggleWatch(seriesId: Long) {
        val series = store.series.value[seriesId] ?: return
        setWatched(seriesId, series.watched != true)
    }

    private suspend fun sendLike(workId: Long, like: Like) {
        if (!like.liked) return api.unlike(workId)
        api.like(workId, like.private == true)
        likeMarks.confirm(workId, like.private == true)
    }

    private suspend fun sendFollow(userId: Long, follow: Follow) {
        if (!follow.followed) return api.unfollow(userId)
        api.follow(userId, follow.private == true)
        followMarks.confirm(userId, follow.private == true)
    }

    private fun markPrivateLike(workId: Long, private: Boolean) {
        if (workId in store.works.value) store.markPrivateLikes(listOf(workId), private)
    }

    private fun markPrivateFollow(userId: Long, private: Boolean) {
        if (userId in store.users.value) store.markPrivateFollows(listOf(userId), private)
    }

    private fun likeFailure(workId: Long, liked: Boolean): String? {
        val title = store.works.value[workId]?.title ?: return null
        return if (liked) "Couldn't like $title" else "Couldn't remove like from $title"
    }

    private fun followFailure(userId: Long, followed: Boolean): String? {
        val name = store.users.value[userId]?.name ?: return null
        return if (followed) "Couldn't follow $name" else "Couldn't unfollow $name"
    }

    private fun watchFailure(seriesId: Long, watched: Boolean): String? {
        val title = store.series.value[seriesId]?.title ?: return null
        return if (watched) "Couldn't watch $title" else "Couldn't unwatch $title"
    }

    private fun report(error: ApiError, failure: String?) {
        if (failure == null) return
        messages.show(if (error is ApiError.RateLimited) rateLimitedText(error) else "$failure: ${error.message()}")
    }

    private fun rateLimitedText(error: ApiError.RateLimited): String {
        val wait = rateLimitWait() ?: error.retryAfterSeconds?.takeIf { it > 0 }?.let(::formatWait)
        return "Pixiv is limiting requests, try again ${wait?.let { "in $it" } ?: "later"}"
    }
}

private fun Work.withLiked(liked: Boolean): Work = when {
    isBookmarked == liked -> this
    liked -> copy(isBookmarked = true, totalBookmarks = totalBookmarks + 1)
    else -> copy(isBookmarked = false, totalBookmarks = (totalBookmarks - 1).coerceAtLeast(0))
}

/** The private mark Pixiv last confirmed while a change is pending; it is shown again when the change ends. */
private class ConfirmedMarks(private val isMarked: (Long) -> Boolean, private val mark: (Long, Boolean) -> Unit) {
    private val confirmed = ConcurrentHashMap<Long, Boolean>()

    fun track(id: Long, pending: Boolean) {
        if (pending) confirmed[id] = isMarked(id) else confirmed.remove(id)?.let { mark(id, it) }
    }

    fun confirm(id: Long, private: Boolean) {
        confirmed.computeIfPresent(id) { _, _ -> private }
    }
}

private class Reconciler<S>(
    private val scope: CoroutineScope,
    private val current: (Long) -> S?,
    private val apply: (Long, S) -> Unit,
    private val pin: (Long, Boolean) -> Unit,
    private val send: suspend (Long, S) -> Unit,
    private val reportFailure: (Long, S, ApiError) -> Unit,
) {
    private class Entry<S>(var confirmed: S, var desired: S, var inFlight: Boolean = false)

    private val entries = mutableMapOf<Long, Entry<S>>()

    fun set(id: Long, target: S) {
        val start = synchronized(this) {
            val entry = entries.getOrPut(id) { current(id)?.let { pin(id, true); Entry(it, it) } ?: return }
            entry.desired = target
            apply(id, target)
            startIfNeeded(id, entry)
        }
        if (start) scope.launch { sync(id) }
    }

    private fun startIfNeeded(id: Long, entry: Entry<S>): Boolean = when {
        entry.inFlight -> false
        entry.desired == entry.confirmed -> {
            remove(id)
            false
        }
        else -> {
            entry.inFlight = true
            true
        }
    }

    private suspend fun sync(id: Long) {
        while (true) {
            val target = synchronized(this) { nextTarget(id) } ?: return
            try {
                send(id, target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                rollBack(id)
                reportFailure(id, target, e.toApiError())
                return
            }
            synchronized(this) { entries.getValue(id).confirmed = target }
        }
    }

    private fun nextTarget(id: Long): S? {
        val entry = entries.getValue(id)
        if (entry.desired == entry.confirmed) {
            remove(id)
            return null
        }
        return entry.desired
    }

    private fun rollBack(id: Long) = synchronized(this) {
        val entry = entries.getValue(id)
        apply(id, entry.confirmed)
        remove(id)
    }

    private fun remove(id: Long) {
        entries.remove(id)
        pin(id, false)
    }
}
