package dev.sprax.emakimono.animation

import dev.sprax.emakimono.data.api.RateGate
import dev.sprax.emakimono.data.api.RateLimitedException
import dev.sprax.emakimono.data.model.Animation
import dev.sprax.emakimono.download.Progress
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update

class LoadedAnimation(val zip: File, val animation: Animation)

class Animations(
    private val animation: suspend (Long) -> Animation,
    private val fetchZip: suspend (String) -> File,
    private val transfers: StateFlow<Map<String, Progress>>,
    private val gates: List<RateGate>,
) {
    private val known = MutableStateFlow<Map<Long, Animation>>(emptyMap())

    suspend fun load(workId: Long): LoadedAnimation {
        val animation = metadata(workId)
        return LoadedAnimation(fetchZip(animation.zipUrl), animation)
    }

    suspend fun loadWhenAllowed(workId: Long, onLimited: () -> Unit, onRetrying: () -> Unit): LoadedAnimation {
        while (true) {
            try {
                return load(workId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!refusedByRateLimit(e)) throw e
            }
            onLimited()
            gates.forEach { it.awaitOpen() }
            onRetrying()
        }
    }

    suspend fun metadata(workId: Long): Animation = known.value[workId] ?: fetchMetadata(workId)

    fun progress(workId: Long): Flow<Progress?> =
        combine(known, transfers) { known, transfers -> known[workId]?.let { transfers[it.zipUrl] } }.distinctUntilChanged()

    private fun refusedByRateLimit(e: Exception): Boolean =
        e is RateLimitedException || gates.any { it.closedUntil.value != null }

    private suspend fun fetchMetadata(workId: Long): Animation {
        val animation = animation(workId)
        if (animation.frames.isEmpty()) throw IOException("The animation has no frames")
        known.update { it + (workId to animation) }
        return animation
    }
}
