package dev.sprax.emakimono.data.model

data class AnimationFrame(val file: String, val delayMs: Int)

data class Animation(val zipUrl: String, val frames: List<AnimationFrame>) {
    val largeZipUrl: String get() = zipUrl.replace("600x600", "1920x1080")

    val totalMs: Long = frames.sumOf { it.delayMs.coerceAtLeast(1).toLong() }

    fun startsUs(): LongArray {
        val starts = LongArray(frames.size)
        var startMs = 0L
        for (i in frames.indices) {
            starts[i] = startMs * 1000
            startMs += frames[i].delayMs.coerceAtLeast(1)
        }
        return starts
    }
}

private val animationFileName = Regex("""^(\d+)[^/]*_ugoira\d+\.""")

fun workIdOf(animationUrl: String): Long? =
    animationFileName.find(animationUrl.substringBefore('?').substringAfterLast('/'))?.groupValues?.get(1)?.toLongOrNull()

fun isAnimationUrl(url: String) = workIdOf(url) != null
