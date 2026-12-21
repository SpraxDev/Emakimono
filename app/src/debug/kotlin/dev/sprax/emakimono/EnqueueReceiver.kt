package dev.sprax.emakimono

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.download.JobState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// adb shell am broadcast -n dev.sprax.emakimono/.EnqueueReceiver --el work_id <id> [--es pages "0,2"] [--ez again true] [--es fail_url <url>]
// adb shell am broadcast -n dev.sprax.emakimono/.EnqueueReceiver --ez clear true
class EnqueueReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as EmakimonoApp).container
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (intent.getBooleanExtra("clear", false)) clear(container) else enqueue(container, intent)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "failed: ${e.javaClass.simpleName} ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun enqueue(container: AppContainer, intent: Intent) {
        val result = container.appApi.work(intent.getLongExtra("work_id", 0))
        container.store.merge(listOf(result.work), listOf(result.user))
        val pages = intent.getStringExtra("pages")?.split(",")?.map { it.trim().toInt() } ?: result.work.pages.indices.toList()
        val work = intent.getStringExtra("fail_url")?.let { withFirstPageAt(result.work, it) } ?: result.work
        val count = container.downloads.enqueue(work, result.user.name, pages, intent.getBooleanExtra("again", false))
        Log.i(TAG, "enqueued $count of ${result.work.pages.size} pages of ${result.work.id}")
    }

    private fun withFirstPageAt(work: Work, url: String) =
        work.copy(pages = work.pages.mapIndexed { index, page -> if (index == 0) page.copy(originalUrl = url) else page })

    private suspend fun clear(container: AppContainer) {
        container.downloads.cancelAllActive()
        container.downloadDao.jobs().filter { it.job.state == JobState.Failed }.forEach { container.downloads.cancel(it.job.id) }
        container.downloads.clearFinished()
        Log.i(TAG, "cleared")
    }
}

private const val TAG = "Enqueue"
