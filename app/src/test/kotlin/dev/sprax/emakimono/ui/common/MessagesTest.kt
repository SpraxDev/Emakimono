package dev.sprax.emakimono.ui.common

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MessagesTest {
    @Test fun message_sent_before_collection_is_delivered_once() = runTest {
        val messages = Messages()
        messages.show("hello")
        val first = mutableListOf<String>()
        val firstCollector = backgroundScope.launch { messages.events.collect { first += it } }
        runCurrent()
        firstCollector.cancel()
        val second = mutableListOf<String>()
        backgroundScope.launch { messages.events.collect { second += it } }
        runCurrent()
        assertEquals(listOf("hello"), first)
        assertEquals(emptyList<String>(), second)
    }
}
