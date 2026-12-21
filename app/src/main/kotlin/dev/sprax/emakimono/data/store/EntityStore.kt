package dev.sprax.emakimono.data.store

import dev.sprax.emakimono.data.model.Series
import dev.sprax.emakimono.data.model.User
import dev.sprax.emakimono.data.model.Work
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

class EntityStore(privateFollows: Set<Long> = emptySet(), privateLikes: Set<Long> = emptySet()) {
    private val _works = MutableStateFlow<Map<Long, Work>>(emptyMap())
    private val _users = MutableStateFlow<Map<Long, User>>(emptyMap())
    private val _series = MutableStateFlow<Map<Long, Series>>(emptyMap())
    private val _previews = MutableStateFlow<Map<Long, List<Long>>>(emptyMap())

    val works: StateFlow<Map<Long, Work>> = _works
    val users: StateFlow<Map<Long, User>> = _users
    val series: StateFlow<Map<Long, Series>> = _series
    val previews: StateFlow<Map<Long, List<Long>>> = _previews

    private val _privateFollows = MutableStateFlow(privateFollows)
    val privateFollows: StateFlow<Set<Long>> = _privateFollows

    private val _privateLikes = MutableStateFlow(privateLikes)
    val privateLikes: StateFlow<Set<Long>> = _privateLikes

    private val pinnedLikes = ConcurrentHashMap.newKeySet<Long>()
    private val pinnedFollows = ConcurrentHashMap.newKeySet<Long>()
    private val pinnedWatches = ConcurrentHashMap.newKeySet<Long>()

    fun merge(works: List<Work>, users: List<User>) {
        _works.update { current -> current + works.associate { it.id to keepPinnedLike(it, current[it.id]) } }
        _users.update { current -> current + users.associate { it.id to keepPinnedFollow(it, current[it.id]) } }
    }

    fun mergeSeries(series: List<Series>) {
        _series.update { current -> current + series.associate { it.id to keepKnownWatch(it, current[it.id]) } }
    }

    fun mergePreviews(previews: Map<Long, List<Long>>) {
        _previews.update { it + previews }
    }

    fun pinLike(workId: Long, pinned: Boolean) {
        if (pinned) pinnedLikes += workId else pinnedLikes -= workId
    }

    fun pinFollow(userId: Long, pinned: Boolean) {
        if (pinned) pinnedFollows += userId else pinnedFollows -= userId
    }

    fun pinWatch(seriesId: Long, pinned: Boolean) {
        if (pinned) pinnedWatches += seriesId else pinnedWatches -= seriesId
    }

    fun markPrivateLikes(workIds: Collection<Long>, private: Boolean) {
        _privateLikes.update { if (private) it + workIds else it - workIds.toSet() }
    }

    fun isPrivateLike(workId: Long): Boolean = workId in _privateLikes.value

    fun markPrivateFollows(userIds: Collection<Long>, private: Boolean) {
        _privateFollows.update { if (private) it + userIds else it - userIds.toSet() }
    }

    fun isPrivateFollow(userId: Long): Boolean = userId in _privateFollows.value

    fun updateWork(id: Long, change: (Work) -> Work) {
        _works.update { works -> works[id]?.let { works + (id to change(it)) } ?: works }
    }

    fun updateUser(id: Long, change: (User) -> User) {
        _users.update { users -> users[id]?.let { users + (id to change(it)) } ?: users }
    }

    fun updateSeries(id: Long, change: (Series) -> Series) {
        _series.update { series -> series[id]?.let { series + (id to change(it)) } ?: series }
    }

    fun clear() {
        _works.value = emptyMap()
        _users.value = emptyMap()
        _series.value = emptyMap()
        _previews.value = emptyMap()
        pinnedLikes.clear()
        pinnedFollows.clear()
        pinnedWatches.clear()
        _privateLikes.value = emptySet()
        _privateFollows.value = emptySet()
    }

    private fun keepPinnedLike(incoming: Work, current: Work?): Work =
        if (current == null || incoming.id !in pinnedLikes) incoming
        else incoming.copy(isBookmarked = current.isBookmarked, totalBookmarks = current.totalBookmarks)

    private fun keepPinnedFollow(incoming: User, current: User?): User =
        if (current == null || incoming.id !in pinnedFollows) incoming
        else incoming.copy(isFollowed = current.isFollowed)

    private fun keepKnownWatch(incoming: Series, current: Series?): Series =
        if (current == null || (incoming.watched != null && incoming.id !in pinnedWatches)) incoming
        else incoming.copy(watched = current.watched)
}
