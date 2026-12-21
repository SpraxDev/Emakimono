package dev.sprax.emakimono.update

import dev.sprax.emakimono.data.settings.LocalSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class UpdateStatus(val checking: Boolean, val lastAttempt: Long?, val lastFailed: Boolean, val available: String?)

class Updates(
    private val settings: LocalSettings,
    private val latestVersion: suspend () -> String?,
    val currentVersion: String,
    private val online: StateFlow<Boolean>,
    val now: () -> Long,
    private val scope: CoroutineScope,
) {
    private val attempts = Mutex()
    private var manual: Job? = null

    private val running = MutableStateFlow(0)

    val available: Flow<String?> = settings.updateFound.map { newerOrNull(it, currentVersion) }

    val status: Flow<UpdateStatus> =
        combine(running, settings.updateLastAttempt, settings.updateLastFailed, available) { running, attempt, failed, version ->
            UpdateStatus(running > 0, attempt, failed, version)
        }

    val unseen: Flow<Boolean> = combine(available, settings.updateSeen) { version, seen -> version != null && version != seen }

    fun checkIfDue(): Job = scope.launch {
        attempts.withLock {
            if (!isDue()) return@withLock
            running.update { it + 1 }
            try {
                attempt()
            } finally {
                running.update { it - 1 }
            }
        }
    }

    fun checkNow(): Job {
        manual?.takeIf { it.isActive }?.let { return it }
        running.update { it + 1 }
        return scope.launch {
            try {
                attempts.withLock { attempt() }
            } finally {
                running.update { it - 1 }
            }
        }.also { manual = it }
    }

    suspend fun markSeen() {
        available.first()?.let { settings.setUpdateSeen(it) }
    }

    private suspend fun isDue() =
        online.value && isCheckDue(settings.updateInterval.first(), settings.updateLastAttempt.first(), now())

    private suspend fun attempt() {
        settings.setUpdateLastAttempt(now())
        val version = latestVersion()
        if (version != null) settings.setUpdateFound(version)
        settings.setUpdateLastFailed(version == null)
    }
}
