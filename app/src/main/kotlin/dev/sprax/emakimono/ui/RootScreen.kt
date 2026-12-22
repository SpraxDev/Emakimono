package dev.sprax.emakimono.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.sprax.emakimono.AppContainer
import dev.sprax.emakimono.ui.common.LocalImageGate
import dev.sprax.emakimono.ui.common.LocalPreloadAllowed
import dev.sprax.emakimono.ui.common.LocalTileDownload
import dev.sprax.emakimono.ui.common.RateLimitBanner
import dev.sprax.emakimono.ui.downloads.DownloadsScreen
import dev.sprax.emakimono.ui.downloads.DownloadsViewModel
import dev.sprax.emakimono.ui.downloads.downloadsBadge
import dev.sprax.emakimono.ui.home.HomeScreen
import dev.sprax.emakimono.ui.home.HomeViewModel
import dev.sprax.emakimono.ui.likes.LikesScreen
import dev.sprax.emakimono.ui.likes.LikesViewModel
import dev.sprax.emakimono.ui.login.LoginScreen
import dev.sprax.emakimono.ui.login.LoginViewModel
import dev.sprax.emakimono.ui.profile.ProfileScreen
import dev.sprax.emakimono.ui.profile.ProfileViewModel
import dev.sprax.emakimono.ui.search.ResultsScreen
import dev.sprax.emakimono.ui.search.ResultsViewModel
import dev.sprax.emakimono.ui.search.SearchScreen
import dev.sprax.emakimono.ui.search.SearchViewModel
import dev.sprax.emakimono.ui.series.SeriesScreen
import dev.sprax.emakimono.ui.series.SeriesViewModel
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import dev.sprax.emakimono.ui.viewer.VIEWER_BAR_HEIGHT
import dev.sprax.emakimono.ui.viewer.ViewerScreen
import dev.sprax.emakimono.ui.viewer.rememberAskNotificationsOnce
import dev.sprax.emakimono.ui.viewer.ViewerViewModel
import dev.sprax.emakimono.ui.viewer.shouldPreload
import dev.sprax.emakimono.ui.you.FollowingScreen
import dev.sprax.emakimono.ui.you.FollowingViewModel
import dev.sprax.emakimono.ui.you.RateLimitLogScreen
import dev.sprax.emakimono.ui.you.SettingsScreen
import dev.sprax.emakimono.ui.you.SettingsViewModel
import dev.sprax.emakimono.ui.you.YouScreen
import dev.sprax.emakimono.ui.you.YouViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TRANSITION_MS = 120

@Composable
fun RootScreen(container: AppContainer) {
    val snackbar = remember { SnackbarHostState() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(container.messages, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            container.messages.events.collectLatest { snackbar.showSnackbar(it) }
        }
    }
    val gates = remember(container) { listOf(container.apiGate, container.imageGate) }
    val preloadAllowed: suspend () -> Boolean = remember(container) {
        { shouldPreload(container.settings.preload.first(), container.unmetered.value, container.imageGate.remainingSeconds() <= 0) }
    }
    var barHeight by remember { mutableStateOf(0.dp) }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        Scaffold(topBar = { RateLimitBanner(gates) }, contentWindowInsets = WindowInsets(0)) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                val askNotifications = rememberAskNotificationsOnce(container.settings)
                val downloadTile = { workId: Long ->
                    askNotifications()
                    container.tileDownloads.download(workId)
                }
                CompositionLocalProvider(
                    LocalImageGate provides container.imageGate,
                    LocalPreloadAllowed provides preloadAllowed,
                    LocalTileDownload provides downloadTile,
                ) {
                    Screens(container, onBarHeight = { barHeight = it })
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = barHeight))
    }
}

