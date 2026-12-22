package dev.sprax.emakimono

import android.content.Context
import android.os.SystemClock
import android.os.Build
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.annotation.ExperimentalCoilApi
import coil3.network.DeDupeConcurrentRequestStrategy
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.sprax.emakimono.animation.AnimationExport
import dev.sprax.emakimono.animation.Animations
import dev.sprax.emakimono.animation.OriginalExport
import dev.sprax.emakimono.animation.encodeMp4
import dev.sprax.emakimono.animation.encodeOriginalMp4
import dev.sprax.emakimono.animation.usesOriginalFrames
import dev.sprax.emakimono.auth.Session
import dev.sprax.emakimono.auth.SessionManager
import dev.sprax.emakimono.auth.TokenStore
import dev.sprax.emakimono.auth.authApi
import dev.sprax.emakimono.auth.clearLoginWebData
import dev.sprax.emakimono.data.api.AppApi
import dev.sprax.emakimono.data.api.AuthInterceptor
import dev.sprax.emakimono.data.api.HttpClients
import dev.sprax.emakimono.data.api.ImageReferer
import dev.sprax.emakimono.data.api.PixivHeaders
import dev.sprax.emakimono.data.api.RateGate
import dev.sprax.emakimono.data.api.UserPageResult
import dev.sprax.emakimono.data.api.WorkPageResult
import dev.sprax.emakimono.data.api.appendCappedLine
import dev.sprax.emakimono.data.api.appApi
import dev.sprax.emakimono.data.api.formatWait
import dev.sprax.emakimono.data.api.gatedApiCall
import dev.sprax.emakimono.data.feed.ArtistFeeds
import dev.sprax.emakimono.data.feed.Feed
import dev.sprax.emakimono.data.feed.FeedRegistry
import dev.sprax.emakimono.data.feed.RecommendedFeed
import dev.sprax.emakimono.data.feed.UserFeed
import dev.sprax.emakimono.data.feed.fixedFeed
import dev.sprax.emakimono.data.model.RankingMode
import dev.sprax.emakimono.data.model.SearchSort
import dev.sprax.emakimono.data.model.SearchTarget
import dev.sprax.emakimono.data.model.UserWorkType
import dev.sprax.emakimono.data.model.workIdOf
import dev.sprax.emakimono.data.settings.LocalSettings
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.data.store.Mutations
import dev.sprax.emakimono.download.CoilOriginalCache
import dev.sprax.emakimono.download.DownloadDb
import dev.sprax.emakimono.download.DownloadQueue
import dev.sprax.emakimono.download.Downloads
import dev.sprax.emakimono.download.FetchedPage
import dev.sprax.emakimono.download.JobRow
import dev.sprax.emakimono.download.MediaStoreSavedFiles
import dev.sprax.emakimono.download.Originals
import dev.sprax.emakimono.download.SavedFiles
import dev.sprax.emakimono.download.downloadTo
import dev.sprax.emakimono.download.gatedPageFetcher
import dev.sprax.emakimono.download.onlineState
import dev.sprax.emakimono.download.startDownloadService
import dev.sprax.emakimono.download.unmeteredState
import dev.sprax.emakimono.ui.common.CalmFetcherFactory
import dev.sprax.emakimono.ui.common.Messages
import dev.sprax.emakimono.ui.common.TileDownloads
import dev.sprax.emakimono.ui.viewer.OriginalFetcher
import dev.sprax.emakimono.ui.viewer.Sharer
import dev.sprax.emakimono.ui.viewer.headSize
import dev.sprax.emakimono.update.FORGE_URL
import dev.sprax.emakimono.update.ForgeReleases
import dev.sprax.emakimono.update.Updates
import dev.sprax.emakimono.update.updateClient
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoilApi::class)
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val headers = PixivHeaders(Build.VERSION.RELEASE, Build.MODEL)

    private val dataStore = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { appContext.preferencesDataStoreFile("session") },
    )

    val settings = LocalSettings(
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            produceFile = { appContext.preferencesDataStoreFile("settings") },
        ),
    )

    private val stored = runBlocking { settings.atStart() }

    val startedCacheSize = stored.cacheSize

    private val authClient = HttpClients.base().newBuilder().addInterceptor(headers).build()

    val sessions = SessionManager(TokenStore(dataStore), authApi(authClient), scope)

    private val rateLimitLog = appContext.filesDir.resolve("rate-limit.log")

    val apiGate = RateGate("app-api.pixiv.net", System::currentTimeMillis, ::logRateLimit)
    val imageGate = RateGate("i.pximg.net", System::currentTimeMillis, ::logRateLimit)

    private val browseClient = HttpClients.browse(
        HttpClients.base(),
        headers,
        AuthInterceptor(sessions),
        ImageReferer(),
        listOf(apiGate, imageGate),
    )

    private val downloadClient = HttpClients.download(HttpClients.base(), ImageReferer(), listOf(imageGate))

    val store = EntityStore(stored.privateFollows, stored.privateLikes)

    init {
        scope.storePrivateFollows(store, settings)
        scope.storePrivateLikes(store, settings)
        // A session that ended just before the process did leaves its account's data behind.
        scope.launch {
            forgetAccountDataWithoutSession(sessions.ready, sessions.session) {
                store.clear()
                settings.clearRecentSearches()
            }
        }
    }

    val appApi: AppApi = appApi(browseClient)

    private val downloadDb = Room.databaseBuilder<DownloadDb>(appContext, "downloads.db").setDriver(AndroidSQLiteDriver()).build()

    val downloadDao = downloadDb.downloads()

    private val fileNaming = settings.fileNaming.stateIn(scope, SharingStarted.Eagerly, stored.fileNaming)

    val savedFiles: SavedFiles = MediaStoreSavedFiles(appContext.contentResolver) { fileNaming.value }

    val messages = Messages()

    val mutations = Mutations(store, appApi, messages, scope) {
        apiGate.remainingSeconds().takeIf { it > 0 }?.let(::formatWait)
    }

    val feeds = FeedRegistry()

    val imageLoader: ImageLoader = ImageLoader.Builder(appContext)
        .components {
            add(OriginalFetcher.Factory { url -> originalForViewing(url) })
            add(
                CalmFetcherFactory(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { browseClient },
                        concurrentRequestStrategy = { DeDupeConcurrentRequestStrategy() },
                    ),
                ),
            )
        }
        .diskCache {
            DiskCache.Builder()
                .directory(appContext.cacheDir.resolve("images"))
                .maxSizeBytes(startedCacheSize.bytes)
                .build()
        }
        .build()

    val originals = Originals(
        CoilOriginalCache(checkNotNull(imageLoader.diskCache)),
        appContext.cacheDir.resolve("transfers"),
        scope,
    )

    val animations = Animations(
        { workId -> gatedApiCall(apiGate) { appApi.animation(workId) } },
        ::originalForViewing,
        originals.progress,
        listOf(apiGate, imageGate),
    )

    private val encoding = Mutex()

    private val export = AnimationExport(
        animations::metadata,
        ::originalForDownload,
        ::encodeMp4,
        appContext.cacheDir.resolve("animations"),
        originals.progress,
        scope,
        encoding,
    )

    private val originalExport = OriginalExport(
        animations::metadata,
        { url, into -> downloadTo(downloadClient, url, into) },
        ::encodeOriginalMp4,
        export::mp4,
        appContext.cacheDir.resolve("frames"),
        encoding,
    )

    init {
        scope.launch(Dispatchers.IO) {
            originals.sweepOldParts()
            export.sweep()
            originalExport.sweep()
        }
    }

    val sharer = Sharer(appContext, imageLoader, ::cachedImageFile, ::originalForViewing, savedFiles::pages, export::mp4, messages)

    val online = onlineState(appContext, scope)

    val unmetered = unmeteredState(appContext, scope)

    val downloads = Downloads(
        DownloadQueue(
            dao = downloadDao,
            fetcher = gatedPageFetcher(imageGate, ::pageForDownload),
            saved = savedFiles,
            online = online,
            awaitGate = {
                apiGate.awaitOpen()
                imageGate.awaitOpen()
            },
            scope = scope,
            parallel = settings.parallelDownloads.stateIn(scope, SharingStarted.Eagerly, stored.parallelDownloads),
            discard = originalExport::discard,
        ),
        downloadDao,
        originals,
        combine(export.steps, originalExport.steps) { zip, original -> zip + original }.stateIn(scope, SharingStarted.Eagerly, emptyMap()),
        online,
        { startDownloadService(appContext) },
        scope,
    )

    private val versionName = appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName.orEmpty()

    val updates = Updates(
        settings,
        ForgeReleases(updateClient(), FORGE_URL, versionName)::latestVersion,
        versionName,
        online,
        System::currentTimeMillis,
        scope,
    )

    val openDownloadsRequests = OneShotRequest()

    val tileDownloads = TileDownloads(store, downloads::enqueue, savedFiles::pages, messages, scope)

    val pendingLink = PendingLink()

    private fun logRateLimit(line: String) = synchronized(rateLimitLog) { appendCappedLine(rateLimitLog, line) }

    suspend fun originalForViewing(url: String) = originals.fetch(url, browseClient)

    suspend fun originalForDownload(url: String) = originals.fetch(url, downloadClient)

    private suspend fun pageForDownload(url: String, job: JobRow): FetchedPage {
        val animationId = workIdOf(url) ?: return FetchedPage(originalForDownload(url))
        if (usesOriginalFrames(settings.animationFormat.first(), job.width, job.height)) return originalExport.mp4(animationId, url)
        return FetchedPage(export.mp4(animationId))
    }

    suspend fun cachedImageFile(url: String): File? =
        withContext(Dispatchers.IO) { imageLoader.diskCache?.openSnapshot(url)?.use { it.data.toFile() } }

    fun cacheUse(): Long = imageLoader.diskCache?.size ?: 0

    suspend fun clearImageCache() = withContext(Dispatchers.IO) {
        imageLoader.memoryCache?.clear()
        imageLoader.diskCache?.clear()
    }

    fun rateLimitLines(): List<String> = synchronized(rateLimitLog) {
        try {
            if (rateLimitLog.exists()) rateLimitLog.readLines().asReversed() else emptyList()
        } catch (_: IOException) {
            emptyList()
        }
    }

    suspend fun imageSize(url: String) = headSize(browseClient, url)

    fun recommendedFeed() = RecommendedFeed(store, appApi::recommended, appApi::next, apiGate::awaitOpen)

    fun relatedFeed(workId: Long) =
        Feed(store, { appApi.related(workId) }, appApi::next, apiGate::awaitOpen, hintsNewer = false)

    val artistFeeds = ArtistFeeds(
        store,
        { userId -> appApi.userWorks(userId, UserWorkType.Illust) },
        appApi::next,
        apiGate::awaitOpen,
        SystemClock::elapsedRealtime,
    )

    fun userWorksFeed(userId: Long, type: UserWorkType) = when (type) {
        UserWorkType.Illust -> artistFeeds.feed(userId)
        UserWorkType.Manga -> Feed(store, { appApi.userWorks(userId, type) }, appApi::next, apiGate::awaitOpen)
    }

    fun followingFeed() = Feed(store, appApi::following, appApi::next, apiGate::awaitOpen)

    fun rankingFeed(mode: RankingMode) = Feed(store, { appApi.ranking(mode) }, appApi::next, apiGate::awaitOpen)

    fun bookmarksFeed(userId: Long, private: Boolean) = Feed(
        store,
        { appApi.bookmarks(userId, private).markedPrivate(mutations::listedLikes, private, mine = isMine(userId)) },
        { url -> appApi.next(url).markedPrivate(mutations::listedLikes, private, mine = isMine(userId)) },
        apiGate::awaitOpen,
    )

    fun searchFeed(word: String, sort: SearchSort, target: SearchTarget) =
        Feed(store, { appApi.searchWorks(word, sort, target) }, appApi::next, apiGate::awaitOpen)

    fun seriesFeed(seriesId: Long) = Feed(store, { appApi.seriesWorks(seriesId) }, appApi::next, apiGate::awaitOpen)

    fun fixedFeed(ids: List<Long>) = fixedFeed(store, ids)

    fun recommendedUsersFeed() = UserFeed(store, appApi::recommendedUsers, appApi::nextUsers, apiGate::awaitOpen)

    fun searchUsersFeed(word: String) =
        UserFeed(store, { appApi.searchUsers(word) }, appApi::nextUsers, apiGate::awaitOpen)

    fun followedUsersFeed(userId: Long, private: Boolean) = UserFeed(
        store,
        { appApi.followedUsers(userId, private).markedPrivate(mutations::listedFollows, private, mine = isMine(userId)) },
        { url -> appApi.nextUsers(url).markedPrivate(mutations::listedFollows, private, mine = isMine(userId)) },
        apiGate::awaitOpen,
    )

    fun clearAccountData() {
        store.clear()
        feeds.clear()
        artistFeeds.clear()
        clearLoginWebData()
    }

    private fun isMine(userId: Long) = sessions.session.value?.userId == userId
}

internal fun WorkPageResult.markedPrivate(mark: (Collection<Long>, Boolean) -> Unit, private: Boolean, mine: Boolean) =
    also { if (mine) mark(works.map { it.id }, private) }

internal fun UserPageResult.markedPrivate(mark: (Collection<Long>, Boolean) -> Unit, private: Boolean, mine: Boolean) =
    also { if (mine) mark(users.map { it.id }, private) }

internal suspend fun forgetAccountDataWithoutSession(
    ready: StateFlow<Boolean>,
    session: StateFlow<Session?>,
    forget: suspend () -> Unit,
) {
    ready.first { it }
    if (session.value == null) forget()
}

internal fun CoroutineScope.storePrivateFollows(store: EntityStore, settings: LocalSettings) =
    launch { store.privateFollows.collect(settings::setPrivateFollows) }

internal fun CoroutineScope.storePrivateLikes(store: EntityStore, settings: LocalSettings) =
    launch { store.privateLikes.collect(settings::setPrivateLikes) }
