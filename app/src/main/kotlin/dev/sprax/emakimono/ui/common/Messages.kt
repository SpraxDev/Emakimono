package dev.sprax.emakimono.ui.common

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

class Messages {
    private val channel = Channel<String>(Channel.UNLIMITED)

    val events: Flow<String> = channel.receiveAsFlow()

    fun show(text: String) {
        channel.trySend(text)
    }
}
