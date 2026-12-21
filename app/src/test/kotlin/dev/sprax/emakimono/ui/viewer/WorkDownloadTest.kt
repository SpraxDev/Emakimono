package dev.sprax.emakimono.ui.viewer

import dev.sprax.emakimono.animation.ExportStep
import dev.sprax.emakimono.download.JobRow
import dev.sprax.emakimono.download.JobState
import dev.sprax.emakimono.download.JobWithPages
import dev.sprax.emakimono.download.PageRow
import dev.sprax.emakimono.download.PageState
import dev.sprax.emakimono.download.Progress
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkDownloadTest {
    private fun url(page: Int) = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/1000_p$page.png"

    private fun job(id: Long, state: JobState, pages: Map<Int, PageState>) = JobWithPages(
        JobRow(id, 1000, "Title", "Artist", "", pageCount = 4, state = state, error = null),
        pages.map { (page, pageState) -> PageRow(id, page, url(page), pageState, null) },
    )

    @Test fun none_without_jobs_and_files() {
        assertEquals(WorkDownload.None, workDownload(2, emptyList(), emptyMap(), emptyMap()))
    }

    @Test fun saved_only_when_every_page_has_a_file() {
        val some = mapOf(0 to "content://media/1", 2 to "content://media/3")
        assertEquals(WorkDownload.None, workDownload(3, emptyList(), some, emptyMap()))
        val all = some + (1 to "content://media/2")
        assertEquals(WorkDownload.Saved("content://media/1"), workDownload(3, emptyList(), all, emptyMap()))
    }

    @Test fun active_with_progress_while_a_job_is_unfinished() {
        val jobs = listOf(
            job(1, JobState.Downloading, mapOf(0 to PageState.Done, 1 to PageState.Waiting, 2 to PageState.Waiting, 3 to PageState.Waiting)),
        )
        val transfers = mapOf(url(1) to Progress(bytes = 50, total = 100))
        assertEquals(WorkDownload.Active(0.375f, failed = false), workDownload(4, jobs, mapOf(0 to "content://media/1"), transfers))
    }

    @Test fun a_failed_job_is_active_and_failed() {
        val failed = job(1, JobState.Failed, mapOf(0 to PageState.Done, 1 to PageState.Failed))
        assertEquals(WorkDownload.Active(0.5f, failed = true), workDownload(2, listOf(failed), emptyMap(), emptyMap()))
        val running = job(2, JobState.Waiting, mapOf(1 to PageState.Waiting))
        assertEquals(WorkDownload.Active(0f, failed = false), workDownload(2, listOf(failed, running), emptyMap(), emptyMap()))
    }

    @Test fun a_deleted_file_makes_a_saved_work_none_again() {
        val done = listOf(job(1, JobState.Done, mapOf(0 to PageState.Done, 1 to PageState.Done)))
        val saved = mapOf(0 to "content://media/1", 1 to "content://media/2")
        assertEquals(WorkDownload.Saved("content://media/1"), workDownload(2, done, saved, emptyMap()))
        assertEquals(WorkDownload.None, workDownload(2, done, saved - 0, emptyMap()))
    }

    @Test fun an_animation_progresses_through_loading_and_converting() {
        val animationUrl = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/1000_ugoira0.jpg"
        val job = JobWithPages(
            JobRow(1, 1000, "Title", "Artist", "", pageCount = 1, state = JobState.Downloading, error = null),
            listOf(PageRow(1, 0, animationUrl, PageState.Waiting, null)),
        )
        fun at(exports: Map<Long, ExportStep>) = workDownload(1, listOf(job), emptyMap(), emptyMap(), exports)

        assertEquals(WorkDownload.Active(0.25f, failed = false), at(mapOf(1000L to ExportStep.Loading(Progress(50, 100)))))
        assertEquals(WorkDownload.Active(0.75f, failed = false, converting = true), at(mapOf(1000L to ExportStep.Converting(5, 10))))
        assertEquals(WorkDownload.Active(0f, failed = false), at(emptyMap()))
    }
}
