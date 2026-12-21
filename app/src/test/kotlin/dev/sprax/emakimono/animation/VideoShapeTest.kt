package dev.sprax.emakimono.animation

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoShapeTest {
    private fun shape(
        width: Int,
        height: Int,
        frameCount: Int = 35,
        totalMs: Long = 2900,
        maxWidth: Int = 2048,
        maxHeight: Int = 2048,
        bitRates: IntRange = 1..12_000_000,
        alignment: Int = 2,
    ) = videoShape(width, height, frameCount, totalMs, maxWidth, maxHeight, bitRates, alignment)

    private fun size(shape: VideoShape) = shape.width to shape.height

    @Test fun even_sizes_stay() {
        val shape = shape(1000, 1000)
        assertEquals(1000 to 1000, size(shape))
        assertEquals(13, shape.frameRate)
    }

    @Test fun odd_sizes_are_cut_to_even() {
        assertEquals(548 to 308, size(shape(549, 309)))
        assertEquals(600 to 510, size(shape(601, 511)))
    }

    @Test fun oversized_frames_scale_down_keeping_the_ratio() {
        assertEquals(1920 to 960, size(shape(3000, 1500, maxWidth = 1920, maxHeight = 1080)))
        assertEquals(540 to 1080, size(shape(1500, 3000, maxWidth = 1920, maxHeight = 1080)))
    }

    @Test fun small_frames_are_not_scaled_up() {
        assertEquals(320 to 240, size(shape(320, 240)))
    }

    @Test fun frame_rate_is_at_least_one() {
        assertEquals(1, shape(600, 600, frameCount = 2, totalMs = 8000).frameRate)
    }

    @Test fun bit_rate_follows_pixels_and_rate_and_stays_in_range() {
        assertEquals(3_250_000, shape(1000, 1000).bitRate)
        assertEquals(2_000_000, shape(1000, 1000, bitRates = 1..2_000_000).bitRate)
        assertEquals(5_000_000, shape(1000, 1000, bitRates = 5_000_000..10_000_000).bitRate)
    }

    @Test fun a_one_pixel_frame_becomes_two() {
        assertEquals(2 to 2, size(shape(1, 1)))
    }

    @Test fun sizes_follow_the_encoders_alignment() {
        assertEquals(992 to 992, size(shape(1000, 1000, alignment = 16)))
        assertEquals(548 to 308, size(shape(549, 309, alignment = 2)))
    }
}
