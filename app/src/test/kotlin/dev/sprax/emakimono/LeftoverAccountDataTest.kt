package dev.sprax.emakimono

import dev.sprax.emakimono.auth.Session
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LeftoverAccountDataTest {
    private val someone = Session(7, "tester", "ACCESS", "REFRESH", 500)

    @Test fun without_a_session_at_start_the_account_data_is_forgotten() = runTest {
        assertEquals(1, forgottenAfterStart(session = null))
    }

    @Test fun with_a_session_at_start_the_account_data_stays() = runTest {
        assertEquals(0, forgottenAfterStart(session = someone))
    }

    private fun kotlinx.coroutines.test.TestScope.forgottenAfterStart(session: Session?): Int {
        val ready = MutableStateFlow(false)
        val current = MutableStateFlow<Session?>(null)
        var forgotten = 0
        backgroundScope.launch { forgetAccountDataWithoutSession(ready, current) { forgotten++ } }
        runCurrent()
        assertEquals(0, forgotten)
        current.value = session
        ready.value = true
        runCurrent()
        return forgotten
    }
}
