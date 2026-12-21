package dev.sprax.emakimono.data.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationTest {
    private fun animation(vararg delays: Int, zipUrl: String = "https://i.pximg.net/x/1000_ugoira600x600.zip") =
        Animation(zipUrl, delays.mapIndexed { i, d -> AnimationFrame("%06d.jpg".format(i), d) })

    @Test fun starts_are_the_cumulative_delays() {
        val animation = animation(60, 1000, 170)
        assertArrayEquals(longArrayOf(0, 60_000, 1_060_000), animation.startsUs())
        assertEquals(1230L, animation.totalMs)
    }

    @Test fun a_delay_of_zero_or_less_counts_as_one_millisecond() {
        val animation = animation(0, -5, 40)
        assertEquals(42L, animation.totalMs)
        assertArrayEquals(longArrayOf(0, 1_000, 2_000), animation.startsUs())
    }

    @Test fun large_zip_url_swaps_the_size() {
        assertEquals(
            "https://i.pximg.net/x/1000_ugoira1920x1080.zip",
            animation(60, zipUrl = "https://i.pximg.net/x/1000_ugoira600x600.zip").largeZipUrl,
        )
        assertEquals(
            "https://i.pximg.net/x/1000_other.zip",
            animation(60, zipUrl = "https://i.pximg.net/x/1000_other.zip").largeZipUrl,
        )
    }

    @Test fun recognises_animation_urls_and_their_work_id() {
        val base = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/"
        listOf(
            "1000_ugoira0.jpg",
            "1000_ugoira0.png",
            "1000-0123456789abcdef0123456789abcdef_ugoira0.png",
            "1000-ghij_master_ugoira0.jpg",
            "1000_ugoira0.png?x=1",
        ).forEach { name ->
            assertTrue(name, isAnimationUrl(base + name))
            assertEquals(name, 1000L, workIdOf(base + name))
        }
    }

    @Test fun an_image_or_zip_url_is_not_an_animation_url() {
        listOf(
            "https://i.pximg.net/img-original/img/2026/01/01/1000_p0.png",
            "https://i.pximg.net/img-zip-ugoira/img/2026/01/01/1000_ugoira600x600.zip",
        ).forEach { url ->
            assertFalse(url, isAnimationUrl(url))
            assertNull(url, workIdOf(url))
        }
    }
}
