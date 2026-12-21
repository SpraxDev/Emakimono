package dev.sprax.emakimono.data.feed

import dev.sprax.emakimono.data.api.ApiError
import dev.sprax.emakimono.data.api.toApiError
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class Pager<P>(
    private val first: suspend () -> P,
    private val next: suspend (String) -> P,
    private val awaitGate: suspend () -> Unit,
    private val merge: (P) -> Unit,
    private val idsOf: (P) -> List<Long>,
    private val nextUrlOf: (P) -> String?,
    private val hintsNewer: Boolean,
    initialIds: List<Long> = emptyList(),
) {
    private val fixed = initialIds.isNotEmpty()
    private val _state = MutableStateFlow(FeedState(ids = initialIds, endReached = fixed))
    val state: StateFlow<FeedState> = _state

    private val lock = Mutex()
    private var nextUrl: String? = null
    private var loaded = fixed

    suspend fun refresh() {
        if (fixed) return
        val before = _state.value.refresh
        _state.update { it.copy(refresh = LoadState.Loading) }
        try {
            lock.withLock { loadFirstPage() }
        } catch (e: CancellationException) {
            _state.update { it.copy(refresh = before) }
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(refresh = LoadState.Failed(e.toApiError())) }
        }
    }

    private suspend fun loadFirstPage() {
        // Another refresh that held the lock may have cleared Loading when it finished.
        _state.update { it.copy(refresh = LoadState.Loading) }
        val page = waitingOutRateLimits(awaitGate) { first() }
        merge(page)
        nextUrl = nextUrlOf(page)
        loaded = true
        _state.value = FeedState(
            ids = idsOf(page).distinct(),
            endReached = nextUrl == null,
        )
    }

    suspend fun loadMore() {
        if (!lock.tryLock()) return
        try {
            val url = nextUrl
            if (!loaded || url == null) return
            append(url)
        } finally {
            lock.unlock()
        }
    }

    private suspend fun append(url: String) {
        val before = _state.value.append
        _state.update { it.copy(append = LoadState.Loading) }
        try {
            val page = waitingOutRateLimits(awaitGate) { next(url) }
            merge(page)
            nextUrl = nextUrlOf(page)
            _state.update { it.withAppended(idsOf(page), nextUrl) }
        } catch (e: CancellationException) {
            _state.update { it.copy(append = before) }
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(append = LoadState.Failed(e.toApiError())) }
        }
    }

    private fun FeedState.withAppended(pageIds: List<Long>, nextUrl: String?): FeedState {
        val known = ids.toSet()
        val fresh = pageIds.distinct().filter { it !in known }
        val droppedAny = fresh.size < pageIds.size
        return copy(
            ids = ids + fresh,
            append = LoadState.Idle,
            endReached = nextUrl == null,
            hasNewerHint = hasNewerHint || (hintsNewer && droppedAny),
            stalled = fresh.isEmpty() && nextUrl != null,
        )
    }
}

suspend fun <T> waitingOutRateLimits(awaitGate: suspend () -> Unit, load: suspend () -> T): T {
    var pauseMillis = 0L
    while (true) {
        try {
            return load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.toApiError() !is ApiError.RateLimited) throw e
        }
        delay(pauseMillis)
        awaitGate()
        pauseMillis = (pauseMillis * 2).coerceIn(FIRST_RETRY_PAUSE_MILLIS, MAX_RETRY_PAUSE_MILLIS)
    }
}

private const val FIRST_RETRY_PAUSE_MILLIS = 1_000L
private const val MAX_RETRY_PAUSE_MILLIS = 60_000L
