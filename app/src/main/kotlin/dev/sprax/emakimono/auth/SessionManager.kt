package dev.sprax.emakimono.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException

interface LoginSessions {
    suspend fun login(code: String, verifier: String)
}

class SessionManager(
    private val store: TokenStore,
    private val api: AuthApi,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) : LoginSessions {
    private val mutex = Mutex()
    private val _session = MutableStateFlow<Session?>(null)
    private val _ready = MutableStateFlow(false)
    val session: StateFlow<Session?> = _session.asStateFlow()
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    init {
        scope.launch {
            mutex.withLock {
                _session.value = store.session.first()
                _ready.value = true
            }
        }
    }

    override suspend fun login(code: String, verifier: String) = mutex.withLock {
        publish(api.exchangeCode(code, verifier).toSession(clock()))
    }

    suspend fun loginWithRefreshToken(refreshToken: String) = mutex.withLock {
        publish(api.refresh(refreshToken).toSession(clock()))
    }

    suspend fun refresh(staleAccessToken: String): Session? = mutex.withLock {
        val current = _session.value ?: return null
        if (current.accessToken != staleAccessToken) return current
        val fresh = try {
            api.refresh(current.refreshToken).toSession(clock())
        } catch (e: HttpException) {
            if (e.code() != 400) throw e
            forget()
            return null
        }
        publish(fresh)
        fresh
    }

    suspend fun logout() = mutex.withLock { forget() }

    private suspend fun publish(session: Session) {
        store.save(session)
        _session.value = session
    }

    private suspend fun forget() {
        store.clear()
        _session.value = null
    }
}
