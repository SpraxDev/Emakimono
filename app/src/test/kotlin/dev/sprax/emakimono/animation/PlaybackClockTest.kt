package dev.sprax.emakimono.animation

import dev.sprax.emakimono.data.model.Animation
import dev.sprax.emakimono.data.model.AnimationFrame
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackClockTest {
    private val animation = animationOf(60, 1000, 170)
    private val start = 5_000L

    @Test
    fun at_start_the_first_frame_shows_for_its_delay() = assertEquals(0 to 60L, nextFrame(animation, start, start))

    @Test
    fun inside_the_first_frame_the_rest_of_its_delay_remains() =
        assertEquals(0 to 30L, nextFrame(animation, start, start + 30))

    @Test
    fun at_the_end_of_a_delay_the_next_frame_starts() = assertEquals(1 to 1000L, nextFrame(animation, start, start + 60))

    @Test
    fun inside_the_last_frame_the_rest_of_its_delay_remains() =
        assertEquals(2 to 130L, nextFrame(animation, start, start + 1100))

    @Test
    fun after_one_loop_it_starts_over() = assertEquals(0 to 60L, nextFrame(animation, start, start + 1230))

    @Test
    fun after_ten_loops_it_keeps_the_same_timeline() =
        assertEquals(1 to 990L, nextFrame(animation, start, start + 10 * 1230 + 70))

    @Test
    fun a_late_wakeup_skips_ahead_instead_of_drifting() {
        assertEquals(1 to 800L, nextFrame(animation, start, start + 60 + 200))
        assertEquals(2, nextFrame(animation, start, start + 60 + 1100).first)
    }

    @Test
    fun a_single_frame_shows_for_its_delay() = assertEquals(0 to 400L, nextFrame(animationOf(400), start, start))

    @Test
    fun a_zero_delay_frame_shows_for_one_millisecond() {
        val zero = animationOf(40, 0, 60)
        assertEquals(1 to 1L, nextFrame(zero, start, start + 40))
        assertEquals(2 to 60L, nextFrame(zero, start, start + 41))
        assertEquals(0 to 40L, nextFrame(zero, start, start + 101))
    }

    private fun animationOf(vararg delays: Int) =
        Animation("https://i.example.test/1_ugoira600x600.zip", delays.mapIndexed { i, d -> AnimationFrame("%06d.jpg".format(i), d) })
}
