package dev.sprax.emakimono.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class YuvTest {
    private class Yuv(val y: ByteArray, val u: ByteArray, val v: ByteArray)

    private fun convert(width: Int, height: Int, vararg argb: Int): Yuv {
        val yuv = Yuv(ByteArray(width * height), ByteArray(width * height / 4), ByteArray(width * height / 4))
        argbToYuv420(argb, width, height, yuv.y, yuv.u, yuv.v)
        return yuv
    }

    private fun solid(argb: Int) = convert(2, 2, argb, argb, argb, argb)

    private fun assertNear(expected: Int, actual: Byte) {
        val value = actual.toInt() and 255
        assertTrue("expected $expected ±1, was $value", abs(expected - value) <= 1)
    }

    private fun assertYuv(y: Int, u: Int, v: Int, yuv: Yuv) {
        yuv.y.forEach { assertNear(y, it) }
        assertNear(u, yuv.u[0])
        assertNear(v, yuv.v[0])
    }

    @Test fun white() = assertYuv(235, 128, 128, solid(0xFFFFFFFF.toInt()))

    @Test fun black() = assertYuv(16, 128, 128, solid(0xFF000000.toInt()))

    @Test fun pure_red() = assertYuv(63, 102, 240, solid(0xFFFF0000.toInt()))

    @Test fun pure_green() = assertYuv(173, 42, 26, solid(0xFF00FF00.toInt()))

    @Test fun pure_blue() = assertYuv(32, 240, 118, solid(0xFF0000FF.toInt()))

    @Test fun chroma_is_the_average_of_the_block_and_luma_stays_in_place() {
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val yuv = convert(2, 2, white, black, black, white)
        assertNear(235, yuv.y[0])
        assertNear(16, yuv.y[1])
        assertNear(16, yuv.y[2])
        assertNear(235, yuv.y[3])
        assertNear(128, yuv.u[0])
        assertNear(128, yuv.v[0])
    }

    @Test fun chroma_is_the_mean_of_a_red_and_blue_block() {
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        val yuv = convert(2, 2, red, blue, blue, red)
        assertNear(171, yuv.u[0])
        assertNear(179, yuv.v[0])
    }

    @Test fun a_four_by_two_image_fills_two_chroma_values() {
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        val untouched: Byte = 7
        val y = ByteArray(8)
        val u = ByteArray(3) { untouched }
        val v = ByteArray(3) { untouched }
        argbToYuv420(intArrayOf(red, red, blue, blue, red, red, blue, blue), 4, 2, y, u, v)
        assertNear(102, u[0])
        assertNear(240, u[1])
        assertNear(240, v[0])
        assertNear(118, v[1])
        assertEquals(untouched, u[2])
        assertEquals(untouched, v[2])
    }
}
