package dev.sprax.emakimono.download

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

class FakeDownloadDao : DownloadDao {
    private val rows = MutableStateFlow<List<JobWithPages>>(emptyList())
    private val lastId = AtomicLong()
    var onCall: suspend (String) -> Unit = {}

    override fun observeJobs(): Flow<List<JobWithPages>> = rows.map { it.sortedBy { j -> j.job.id } }

    override suspend fun jobs(): List<JobWithPages> {
        onCall("jobs")
        return rows.value.sortedBy { it.job.id }
    }

    override suspend fun insertJobRow(job: JobRow): Long = error("use insertJob")

    override suspend fun insertPages(pages: List<PageRow>) = error("use insertJob")

    override suspend fun insertJob(job: JobRow, pages: List<PageRow>): Long {
        val id = lastId.incrementAndGet()
        val stored = pages.sortedBy { it.page }.map { it.copy(jobId = id) }
        rows.update { it + JobWithPages(job.copy(id = id), stored) }
        return id
    }

    override suspend fun setJobState(id: Long, state: JobState, error: String?) {
        onCall("setJobState $id $state")
        updateJobs({ it.id == id }) { it.copy(state = state, error = error) }
    }

    override suspend fun setJobNote(id: Long, note: String?) {
        updateJobs({ it.id == id }) { it.copy(note = note) }
    }

    override suspend fun setPageState(jobId: Long, page: Int, state: PageState, savedUri: String?) {
        onCall("setPageState $jobId $page $state")
        rows.update { all ->
            all.map { row ->
                if (row.job.id != jobId) row
                else row.copy(unorderedPages = row.unorderedPages.map { if (it.page == page) it.copy(state = state, savedUri = savedUri) else it })
            }
        }
    }

    override suspend fun deleteJob(id: Long) {
        rows.update { all -> all.filter { it.job.id != id } }
    }

    override suspend fun deleteJobsIn(state: JobState) {
        rows.update { all -> all.filter { it.job.state != state } }
    }

    override suspend fun moveJobs(from: JobState, to: JobState) {
        onCall("moveJobs $from $to")
        updateJobs({ it.state == from }) { it.copy(state = to) }
    }

    private fun updateJobs(matches: (JobRow) -> Boolean, change: (JobRow) -> JobRow) {
        rows.update { all -> all.map { if (matches(it.job)) it.copy(job = change(it.job)) else it } }
    }
}
