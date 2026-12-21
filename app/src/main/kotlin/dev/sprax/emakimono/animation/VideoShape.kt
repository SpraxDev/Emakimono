package dev.sprax.emakimono.animation

data class VideoShape(val width: Int, val height: Int, val frameRate: Int, val bitRate: Int)

fun videoShape(
    frameWidth: Int,
    frameHeight: Int,
    frameCount: Int,
    totalMs: Long,
    maxWidth: Int,
    maxHeight: Int,
    bitRates: IntRange,
    alignment: Int,
): VideoShape {
    val widerThanBox = frameWidth.toLong() * maxHeight >= frameHeight.toLong() * maxWidth
    val width: Long
    val height: Long
    if (widerThanBox) {
        width = minOf(frameWidth, maxWidth).toLong()
        height = frameHeight * width / frameWidth
    } else {
        height = minOf(frameHeight, maxHeight).toLong()
        width = frameWidth * height / frameHeight
    }
    val step = if (alignment % 2 == 0) alignment else 2 * alignment
    val evenWidth = aligned(width, step)
    val evenHeight = aligned(height, step)
    val duration = totalMs.coerceAtLeast(1)
    val frameRate = ((frameCount * 1000L + duration - 1) / duration).toInt().coerceAtLeast(1)
    val bitRate = (evenWidth.toLong() * evenHeight * frameRate / 4)
        .coerceIn(bitRates.first.toLong(), bitRates.last.toLong())
        .toInt()
    return VideoShape(evenWidth, evenHeight, frameRate, bitRate)
}

private fun aligned(size: Long, step: Int) = (size.toInt() / step * step).coerceAtLeast(step)
