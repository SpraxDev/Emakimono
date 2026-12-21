package dev.sprax.emakimono

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class PendingLink {
    private val state = MutableStateFlow<PixivLink?>(null)

    val link: StateFlow<PixivLink?> = state.asStateFlow()

    fun offer(link: PixivLink) {
        state.value = link
    }

    fun take(link: PixivLink): Boolean = state.compareAndSet(link, null)
}
