package dev.sprax.emakimono.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import dev.sprax.emakimono.MainActivity
import dev.sprax.emakimono.R
import dev.sprax.emakimono.animation.ExportStep

fun finalText(saved: Int, failed: Int): String = if (failed == 0) "$saved saved" else "$saved saved, $failed failed"

fun shouldPostFinal(settled: DownloadStatus, sawUnfinished: Boolean): Boolean =
    sawUnfinished && settled.unfinished == 0 && settled.saved + settled.failed > 0

fun batchProgress(
    status: DownloadStatus,
    jobs: List<JobWithPages>,
    transfers: Map<String, Progress>,
    exports: Map<Long, ExportStep>,
): Float {
    if (status.batch == 0) return 0f
    val running = jobs.filter { it.job.state == JobState.Downloading }.sumOf { jobProgress(it, transfers, exports).toDouble() }
    return ((status.position - 1 + running) / status.batch).toFloat().coerceIn(0f, 1f)
}

class DownloadNotification(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun createChannel() {
        val channel = NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun ongoing(
        status: DownloadStatus,
        jobs: List<JobWithPages>,
        transfers: Map<String, Progress>,
        exports: Map<Long, ExportStep>,
    ): Notification =
        builder()
            .setContentTitle(statusLine(status) ?: "Downloading")
            .setProgress(BAR_MAX, (batchProgress(status, jobs, transfers, exports) * BAR_MAX).toInt(), false)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .build()

    fun final(status: DownloadStatus): Notification = builder()
        .setContentTitle(finalText(status.saved, status.failed))
        .setAutoCancel(true)
        .apply { if (status.failed > 0) addAction(retryAction()) }
        .build()

    fun post(notification: Notification) {
        if (manager.areNotificationsEnabled()) manager.notify(ID, notification)
    }

    private fun builder() = Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_download)
        .setOnlyAlertOnce(true)
        .setContentIntent(openDownloads())

    private fun openDownloads(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun retryAction(): Notification.Action {
        val intent = Intent(context, DownloadService::class.java).setAction(DownloadService.ACTION_RETRY_FAILED)
        val pending = PendingIntent.getForegroundService(context, 1, intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_download), "Retry", pending).build()
    }

    companion object {
        const val ID = 1
        private const val CHANNEL = "downloads"
        private const val BAR_MAX = 1_000
    }
}