@Composable
private fun Screens(container: AppContainer, onBarHeight: (Dp) -> Unit) {
    val ready by container.sessions.ready.collectAsStateWithLifecycle()
    val session by container.sessions.session.collectAsStateWithLifecycle()
    val accounts = viewModel { AccountViewModels() }
    val scope = rememberCoroutineScope()
    val userId = session?.userId
    // In composition, so the next account's screens register their feeds only after the clear.
    if (accounts.switchTo(userId)) container.clearAccountData()
    SideEffect { accounts.keepOnly(userId) }
    when {
        !ready -> Unit
        userId == null -> {
            DropOpenDownloadsRequests(container)
            LoginScreen(viewModel { LoginViewModel(container.sessions, createSavedStateHandle()) })
        }
        else -> key(userId) {
            AccountScope(accounts.storeFor(userId)) {
                LoggedIn(container, userId, onBarHeight, onLogOut = { scope.launch { logOut(container) } })
            }
        }
    }
}

private suspend fun logOut(container: AppContainer) {
    container.settings.clearRecentSearches()
    container.sessions.logout()
}

@Composable
private fun AccountScope(store: ViewModelStore, content: @Composable () -> Unit) {
    val owner = remember(store) { object : ViewModelStoreOwner { override val viewModelStore = store } }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner, content = content)
}

@Composable
private fun LoggedIn(container: AppContainer, userId: Long, onBarHeight: (Dp) -> Unit, onLogOut: () -> Unit) {
    val navController = rememberNavController()
    val nav = remember(navController) { Nav(navController) }
    val scrollToTop = remember { topLevelRoutes.associateWith { MutableSharedFlow<Unit>(extraBufferCapacity = 1) } }
    val destination = navController.currentBackStackEntryAsState().value?.destination
    val topLevel = destination?.let(::topLevelOf)
    val barHeight = barHeightOn(destination, topLevel != null)
    SideEffect { onBarHeight(barHeight) }
    DisposableEffect(Unit) { onDispose { onBarHeight(0.dp) } }
    val linkOpener = viewModel { LinkOpener(container.appApi::work, container.store, container.feeds, container.messages) }
    OpenDownloadsOnRequest(container, nav)
    OpenLinksOnRequest(container, linkOpener, nav)
    val jobs by container.downloads.jobs.collectAsStateWithLifecycle()
    val updateUnseen by container.updates.unseen.collectAsStateWithLifecycle(false)
    Box(Modifier.fillMaxSize()) {
        Destinations(container, userId, nav, scrollToTop, navController, onLogOut)
        if (topLevel != null) {
            Box(Modifier.align(Alignment.BottomCenter)) {
                BottomBar(topLevel, downloadsBadge(jobs), updateUnseen) { route ->
                    when (route) {
                        topLevel -> scrollToTop.getValue(route).tryEmit(Unit)
                        Downloads -> nav.openDownloads()
                        else -> nav.openTopLevel(route)
                    }
                }
            }
        }
        LinkLoadingLine(linkOpener, Modifier.align(Alignment.TopCenter))
    }
}

@Composable
private fun LinkLoadingLine(opener: LinkOpener, modifier: Modifier) {
    val loading by opener.loading.collectAsStateWithLifecycle()
    if (!loading) return
    LinearProgressIndicator(
        modifier.statusBarsPadding().fillMaxWidth().height(2.dp),
        color = EmakimonoColors.Paper,
        trackColor = EmakimonoColors.Bar,
    )
}

// The bar's space belongs to the destination, so a list coming back from the viewer is measured at its final height.
@Composable
private fun TopLevel(content: @Composable () -> Unit) {
    val bar = PaddingValues(bottom = BOTTOM_BAR_HEIGHT)
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars).padding(bar).consumeWindowInsets(bar)) {
        content()
    }
}

@Composable
private fun OpenDownloadsOnRequest(container: AppContainer, nav: Nav) {
    val pending by container.openDownloadsRequests.pending.collectAsStateWithLifecycle()
    LaunchedEffect(pending) { if (container.openDownloadsRequests.take()) nav.openDownloads() }
}

