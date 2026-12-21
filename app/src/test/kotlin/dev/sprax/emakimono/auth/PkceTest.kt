package dev.sprax.emakimono.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceTest {
    @Test
    fun challenge_is_unpadded_base64url_sha256() =
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )

    @Test
    fun verifier_is_43_url_safe_chars_and_random() {
        val a = Pkce.newVerifier()
        val b = Pkce.newVerifier()
        assertTrue(Regex("^[A-Za-z0-9_-]{43}$").matches(a))
        assertNotEquals(a, b)
    }
}
