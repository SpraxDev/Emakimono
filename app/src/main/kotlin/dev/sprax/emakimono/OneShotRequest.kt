package dev.sprax.emakimono

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate

class OneShotRequest {
    private val state = MutableStateFlow(false)

    val pending: StateFlow<Boolean> = state.asStateFlow()

    fun request() {
        state.value = true
    }

    fun take(): Boolean = state.getAndUpdate { false }
}
