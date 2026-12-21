package dev.sprax.emakimono.data.api

import dev.sprax.emakimono.auth.Session
import dev.sprax.emakimono.auth.SessionManager
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import retrofit2.HttpException

class AuthServerException(val code: Int) : IOException("Token endpoint answered HTTP $code")

class AuthInterceptor(
    private val sessions: SessionManager,
    private val clock: () -> Long = System::currentTimeMillis,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val stored = sessions.session.value ?: return chain.proceed(chain.request())
        val session = if (isExpiring(stored)) {
            refresh(stored.accessToken) ?: return chain.proceed(chain.request())
        } else {
            stored
        }
        val response = chain.proceed(chain.request().withBearer(session.accessToken))
        if (!isOAuthFailure(response)) return response
        val fresh = try {
            refresh(session.accessToken)
        } catch (e: IOException) {
            response.close()
            throw e
        } ?: return response
        response.close()
        return chain.proceed(chain.request().withBearer(fresh.accessToken))
    }

    // OkHttp's async dispatcher rethrows non-IO exceptions on its thread, which crashes the app.
    private fun refresh(staleAccessToken: String): Session? = try {
        runBlocking { sessions.refresh(staleAccessToken) }
    } catch (e: IOException) {
        throw e
    } catch (e: HttpException) {
        throw AuthServerException(e.code())
    } catch (e: Exception) {
        throw IOException("Token refresh failed", e)
    }

    private fun isExpiring(session: Session) = clock() >= session.expiresAtMillis - EXPIRY_MARGIN_MILLIS

    private fun isOAuthFailure(response: Response): Boolean {
        if (response.code != 400) return false
        val body = response.peekBody(MAX_ERROR_BODY).string()
        return "invalid_grant" in body || "OAuth process" in body
    }

    private fun Request.withBearer(token: String) = newBuilder().header("Authorization", "Bearer $token").build()

    private companion object {
        const val MAX_ERROR_BODY = 64L * 1024
        const val EXPIRY_MARGIN_MILLIS = 60_000L
    }
}
