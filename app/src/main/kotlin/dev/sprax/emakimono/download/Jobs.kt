package dev.sprax.emakimono.download

import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.PrimaryKey
import androidx.room3.Relation

enum class JobState { Waiting, Downloading, Paused, Failed, Done }

enum class PageState { Waiting, Done, Failed }

@Entity(tableName = "jobs")
data class JobRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workId: Long,
    val title: String,
    val artistName: String,
    val thumbUrl: String,
    val pageCount: Int,
    val state: JobState,
    val error: String?,
    val width: Int = 0,
    val height: Int = 0,
    val note: String? = null,
)

@Entity(
    tableName = "pages",
    primaryKeys = ["jobId", "page"],
    foreignKeys = [
        ForeignKey(
            entity = JobRow::class,
            parentColumns = ["id"],
            childColumns = ["jobId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PageRow(
    val jobId: Long,
    val page: Int,
    val url: String,
    val state: PageState,
    val savedUri: String?,
)

data class JobWithPages(
    @Embedded val job: JobRow,
    @Relation(parentColumns = ["id"], entityColumns = ["jobId"]) val unorderedPages: List<PageRow>,
) {
    val pages: List<PageRow> get() = unorderedPages.sortedBy { it.page }
}
