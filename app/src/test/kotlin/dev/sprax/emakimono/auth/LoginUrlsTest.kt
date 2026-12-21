package dev.sprax.emakimono.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoginUrlsTest {
    @Test
    fun login_url() = assertEquals(
        "https://app-api.pixiv.net/web/v1/login?code_challenge=abc&code_challenge_method=S256&client=pixiv-android",
        LoginUrls.login("abc"),
    )

    @Test
    fun code_from_app_redirect() =
        assertEquals("XYZ-1_2", LoginUrls.codeFromRedirect("pixiv://account/login?code=XYZ-1_2&via=login"))

    @Test
    fun intermediate_callback_is_not_a_code() = assertNull(
        LoginUrls.codeFromRedirect("https://app-api.pixiv.net/web/v1/users/auth/pixiv/callback?state=s&code=WRONG"),
    )

    @Test
    fun redirect_without_code() = assertNull(LoginUrls.codeFromRedirect("pixiv://account/login?via=login"))

    @Test
    fun garbage() = assertNull(LoginUrls.codeFromRedirect("not a url"))
}
