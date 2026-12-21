package dev.sprax.emakimono.ui.viewer

import dev.sprax.emakimono.animation.ExportStep
import dev.sprax.emakimono.download.JobState
import dev.sprax.emakimono.download.JobWithPages
import dev.sprax.emakimono.download.Progress
import dev.sprax.emakimono.download.jobProgress

sealed interface WorkDownload {
    data object None : WorkDownload

    data class Active(val progress: Float, val failed: Boolean, val converting: Boolean = false) : WorkDownload

    data class Saved(val firstUri: String) : WorkDownload
}

fun workDownload(
    pageCount: Int,
    jobs: List<JobWithPages>,
    saved: Map<Int, String>,
    transfers: Map<String, Progress>,
    exports: Map<Long, ExportStep> = emptyMap(),
): WorkDownload {
    val unfinished = jobs.filter { it.job.state != JobState.Done }
    if (unfinished.isNotEmpty()) {
        val running = unfinished.filter { it.job.state != JobState.Failed }
        val shown = running.ifEmpty { unfinished }
        val converting = running.any { it.job.state == JobState.Downloading && exports[it.job.workId] is ExportStep.Converting }
        return WorkDownload.Active(progress(shown, transfers, exports), failed = running.isEmpty(), converting = converting)
    }
    val allSaved = pageCount > 0 && (0 until pageCount).all { it in saved }
    return if (allSaved) WorkDownload.Saved(saved.getValue(0)) else WorkDownload.None
}

private fun progress(jobs: List<JobWithPages>, transfers: Map<String, Progress>, exports: Map<Long, ExportStep>): Float {
    val pages = jobs.sumOf { it.pages.size }
    if (pages == 0) return 0f
    return (jobs.sumOf { jobProgress(it, transfers, exports).toDouble() * it.pages.size } / pages).toFloat()
}