@Composable
private fun OpenLinksOnRequest(container: AppContainer, opener: LinkOpener, nav: Nav) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Started only, as a browser can leave a second instance below; taken after loading, so a load cut short by leaving runs again.
    LaunchedEffect(container.pendingLink, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            container.pendingLink.link.filterNotNull().collectLatest { link ->
                val destination = opener.open(link)
                if (container.pendingLink.take(link)) destination?.let(nav::open)
            }
        }
    }
}

@Composable
private fun DropOpenDownloadsRequests(container: AppContainer) {
    val pending by container.openDownloadsRequests.pending.collectAsStateWithLifecycle()
    LaunchedEffect(pending) { container.openDownloadsRequests.take() }
}

private fun topLevelOf(destination: NavDestination): Any? = topLevelRoutes.firstOrNull { destination.hasRoute(it::class) }

private fun barHeightOn(destination: NavDestination?, topLevel: Boolean): Dp = when {
    topLevel -> BOTTOM_BAR_HEIGHT
    destination?.hasRoute(Viewer::class) == true -> VIEWER_BAR_HEIGHT
    else -> 0.dp
}

@Composable
private fun Destinations(
    container: AppContainer,
    userId: Long,
    nav: Nav,
    scrollToTop: Map<Any, MutableSharedFlow<Unit>>,
    navController: NavHostController,
    onLogOut: () -> Unit,
) {
    NavHost(
        navController,
        startDestination = Home,
        enterTransition = { fadeIn(tween(TRANSITION_MS)) },
        exitTransition = { fadeOut(tween(TRANSITION_MS)) },
        popEnterTransition = { fadeIn(tween(TRANSITION_MS)) },
        popExitTransition = { fadeOut(tween(TRANSITION_MS)) },
    ) {
        composable<Home> { entry ->
            val viewModel = viewModel {
                HomeViewModel(
                    container.recommendedFeed(),
                    container.followingFeed(),
                    container::rankingFeed,
                    container.recommendedUsersFeed(),
                    container.store,
                    container.mutations,
                    container.messages,
                    container.feeds,
                    container.settings,
                    container.online,
                )
            }
            TopLevel { HomeScreen(viewModel, nav, entry.savedStateHandle, scrollToTop.getValue(Home)) }
        }
        composable<Search> { entry ->
            val viewModel = viewModel {
                SearchViewModel(
                    container.appApi,
                    container.settings,
                    container.store,
                    container.messages,
                    CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                )
            }
            TopLevel { SearchScreen(viewModel, nav, entry.savedStateHandle, scrollToTop.getValue(Search)) }
        }
        composable<Results> { entry ->
            val route = entry.toRoute<Results>()
            val viewModel = viewModel {
                ResultsViewModel(
                    route.word,
                    route.exactTag,
                    container.sessions.session.value?.isPremium == true,
                    container::searchFeed,
                    container::searchUsersFeed,
                    container.store,
                    container.mutations,
                    container.messages,
                    container.feeds,
                )
            }
            ResultsScreen(viewModel, route.word, nav, entry.savedStateHandle)
        }
        composable<Likes> { entry ->
            val viewModel = viewModel {
                LikesViewModel(
                    userId,
                    container.store,
                    container::bookmarksFeed,
                    container.mutations,
                    container.messages,
                    container.feeds,
                )
            }
            TopLevel { LikesScreen(viewModel, nav, entry.savedStateHandle, scrollToTop.getValue(Likes)) }
        }
        composable<Downloads> { entry ->
            val viewModel = viewModel {
                DownloadsViewModel(
                    container.downloads,
                    container.store,
                    container.appApi::work,
                    container.savedFiles::pages,
                    container.messages,
                    container.feeds,
                )
            }
            TopLevel { DownloadsScreen(viewModel, nav, entry.savedStateHandle, scrollToTop.getValue(Downloads)) }
        }
        composable<You> {
            val session by container.sessions.session.collectAsStateWithLifecycle()
            val viewModel = viewModel { YouViewModel(container.messages, container.updates) }
            TopLevel {
                YouScreen(
                    viewModel,
                    session?.userName.orEmpty(),
                    onOpenFollowing = nav::openFollowing,
                    onOpenSettings = nav::openSettings,
                    onLogOut = onLogOut,
                )
            }
        }
        composable<SettingsPage> {
            val viewModel = viewModel {
                SettingsViewModel(
                    container.settings,
                    container.startedCacheSize,
                    container.downloads.jobs,
                    { withContext(Dispatchers.IO) { container.cacheUse() } },
                    container::clearImageCache,
                    container.messages,
                )
            }
            SettingsScreen(viewModel, onOpenRateLimitLog = nav::openRateLimitLog, onBack = nav::back)
        }
        composable<RateLimitLog> {
            RateLimitLogScreen(container::rateLimitLines, onBack = nav::back)
        }
        composable<FollowingList> { entry ->
            val viewModel = viewModel {
                FollowingViewModel(
                    { private -> container.followedUsersFeed(userId, private) },
                    container.store,
                    container.mutations,
                    container.messages,
                    container.feeds,
                )
            }
            FollowingScreen(viewModel, nav, entry.savedStateHandle)
        }
        composable<Profile> { entry ->
            val artistId = entry.toRoute<Profile>().userId
            val viewModel = viewModel {
                ProfileViewModel(
                    artistId,
                    container.store,
                    container.appApi,
                    container::userWorksFeed,
                    container::bookmarksFeed,
                    container.mutations,
                    container.messages,
                    container.feeds,
                    container.apiGate::awaitOpen,
                )
            }
            ProfileScreen(viewModel, nav, entry.savedStateHandle)
        }
        composable<SeriesPage> { entry ->
            val seriesId = entry.toRoute<SeriesPage>().seriesId
            val viewModel = viewModel {
                SeriesViewModel(
                    seriesId,
                    container.store,
                    container::seriesFeed,
                    container.mutations,
                    container.messages,
                    container.feeds,
                )
            }
            SeriesScreen(viewModel, nav, entry.savedStateHandle)
        }
        composable<Viewer> { entry ->
            val route = entry.toRoute<Viewer>()
            val feed = container.feeds.get(route.feedKey)
            // After process death the restored back stack points at feeds and works that are gone.
            val lost = remember(entry) { feed == null && route.workId !in container.store.works.value }
            if (lost) {
                LaunchedEffect(entry) { nav.backFromViewer(entry) }
                return@composable
            }
            val viewModel = viewModel {
                ViewerViewModel(
                    feed,
                    route.workId,
                    container.store,
                    container.mutations,
                    container.messages,
                    container.feeds,
                    container::relatedFeed,
                    container.artistFeeds::feed,
                    container.appApi::seriesPlace,
                    container.downloads::enqueue,
                    container.downloads.jobs,
                    container.downloads.transfers,
                    container.savedFiles::pages,
                    container.apiGate::awaitOpen,
                    container::cachedImageFile,
                    container::imageSize,
                    container.downloads.exports,
                    { userId, _ -> container.artistFeeds.refreshIfStale(userId) },
                )
            }
            // The feed below learns the shown work ahead of time, so the system back gesture can preview it.
            LaunchedEffect(viewModel) { viewModel.currentWorkId.collect { nav.noteViewedWork(entry, it) } }
            ViewerScreen(
                viewModel,
                onBack = { nav.backFromViewer(entry) },
                onOpenWork = nav::openWork,
                onOpenArtist = nav::openProfile,
                onOpenSeries = nav::openSeries,
                onOpenTag = { nav.openResults(it.name, exactTag = true) },
                onOpenDownloads = nav::openDownloads,
                settings = container.settings,
                sharer = container.sharer,
                animations = container.animations,
            )
        }
    }
}
