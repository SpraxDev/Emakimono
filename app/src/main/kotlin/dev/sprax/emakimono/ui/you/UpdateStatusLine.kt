package dev.sprax.emakimono.ui.you

import dev.sprax.emakimono.update.UpdateStatus

private const val MINUTE = 60 * 1000L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR

fun updateStatusLine(status: UpdateStatus, now: Long): String {
    val at = status.lastAttempt
    return when {
        status.checking -> "Checking…"
        at == null -> "Never checked"
        status.lastFailed -> "Couldn't check ${relativeTime(at, now)}"
        status.available != null -> "Checked ${relativeTime(at, now)} · ${status.available} available"
        else -> "Checked ${relativeTime(at, now)} · up to date"
    }
}

fun relativeTime(then: Long, now: Long): String {
    val elapsed = now - then
    return when {
        elapsed < MINUTE -> "just now"
        elapsed < HOUR -> ago(elapsed / MINUTE, "minute")
        elapsed < DAY -> ago(elapsed / HOUR, "hour")
        else -> ago(elapsed / DAY, "day")
    }
}

private fun ago(count: Long, unit: String) = if (count == 1L) "1 $unit ago" else "$count ${unit}s ago"
