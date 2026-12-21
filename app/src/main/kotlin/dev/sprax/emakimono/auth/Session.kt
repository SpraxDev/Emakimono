package dev.sprax.emakimono.auth

data class Session(
    val userId: Long,
    val userName: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMillis: Long,
    val isPremium: Boolean = false,
)
