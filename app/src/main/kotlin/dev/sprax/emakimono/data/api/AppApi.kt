package dev.sprax.emakimono.data.api

import dev.sprax.emakimono.data.model.Animation
import dev.sprax.emakimono.data.model.RankingMode
import dev.sprax.emakimono.data.model.SearchSort
import dev.sprax.emakimono.data.model.SearchTarget
import dev.sprax.emakimono.data.model.Tag
import dev.sprax.emakimono.data.model.UserWorkType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Url

interface AppApi {
    suspend fun recommended(): WorkPageResult
    suspend fun next(url: String): WorkPageResult
    suspend fun like(workId: Long, private: Boolean)
    suspend fun unlike(workId: Long)
    suspend fun follow(userId: Long, private: Boolean)
    suspend fun unfollow(userId: Long)
    suspend fun work(workId: Long): WorkResult
    suspend fun related(workId: Long): WorkPageResult
    suspend fun userWorks(userId: Long, type: UserWorkType): WorkPageResult
    suspend fun following(): WorkPageResult
    suspend fun ranking(mode: RankingMode): WorkPageResult
    suspend fun bookmarks(userId: Long, private: Boolean): WorkPageResult
    suspend fun searchWorks(word: String, sort: SearchSort, target: SearchTarget): WorkPageResult
    suspend fun seriesWorks(seriesId: Long): WorkPageResult
    suspend fun recommendedUsers(): UserPageResult
    suspend fun searchUsers(word: String): UserPageResult
    suspend fun followedUsers(userId: Long, private: Boolean): UserPageResult
    suspend fun nextUsers(url: String): UserPageResult
    suspend fun userDetail(userId: Long): ProfileResult
    suspend fun userSeries(userId: Long): SeriesListResult
    suspend fun nextSeries(url: String): SeriesListResult
    suspend fun seriesPlace(workId: Long): SeriesPlaceResult
    suspend fun watch(seriesId: Long)
    suspend fun unwatch(seriesId: Long)
    suspend fun trendingTags(): TrendingResult
    suspend fun autocomplete(word: String): List<Tag>
    suspend fun animation(workId: Long): Animation
}

private interface AppEndpoint {
    @GET("v1/illust/recommended")
    suspend fun recommended(
        @Query("filter") filter: String = "for_android",
        @Query("include_ranking_illusts") includeRanking: Boolean = true,
    ): RecommendedDto

    @GET
    suspend fun next(@Url url: String): RecommendedDto

    @FormUrlEncoded
    @POST("v2/illust/bookmark/add")
    suspend fun like(@Field("illust_id") workId: Long, @Field("restrict") restrict: String)

    @FormUrlEncoded
    @POST("v1/illust/bookmark/delete")
    suspend fun unlike(@Field("illust_id") workId: Long)

    @FormUrlEncoded
    @POST("v1/user/follow/add")
    suspend fun follow(@Field("user_id") userId: Long, @Field("restrict") restrict: String)

    @FormUrlEncoded
    @POST("v1/user/follow/delete")
    suspend fun unfollow(@Field("user_id") userId: Long)

    @GET("v1/illust/detail")
    suspend fun work(
        @Query("filter") filter: String = "for_android",
        @Query("illust_id") workId: Long,
    ): WorkDetailDto

    @GET("v2/illust/related")
    suspend fun related(
        @Query("filter") filter: String = "for_android",
        @Query("illust_id") workId: Long,
    ): RecommendedDto

    @GET("v1/user/illusts")
    suspend fun userWorks(
        @Query("filter") filter: String = "for_android",
        @Query("user_id") userId: Long,
        @Query("type") type: String = "illust",
    ): RecommendedDto

    @GET("v2/illust/follow")
    suspend fun following(@Query("restrict") restrict: String = "all"): RecommendedDto

    @GET("v1/illust/ranking")
    suspend fun ranking(
        @Query("filter") filter: String = "for_android",
        @Query("mode") mode: String,
    ): RecommendedDto

    @GET("v1/user/bookmarks/illust")
    suspend fun bookmarks(
        @Query("filter") filter: String = "for_android",
        @Query("user_id") userId: Long,
        @Query("restrict") restrict: String,
    ): RecommendedDto

    @GET("v1/search/illust")
    suspend fun searchWorks(
        @Query("filter") filter: String = "for_android",
        @Query("include_translated_tag_results") includeTranslated: Boolean = true,
        @Query("merge_plain_keyword_results") mergePlain: Boolean = true,
        @Query("word") word: String,
        @Query("sort") sort: String,
        @Query("search_target") target: String,
    ): RecommendedDto

    @GET("v1/illust/series")
    suspend fun seriesWorks(
        @Query("filter") filter: String = "for_android",
        @Query("illust_series_id") seriesId: Long,
    ): RecommendedDto

    @GET("v1/user/recommended")
    suspend fun recommendedUsers(@Query("filter") filter: String = "for_android"): UserPreviewsDto

