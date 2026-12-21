package dev.sprax.emakimono.animation

import dev.sprax.emakimono.data.model.Animation

fun nextFrame(animation: Animation, startedAtMs: Long, nowMs: Long): Pair<Int, Long> {
    val inLoop = (nowMs - startedAtMs).coerceAtLeast(0) % animation.totalMs
    var frameEnd = 0L
    animation.frames.forEachIndexed { index, frame ->
        frameEnd += frame.delayMs.coerceAtLeast(1)
        if (inLoop < frameEnd) return index to frameEnd - inLoop
    }
    return animation.frames.lastIndex to animation.totalMs - inLoop
}
