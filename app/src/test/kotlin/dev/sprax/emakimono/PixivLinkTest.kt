package dev.sprax.emakimono

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PixivLinkTest {
    @Test fun accepted_links_name_their_work_or_user() {
        val accepted = mapOf(
            "https://www.pixiv.net/artworks/123" to PixivLink.Work(123),
            "https://www.pixiv.net/en/artworks/123" to PixivLink.Work(123),
            "https://www.pixiv.net/artworks/123?foo=1#big" to PixivLink.Work(123),
            "https://www.pixiv.net/users/45" to PixivLink.User(45),
            "https://www.pixiv.net/en/users/45/illustrations" to PixivLink.User(45),
            "http://www.pixiv.net/artworks/123" to PixivLink.Work(123),
            "https://pixiv.net/artworks/123" to PixivLink.Work(123),
            "pixiv://illusts/123" to PixivLink.Work(123),
            "pixiv://users/45" to PixivLink.User(45),
            "HTTPS://WWW.PIXIV.NET/artworks/123" to PixivLink.Work(123),
            "pixiv://illusts/123/../../x" to PixivLink.Work(123),
        )
        accepted.forEach { (url, link) -> assertEquals(url, link, pixivLink(url)) }
    }

    @Test fun other_links_are_rejected() {
        val rejected = listOf(
            "https://www.pixiv.net/novel/show.php?id=1",
            "https://www.pixiv.net/artworks/abc",
            "https://www.pixiv.net/users/",
            "https://www.pixiv.net/artworks/0",
            "https://www.pixiv.net/artworks/99999999999999999999",
            "https://example.com/artworks/123",
            "pixiv://account/login?code=x",
            "",
            "not a url",
            "https://www.pixiv.net/artworks/\uFF11\uFF12\uFF13",
            "https://www.pixiv.net/artworks/+123",
            "pixiv://illusts/+123",
            "https://www.pixiv.net@evil.example/artworks/1",
            "https://www.pixiv.net:8443/artworks/123",
            "https://www.pixiv.net/artworks/" + "1".repeat(10_000),
            "x".repeat(10_000),
        )
        rejected.forEach { url -> assertNull(url, pixivLink(url)) }
    }
}