    @GET("v1/search/user")
    suspend fun searchUsers(
        @Query("filter") filter: String = "for_android",
        @Query("word") word: String,
    ): UserPreviewsDto

    @GET("v1/user/following")
    suspend fun followedUsers(
        @Query("filter") filter: String = "for_android",
        @Query("user_id") userId: Long,
        @Query("restrict") restrict: String,
    ): UserPreviewsDto

    @GET
    suspend fun nextUsers(@Url url: String): UserPreviewsDto

    @GET("v1/user/detail")
    suspend fun userDetail(
        @Query("filter") filter: String = "for_android",
        @Query("user_id") userId: Long,
    ): UserDetailDto

    @GET("v1/user/illust-series")
    suspend fun userSeries(
        @Query("filter") filter: String = "for_android",
        @Query("user_id") userId: Long,
    ): UserSeriesDto

    @GET
    suspend fun nextSeries(@Url url: String): UserSeriesDto

    @GET("v1/illust-series/illust")
    suspend fun seriesPlace(
        @Query("filter") filter: String = "for_android",
        @Query("illust_id") workId: Long,
    ): SeriesPlaceDto

    @FormUrlEncoded
    @POST("v1/watchlist/manga/add")
    suspend fun watch(@Field("series_id") seriesId: Long)

    @FormUrlEncoded
    @POST("v1/watchlist/manga/delete")
    suspend fun unwatch(@Field("series_id") seriesId: Long)

    @GET("v1/trending-tags/illust")
    suspend fun trendingTags(@Query("filter") filter: String = "for_android"): TrendingDto

    @GET("v2/search/autocomplete")
    suspend fun autocomplete(
        @Query("merge_plain_keyword_results") mergePlain: Boolean = true,
        @Query("word") word: String,
    ): AutocompleteDto

    @GET("v1/ugoira/metadata")
    suspend fun animation(@Query("illust_id") workId: Long): UgoiraMetadataDto
}

fun appApi(client: OkHttpClient, baseUrl: String = "https://app-api.pixiv.net/"): AppApi {
    val endpoint = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(PixivJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(AppEndpoint::class.java)
    return object : AppApi {
        override suspend fun recommended() = endpoint.recommended().toResult()
        override suspend fun next(url: String) = endpoint.next(url).toResult()
        override suspend fun like(workId: Long, private: Boolean) = endpoint.like(workId, restrict(private))
        override suspend fun unlike(workId: Long) = endpoint.unlike(workId)
        override suspend fun follow(userId: Long, private: Boolean) = endpoint.follow(userId, restrict(private))
        override suspend fun unfollow(userId: Long) = endpoint.unfollow(userId)
        override suspend fun work(workId: Long) = endpoint.work(workId = workId).toResult()
        override suspend fun related(workId: Long) = endpoint.related(workId = workId).toResult()
        override suspend fun userWorks(userId: Long, type: UserWorkType) =
            endpoint.userWorks(userId = userId, type = type.api).toResult()
        override suspend fun following() = endpoint.following().toResult()
        override suspend fun ranking(mode: RankingMode) = endpoint.ranking(mode = mode.api).toResult()
        override suspend fun bookmarks(userId: Long, private: Boolean) =
            endpoint.bookmarks(userId = userId, restrict = restrict(private)).toResult()
        override suspend fun searchWorks(word: String, sort: SearchSort, target: SearchTarget) =
            endpoint.searchWorks(word = word, sort = sort.api, target = target.api).toResult()
        override suspend fun seriesWorks(seriesId: Long) = endpoint.seriesWorks(seriesId = seriesId).toResult()
        override suspend fun recommendedUsers() = endpoint.recommendedUsers().toResult()
        override suspend fun searchUsers(word: String) = endpoint.searchUsers(word = word).toResult()
        override suspend fun followedUsers(userId: Long, private: Boolean) =
            endpoint.followedUsers(userId = userId, restrict = restrict(private)).toResult()
        override suspend fun nextUsers(url: String) = endpoint.nextUsers(url).toResult()
        override suspend fun userDetail(userId: Long) = endpoint.userDetail(userId = userId).toResult()
        override suspend fun userSeries(userId: Long) = endpoint.userSeries(userId = userId).toResult()
        override suspend fun nextSeries(url: String) = endpoint.nextSeries(url).toResult()
        override suspend fun seriesPlace(workId: Long) = endpoint.seriesPlace(workId = workId).toResult()
        override suspend fun watch(seriesId: Long) = endpoint.watch(seriesId)
        override suspend fun unwatch(seriesId: Long) = endpoint.unwatch(seriesId)
        override suspend fun trendingTags() = endpoint.trendingTags().toResult()
        override suspend fun autocomplete(word: String) =
            endpoint.autocomplete(word = word).tags.map { Tag(it.name, it.translatedName) }
        override suspend fun animation(workId: Long) = endpoint.animation(workId).toAnimation()
    }
}

private fun restrict(private: Boolean) = if (private) "private" else "public"
