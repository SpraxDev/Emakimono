package dev.sprax.emakimono.download

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Transaction
    @Query("SELECT * FROM jobs ORDER BY id")
    fun observeJobs(): Flow<List<JobWithPages>>

    @Transaction
    @Query("SELECT * FROM jobs ORDER BY id")
    suspend fun jobs(): List<JobWithPages>

    @Insert
    suspend fun insertJobRow(job: JobRow): Long

    @Insert
    suspend fun insertPages(pages: List<PageRow>)

    @Transaction
    suspend fun insertJob(job: JobRow, pages: List<PageRow>): Long {
        val id = insertJobRow(job)
        insertPages(pages.sortedBy { it.page }.map { it.copy(jobId = id) })
        return id
    }

    @Query("UPDATE jobs SET state = :state, error = :error WHERE id = :id")
    suspend fun setJobState(id: Long, state: JobState, error: String? = null)

    @Query("UPDATE jobs SET note = :note WHERE id = :id")
    suspend fun setJobNote(id: Long, note: String?)

    @Query("UPDATE pages SET state = :state, savedUri = :savedUri WHERE jobId = :jobId AND page = :page")
    suspend fun setPageState(jobId: Long, page: Int, state: PageState, savedUri: String? = null)

    @Query("DELETE FROM jobs WHERE id = :id")
    suspend fun deleteJob(id: Long)

    @Query("DELETE FROM jobs WHERE state = :state")
    suspend fun deleteJobsIn(state: JobState)

    @Query("UPDATE jobs SET state = :to WHERE state = :from")
    suspend fun moveJobs(from: JobState, to: JobState)
}
