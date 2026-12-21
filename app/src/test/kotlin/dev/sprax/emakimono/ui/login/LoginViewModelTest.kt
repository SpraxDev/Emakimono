package dev.sprax.emakimono.ui.login

import androidx.lifecycle.SavedStateHandle
import dev.sprax.emakimono.auth.LoginSessions
import dev.sprax.emakimono.auth.LoginUrls
import dev.sprax.emakimono.auth.Pkce
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private class FakeSessions : LoginSessions {
        val calls = mutableListOf<Pair<String, String>>()
        var failure: Throwable? = null
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun login(code: String, verifier: String) {
            calls += code to verifier
            gate?.await()
            failure?.let { throw it }
        }
    }

    private val sessions = FakeSessions()
    private val savedState = SavedStateHandle()
    private val redirect = "pixiv://account/login?code=CODE&via=login"

    private fun started() = LoginViewModel(sessions, savedState).also { it.start() }

    private fun verifier(): String? = savedState["verifier"]

    @Test fun start_opens_login_url_with_challenge_of_saved_verifier() {
        val vm = started()
        val saved = assertNotNullVerifier()
        assertEquals(LoginUiState.Web(LoginUrls.login(Pkce.challenge(saved))), vm.state.value)
    }

    @Test fun https_navigation_is_not_intercepted() {
        val vm = started()
        assertFalse(vm.onNavigation("https://accounts.pixiv.net/login"))
        assertTrue(vm.state.value is LoginUiState.Web)
    }

    @Test fun intermediate_callback_is_not_intercepted() {
        val vm = started()
        assertFalse(vm.onNavigation("https://app-api.pixiv.net/web/v1/users/auth/pixiv/callback?code=CODE"))
        assertTrue(sessions.calls.isEmpty())
        assertTrue(vm.state.value is LoginUiState.Web)
    }

    @Test fun app_redirect_is_intercepted_and_logs_in_with_saved_verifier() {
        val vm = started()
        val saved = assertNotNullVerifier()
        sessions.gate = CompletableDeferred()
        assertTrue(vm.onNavigation(redirect))
        assertEquals(LoginUiState.Exchanging, vm.state.value)
        assertEquals(listOf("CODE" to saved), sessions.calls)
    }

    @Test fun redirect_without_code_fails_with_message() {
        val vm = started()
        assertTrue(vm.onNavigation("pixiv://account/login?via=login"))
        assertEquals(LoginUiState.Failed("Pixiv didn't finish the login"), vm.state.value)
        assertTrue(sessions.calls.isEmpty())
        assertNull(verifier())
    }

    @Test fun recreated_view_model_resumes_web_state_with_same_verifier() {
        val first = started()
        val saved = assertNotNullVerifier()
        val recreated = LoginViewModel(sessions, savedState)
        assertEquals(first.state.value, recreated.state.value)
        assertEquals(LoginUiState.Web(LoginUrls.login(Pkce.challenge(saved))), recreated.state.value)
        assertTrue(recreated.onNavigation(redirect))
        assertEquals(listOf("CODE" to saved), sessions.calls)
    }

    @Test fun expired_code_shows_retry_message() {
        sessions.failure = HttpException(Response.error<Unit>(400, """{"error":"invalid_grant"}""".toResponseBody()))
        val vm = started()
        vm.onNavigation(redirect)
        assertEquals(LoginUiState.Failed("The login expired, please try again"), vm.state.value)
        assertNull(verifier())
    }

    @Test fun no_connection_during_exchange_shows_message() {
        sessions.failure = IOException("offline")
        val vm = started()
        vm.onNavigation(redirect)
        assertEquals(LoginUiState.Failed("No connection"), vm.state.value)
    }

    @Test fun cancel_returns_to_intro_and_clears_verifier() {
        val vm = started()
        vm.cancel()
        assertEquals(LoginUiState.Intro, vm.state.value)
        assertNull(verifier())
        assertEquals(LoginUiState.Intro, LoginViewModel(sessions, savedState).state.value)
    }

    @Test fun page_error_fails_with_message() {
        val vm = started()
        vm.onPageError()
        assertEquals(LoginUiState.Failed("Couldn't load Pixiv's login page"), vm.state.value)
        assertNull(verifier())
        assertEquals(LoginUiState.Intro, LoginViewModel(sessions, savedState).state.value)
    }

    @Test fun second_redirect_while_exchanging_is_ignored() {
        val vm = started()
        sessions.gate = CompletableDeferred()
        assertTrue(vm.onNavigation(redirect))
        assertTrue(vm.onNavigation(redirect))
        assertEquals(1, sessions.calls.size)
        assertEquals(LoginUiState.Exchanging, vm.state.value)
    }

    @Test fun successful_exchange_returns_to_intro_and_clears_verifier() {
        val vm = started()
        assertTrue(vm.onNavigation(redirect))
        assertEquals(1, sessions.calls.size)
        assertEquals(LoginUiState.Intro, vm.state.value)
        assertNull(verifier())
    }

    private fun assertNotNullVerifier(): String = verifier().also { assertNotNull(it) }!!
}
