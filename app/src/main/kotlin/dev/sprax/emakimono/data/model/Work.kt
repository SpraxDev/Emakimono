package dev.sprax.emakimono.data.model

data class Tag(val name: String, val translated: String?) {
    val display: String get() = translated ?: name
}

data class User(
    val id: Long,
    val name: String,
    val account: String,
    val avatarUrl: String,
    val isFollowed: Boolean,
)

enum class WorkType { Illust, Manga, Ugoira }

data class WorkPage(
    val squareUrl: String,
    val mediumUrl: String,
    val largeUrl: String,
    val originalUrl: String,
) {
    val viewerUrl: String get() = largeUrl.replace("/c/600x1200_90", "")
}

data class Work(
    val id: Long,
    val title: String,
    val type: WorkType,
    val userId: Long,
    val pages: List<WorkPage>,
    val width: Int,
    val height: Int,
    val tags: List<Tag>,
    val caption: String,
    val createDate: String,
    val isBookmarked: Boolean,
    val totalBookmarks: Int,
    val seriesId: Long?,
    val seriesTitle: String?,
)

data class Series(
    val id: Long,
    val title: String,
    val coverUrl: String,
    val workCount: Int,
    val userId: Long,
    val watched: Boolean?,
)

data class UserProfile(val illustCount: Int, val mangaCount: Int, val seriesCount: Int)

data class SeriesPlace(val series: Series, val part: Int, val previousId: Long?, val nextId: Long?)

enum class RankingMode(val api: String) { Daily("day"), Weekly("week"), Monthly("month") }

enum class SearchSort(val api: String) { Newest("date_desc"), Oldest("date_asc"), Popular("popular_desc") }

enum class SearchTarget(val api: String) {
    PartialTag("partial_match_for_tags"),
    ExactTag("exact_match_for_tags"),
    TitleAndCaption("title_and_caption"),
}

enum class UserWorkType(val api: String) { Illust("illust"), Manga("manga") }
