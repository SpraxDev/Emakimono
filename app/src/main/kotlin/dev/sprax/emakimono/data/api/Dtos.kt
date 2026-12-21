package dev.sprax.emakimono.data.api

import dev.sprax.emakimono.data.model.Animation
import dev.sprax.emakimono.data.model.AnimationFrame
import dev.sprax.emakimono.data.model.Series
import dev.sprax.emakimono.data.model.SeriesPlace
import dev.sprax.emakimono.data.model.Tag
import dev.sprax.emakimono.data.model.User
import dev.sprax.emakimono.data.model.UserProfile
import dev.sprax.emakimono.data.model.Work
import dev.sprax.emakimono.data.model.WorkPage
import dev.sprax.emakimono.data.model.WorkType
import kotlinx.serialization.SerialName
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

data class WorkPageResult(
    val works: List<Work>,
    val users: List<User>,
    val ranking: List<Work>,
    val nextUrl: String?,
    val series: Series? = null,
)

data class WorkResult(val work: Work, val user: User)

data class UserPageResult(
    val users: List<User>,
    val works: List<Work>,
    val previews: Map<Long, List<Long>>,
    val nextUrl: String?,
)

data class ProfileResult(val user: User, val profile: UserProfile)

data class SeriesListResult(val series: List<Series>, val users: List<User>, val nextUrl: String?)

data class SeriesPlaceResult(val place: SeriesPlace, val works: List<Work>, val users: List<User>)

data class TrendingTag(val tag: Tag, val work: Work)

data class TrendingResult(val tags: List<TrendingTag>, val users: List<User>)

@Serializable
data class RecommendedDto(
    val illusts: List<JsonElement> = emptyList(),
    @SerialName("ranking_illusts") val rankingIllusts: List<JsonElement> = emptyList(),
    @SerialName("next_url") val nextUrl: String? = null,
    @SerialName("illust_series_detail") val seriesDetail: SeriesDetailDto? = null,
) {
    fun toResult(): WorkPageResult {
        val feed = illusts.mapNotNull(::parseWork)
        val ranking = rankingIllusts.mapNotNull(::parseWork)
        return WorkPageResult(
            works = feed.map { it.first },
            users = (feed + ranking).map { it.second }.distinctBy { it.id },
            ranking = ranking.map { it.first },
            nextUrl = nextUrl,
            series = seriesDetail?.toSeries(),
        )
    }
}

@Serializable
data class ImageUrlsDto(
    @SerialName("square_medium") val squareMedium: String,
    val medium: String,
    val large: String,
    val original: String? = null,
)

@Serializable
data class UserDto(
    val id: Long,
    val name: String,
    val account: String,
    @SerialName("profile_image_urls") val profileImageUrls: AvatarDto,
    @SerialName("is_followed") val isFollowed: Boolean = false,
)

@Serializable
data class AvatarDto(val medium: String)

@Serializable
data class TagDto(val name: String, @SerialName("translated_name") val translatedName: String? = null)

@Serializable
data class SeriesDto(val id: Long, val title: String? = null)

@Serializable
data class SinglePageDto(@SerialName("original_image_url") val originalImageUrl: String? = null)

@Serializable
data class MetaPageDto(@SerialName("image_urls") val imageUrls: ImageUrlsDto)

@Serializable
data class WorkDto(
    val id: Long,
    val title: String,
    val type: String = "illust",
    @SerialName("image_urls") val imageUrls: ImageUrlsDto,
    val user: UserDto,
    val caption: String = "",
    val tags: List<TagDto> = emptyList(),
    @SerialName("create_date") val createDate: String = "",
    @SerialName("page_count") val pageCount: Int = 1,
    val width: Int = 0,
    val height: Int = 0,
    val series: SeriesDto? = null,
    @SerialName("meta_single_page") val metaSinglePage: SinglePageDto? = null,
    @SerialName("meta_pages") val metaPages: List<MetaPageDto> = emptyList(),
    @SerialName("total_bookmarks") val totalBookmarks: Int = 0,
    @SerialName("is_bookmarked") val isBookmarked: Boolean = false,
)

@Serializable
data class WorkDetailDto(val illust: WorkDto) {
    fun toResult() = WorkResult(illust.toWork(), illust.user.toUser())
}

private fun parseWork(element: JsonElement): Pair<Work, User>? = runCatching {
    PixivJson.decodeFromJsonElement(WorkDto.serializer(), element).let { it.toWork() to it.user.toUser() }
}.getOrNull()

private fun UserDto.toUser() = User(id, name, account, profileImageUrls.medium, isFollowed)

private fun ImageUrlsDto.toPage() = WorkPage(squareMedium, medium, large, original ?: large)

private fun WorkDto.toPages(): List<WorkPage> =
    if (metaPages.isEmpty()) {
        listOf(imageUrls.copy(original = metaSinglePage?.originalImageUrl).toPage())
    } else {
        metaPages.map { it.imageUrls.toPage() }
    }

private fun WorkDto.toType() = when (type) {
    "manga" -> WorkType.Manga
    "ugoira" -> WorkType.Ugoira
    else -> WorkType.Illust
}

private fun WorkDto.toWork() = Work(
    id = id,
    title = title,
    type = toType(),
    userId = user.id,
    pages = toPages(),
    width = width,
    height = height,
    tags = tags.map { Tag(it.name, it.translatedName) },
    caption = caption,
    createDate = createDate,
    isBookmarked = isBookmarked,
    totalBookmarks = totalBookmarks,
    seriesId = series?.id,
    seriesTitle = series?.title,
)

