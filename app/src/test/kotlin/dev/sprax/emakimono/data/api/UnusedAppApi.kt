package dev.sprax.emakimono.data.api

import dev.sprax.emakimono.data.model.Animation
import dev.sprax.emakimono.data.model.RankingMode
import dev.sprax.emakimono.data.model.SearchSort
import dev.sprax.emakimono.data.model.SearchTarget
import dev.sprax.emakimono.data.model.Tag
import dev.sprax.emakimono.data.model.UserWorkType

abstract class UnusedAppApi : AppApi {
    override suspend fun recommended(): WorkPageResult = error("unused")
    override suspend fun next(url: String): WorkPageResult = error("unused")
    override suspend fun like(workId: Long, private: Boolean): Unit = error("unused")
    override suspend fun unlike(workId: Long): Unit = error("unused")
    override suspend fun follow(userId: Long, private: Boolean): Unit = error("unused")
    override suspend fun unfollow(userId: Long): Unit = error("unused")
    override suspend fun work(workId: Long): WorkResult = error("unused")
    override suspend fun related(workId: Long): WorkPageResult = error("unused")
    override suspend fun userWorks(userId: Long, type: UserWorkType): WorkPageResult = error("unused")
    override suspend fun following(): WorkPageResult = error("unused")
    override suspend fun ranking(mode: RankingMode): WorkPageResult = error("unused")
    override suspend fun bookmarks(userId: Long, private: Boolean): WorkPageResult = error("unused")
    override suspend fun searchWorks(word: String, sort: SearchSort, target: SearchTarget): WorkPageResult = error("unused")
    override suspend fun seriesWorks(seriesId: Long): WorkPageResult = error("unused")
    override suspend fun recommendedUsers(): UserPageResult = error("unused")
    override suspend fun searchUsers(word: String): UserPageResult = error("unused")
    override suspend fun followedUsers(userId: Long, private: Boolean): UserPageResult = error("unused")
    override suspend fun nextUsers(url: String): UserPageResult = error("unused")
    override suspend fun userDetail(userId: Long): ProfileResult = error("unused")
    override suspend fun userSeries(userId: Long): SeriesListResult = error("unused")
    override suspend fun nextSeries(url: String): SeriesListResult = error("unused")
    override suspend fun seriesPlace(workId: Long): SeriesPlaceResult = error("unused")
    override suspend fun watch(seriesId: Long): Unit = error("unused")
    override suspend fun unwatch(seriesId: Long): Unit = error("unused")
    override suspend fun trendingTags(): TrendingResult = error("unused")
    override suspend fun autocomplete(word: String): List<Tag> = error("unused")
    override suspend fun animation(workId: Long): Animation = error("unused")
}
