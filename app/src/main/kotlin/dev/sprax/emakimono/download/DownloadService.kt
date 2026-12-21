package dev.sprax.emakimono.download

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import dev.sprax.emakimono.EmakimonoApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

fun startDownloadService(context: Context) {
    try {
        context.startForegroundService(Intent(context, DownloadService::class.java))
    } catch (_: IllegalStateException) {
        // ForegroundServiceStartNotAllowedException in the background: the queue resumes when the app is opened.
    }
}

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val downloads get() = (application as EmakimonoApp).container.downloads
    private lateinit var notifications: DownloadNotification
    private var runner: Job? = null
    private var mirror: Job? = null
    private var watchdog: Job? = null
    private val startedAgain = MutableStateFlow(false)
    private var sawUnfinished = false
    private var lastStartId = 0

    override fun onCreate() {
        super.onCreate()
        notifications = DownloadNotification(this).also { it.createChannel() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (!enterForeground()) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RETRY_FAILED) scope.launch { downloads.retryAllFailed() }
        if (runner == null) runner = scope.launch { runQueue() } else startedAgain.value = true
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) = stopEarly()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun enterForeground(): Boolean {
        val downloads = downloads
        val notification = notifications.ongoing(downloads.status.value, downloads.jobs.value, downloads.transfers.value, downloads.exports.value)
        return try {
            startForeground(DownloadNotification.ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            true
        } catch (_: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException, e.g. Retry tapped after the daily dataSync time is used up.
            false
        }
    }

    private suspend fun runQueue() {
        sawUnfinished = false
        mirror = scope.launch { mirrorStatus() }
        watchdog = scope.launch { stopWhenOfflineTooLong() }
        val settled = try {
            runUntilSettled()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        finish(settled)
    }

    private suspend fun runUntilSettled(): DownloadStatus? {
        var settled: DownloadStatus?
        do {
            startedAgain.value = false
            withContext(Dispatchers.Default) { downloads.run() }
            settled = withTimeoutOrNull(SETTLE_MS) {
                combine(downloads.status, startedAgain, ::Pair)
                    .first { (status, again) -> again || status.unfinished == 0 || status.paused }
                    .first
            }
        } while (startedAgain.value)
        return settled
    }

    private suspend fun mirrorStatus() {
        combine(downloads.status, downloads.jobs, combine(downloads.transfers, downloads.exports, ::Pair), ::Triple)
            .onEach { (status) -> if (status.unfinished > 0) sawUnfinished = true }
            .conflate()
            .collect { (status, jobs, progress) ->
                notifications.post(notifications.ongoing(status, jobs, progress.first, progress.second))
                delay(1_000)
            }
    }

    private suspend fun stopWhenOfflineTooLong() {
        downloads.status.map { it.hold == Hold.Offline }.distinctUntilChanged().collectLatest { offline ->
            if (offline) {
                delay(OFFLINE_LIMIT_MS)
                stopEarly()
            }
        }
    }

    private fun finish(settled: DownloadStatus?) {
        leaveForeground()
        if (settled != null && shouldPostFinal(settled, sawUnfinished)) notifications.post(notifications.final(settled))
        runner = null
        stopSelfResult(lastStartId)
    }

    private fun stopEarly() {
        leaveForeground()
        runner?.cancel()
        runner = null
        stopSelfResult(lastStartId)
    }

    private fun leaveForeground() {
        mirror?.cancel()
        watchdog?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    companion object {
        const val ACTION_RETRY_FAILED = "dev.sprax.emakimono.action.RETRY_FAILED"
        private const val SETTLE_MS = 5_000L
        private const val OFFLINE_LIMIT_MS = 5 * 60_000L
    }
}