@Serializable
data class CoverDto(val medium: String)

@Serializable
data class SeriesDetailDto(
    val id: Long,
    val title: String,
    @SerialName("cover_image_urls") val coverImageUrls: CoverDto,
    @SerialName("series_work_count") val seriesWorkCount: Int = 0,
    val user: UserDto,
    @SerialName("watchlist_added") val watchlistAdded: Boolean? = null,
)

private fun SeriesDetailDto.toSeries() =
    Series(id, title, coverImageUrls.medium, seriesWorkCount, user.id, watchlistAdded)

@Serializable
data class UserPreviewDto(val user: UserDto, val illusts: List<JsonElement> = emptyList())

@Serializable
data class UserPreviewsDto(
    @SerialName("user_previews") val userPreviews: List<JsonElement> = emptyList(),
    @SerialName("next_url") val nextUrl: String? = null,
) {
    fun toResult(): UserPageResult {
        val previews = userPreviews.mapNotNull {
            runCatching { PixivJson.decodeFromJsonElement(UserPreviewDto.serializer(), it) }.getOrNull()
        }
        val worksByUser = previews.map { preview -> preview.user.id to preview.illusts.mapNotNull(::parseWork).map { it.first } }
        return UserPageResult(
            users = previews.map { it.user.toUser() },
            works = worksByUser.flatMap { it.second }.distinctBy { it.id },
            previews = worksByUser.associate { (userId, works) -> userId to works.map { it.id } },
            nextUrl = nextUrl,
        )
    }
}

@Serializable
data class ProfileStatsDto(
    @SerialName("total_illusts") val totalIllusts: Int = 0,
    @SerialName("total_manga") val totalManga: Int = 0,
    @SerialName("total_illust_series") val totalIllustSeries: Int = 0,
)

@Serializable
data class UserDetailDto(val user: UserDto, val profile: ProfileStatsDto = ProfileStatsDto()) {
    fun toResult() = ProfileResult(
        user = user.toUser(),
        profile = UserProfile(profile.totalIllusts, profile.totalManga, profile.totalIllustSeries),
    )
}

@Serializable
data class UserSeriesDto(
    @SerialName("illust_series_details") val details: List<JsonElement> = emptyList(),
    @SerialName("next_url") val nextUrl: String? = null,
) {
    fun toResult(): SeriesListResult {
        val parsed = details.mapNotNull {
            runCatching { PixivJson.decodeFromJsonElement(SeriesDetailDto.serializer(), it) }.getOrNull()
        }
        return SeriesListResult(
            series = parsed.map { it.toSeries() },
            users = parsed.map { it.user.toUser() }.distinctBy { it.id },
            nextUrl = nextUrl,
        )
    }
}

@Serializable
data class SeriesContextDto(
    @SerialName("content_order") val contentOrder: Int,
    val prev: JsonElement? = null,
    val next: JsonElement? = null,
)

@Serializable
data class SeriesPlaceDto(
    @SerialName("illust_series_detail") val detail: SeriesDetailDto,
    @SerialName("illust_series_context") val context: SeriesContextDto,
) {
    fun toResult(): SeriesPlaceResult {
        val previous = context.prev?.let(::parseWork)
        val next = context.next?.let(::parseWork)
        val neighbours = listOfNotNull(previous, next)
        return SeriesPlaceResult(
            place = SeriesPlace(detail.toSeries(), context.contentOrder, previous?.first?.id, next?.first?.id),
            works = neighbours.map { it.first },
            users = (listOf(detail.user.toUser()) + neighbours.map { it.second }).distinctBy { it.id },
        )
    }
}

@Serializable
data class TrendTagDto(
    val tag: String,
    @SerialName("translated_name") val translatedName: String? = null,
    val illust: JsonElement,
)

@Serializable
data class TrendingDto(@SerialName("trend_tags") val trendTags: List<JsonElement> = emptyList()) {
    fun toResult(): TrendingResult {
        val parsed = trendTags.mapNotNull { element ->
            runCatching {
                val dto = PixivJson.decodeFromJsonElement(TrendTagDto.serializer(), element)
                val (work, user) = parseWork(dto.illust)!!
                TrendingTag(Tag(dto.tag, dto.translatedName), work) to user
            }.getOrNull()
        }
        return TrendingResult(parsed.map { it.first }, parsed.map { it.second }.distinctBy { it.id })
    }
}

@Serializable
data class AutocompleteDto(val tags: List<TagDto> = emptyList())

@Serializable
data class UgoiraMetadataDto(@SerialName("ugoira_metadata") val metadata: UgoiraDto) {
    fun toAnimation(): Animation {
        if (metadata.frames.isEmpty()) throw SerializationException("Animation without frames")
        return Animation(
            metadata.zipUrls.medium,
            metadata.frames.map { AnimationFrame(it.file, maxOf(it.delay, 1)) },
        )
    }
}

@Serializable
data class UgoiraDto(
    @SerialName("zip_urls") val zipUrls: UgoiraZipDto,
    val frames: List<UgoiraFrameDto>,
)

@Serializable
data class UgoiraZipDto(val medium: String)

@Serializable
data class UgoiraFrameDto(val file: String, val delay: Int)
