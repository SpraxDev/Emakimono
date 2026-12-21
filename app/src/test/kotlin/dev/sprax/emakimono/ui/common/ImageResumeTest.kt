package dev.sprax.emakimono.ui.common

import dev.sprax.emakimono.data.api.RateLimitedException
import java.io.IOException
import java.net.UnknownHostException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageResumeTest {
    @Test
    fun a_load_refused_by_the_closed_gate_resumes() {
        assertTrue(retriesWhenGateOpens(RateLimitedException(20), gateWasClosed = true))
        assertTrue(retriesWhenGateOpens(RateLimitedException(0), gateWasClosed = false))
    }

    @Test
    fun any_failure_while_the_gate_was_closed_resumes() {
        assertTrue(retriesWhenGateOpens(IOException("HTTP 429"), gateWasClosed = true))
        assertTrue(retriesWhenGateOpens(null, gateWasClosed = true))
    }

    @Test
    fun another_failure_with_the_gate_open_keeps_its_retry() {
        assertFalse(retriesWhenGateOpens(IOException("HTTP 404"), gateWasClosed = false))
        assertFalse(retriesWhenGateOpens(UnknownHostException(), gateWasClosed = false))
        assertFalse(retriesWhenGateOpens(null, gateWasClosed = false))
    }
}
