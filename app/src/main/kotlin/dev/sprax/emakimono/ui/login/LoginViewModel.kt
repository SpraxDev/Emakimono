package dev.sprax.emakimono.ui.login

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sprax.emakimono.auth.LoginSessions
import dev.sprax.emakimono.auth.LoginUrls
import dev.sprax.emakimono.auth.Pkce
import dev.sprax.emakimono.data.api.toApiError
import dev.sprax.emakimono.ui.common.message
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.HttpException

sealed interface LoginUiState {
    data object Intro : LoginUiState
    data class Web(val url: String) : LoginUiState
    data object Exchanging : LoginUiState
    data class Failed(val message: String) : LoginUiState
}

private const val VERIFIER = "verifier"

class LoginViewModel(private val sessions: LoginSessions, private val savedState: SavedStateHandle) : ViewModel() {
    private val _state = MutableStateFlow(savedState.get<String>(VERIFIER)?.let(::webState) ?: LoginUiState.Intro)
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    fun start() {
        val verifier = Pkce.newVerifier()
        savedState[VERIFIER] = verifier
        _state.value = webState(verifier)
    }

    fun onNavigation(url: String): Boolean {
        if (!isAppRedirect(url)) return false
        if (_state.value == LoginUiState.Exchanging) return true
        val code = LoginUrls.codeFromRedirect(url)
        val verifier = savedState.get<String>(VERIFIER)
        if (code == null || verifier == null) {
            fail("Pixiv didn't finish the login")
        } else {
            exchange(code, verifier)
        }
        return true
    }

    fun onPageError() = fail("Couldn't load Pixiv's login page")

    fun cancel() {
        savedState.remove<String>(VERIFIER)
        _state.value = LoginUiState.Intro
    }

    private fun exchange(code: String, verifier: String) {
        _state.value = LoginUiState.Exchanging
        viewModelScope.launch {
            try {
                sessions.login(code, verifier)
                cancel()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(exchangeFailureMessage(e))
            }
        }
    }

    private fun fail(message: String) {
        savedState.remove<String>(VERIFIER)
        _state.value = LoginUiState.Failed(message)
    }
}

private fun webState(verifier: String) = LoginUiState.Web(LoginUrls.login(Pkce.challenge(verifier)))

private fun isAppRedirect(url: String) = runCatching { URI(url).scheme }.getOrNull() == "pixiv"

private fun exchangeFailureMessage(e: Exception): String =
    if (e is HttpException && e.code() == 400) "The login expired, please try again" else e.toApiError().message()
