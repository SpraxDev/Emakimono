package dev.sprax.emakimono.auth

import dev.sprax.emakimono.data.api.PixivJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.POST

@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_in") val expiresIn: Int,
    val user: TokenUser,
)

@Serializable
data class TokenUser(val id: String, val name: String, @SerialName("is_premium") val isPremium: Boolean = false)

fun TokenResponse.toSession(nowMillis: Long) =
    Session(user.id.toLong(), user.name, accessToken, refreshToken, nowMillis + expiresIn * 1000L, user.isPremium)

interface AuthApi {
    suspend fun exchangeCode(code: String, verifier: String): TokenResponse
    suspend fun refresh(refreshToken: String): TokenResponse
}

private interface TokenEndpoint {
    @FormUrlEncoded
    @POST("auth/token")
    suspend fun token(
        @Field("grant_type") grantType: String,
        @Field("client_id") clientId: String = CLIENT_ID,
        @Field("client_secret") clientSecret: String = CLIENT_SECRET,
        @Field("include_policy") includePolicy: Boolean = true,
        @Field("code") code: String? = null,
        @Field("code_verifier") codeVerifier: String? = null,
        @Field("redirect_uri") redirectUri: String? = null,
        @Field("refresh_token") refreshToken: String? = null,
    ): TokenResponse
}

private const val CLIENT_ID = "MOBrBDS8blbauoSck0ZfDbtuzpyT"
private const val CLIENT_SECRET = "lsACyCD94FhDUtGTXi3QzcFE2uU1hqtDaKeqrdwj"
private const val REDIRECT_URI = "https://app-api.pixiv.net/web/v1/users/auth/pixiv/callback"

fun authApi(client: OkHttpClient, baseUrl: String = "https://oauth.secure.pixiv.net/"): AuthApi {
    val endpoint = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(PixivJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(TokenEndpoint::class.java)
    return object : AuthApi {
        override suspend fun exchangeCode(code: String, verifier: String) = endpoint.token(
            grantType = "authorization_code", code = code, codeVerifier = verifier, redirectUri = REDIRECT_URI,
        )

        override suspend fun refresh(refreshToken: String) =
            endpoint.token(grantType = "refresh_token", refreshToken = refreshToken)
    }
}
