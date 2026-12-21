package dev.sprax.emakimono

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OneShotRequestTest {
    @Test fun a_request_is_handled_once() {
        val request = OneShotRequest()
        request.request()
        assertTrue(request.pending.value)

        assertTrue(request.take())

        assertFalse(request.pending.value)
        assertFalse(request.take())
    }

    @Test fun a_request_after_a_take_is_handled_again() {
        val request = OneShotRequest()
        request.request()

        request.take()

        assertFalse(request.take())
        request.request()
        assertTrue(request.take())
    }
}
