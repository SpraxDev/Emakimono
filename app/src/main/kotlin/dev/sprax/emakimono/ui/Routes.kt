package dev.sprax.emakimono.ui

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import dev.sprax.emakimono.ui.common.VIEWED_WORK_ID
import dev.sprax.emakimono.ui.downloads.DOWNLOADS_ENTERED
import dev.sprax.emakimono.ui.search.SEARCH_WORD
import kotlinx.serialization.Serializable

@Serializable
data object Home

@Serializable
data object Search

@Serializable
data object Likes

@Serializable
data object Downloads

@Serializable
data object You

sealed interface Destination

@Serializable
data class Viewer(val feedKey: String, val workId: Long) : Destination

@Serializable
data class Profile(val userId: Long) : Destination

@Serializable
data class SeriesPage(val seriesId: Long)

@Serializable
data class Results(val word: String, val exactTag: Boolean)

@Serializable
data object FollowingList

@Serializable
data object SettingsPage

@Serializable
data object RateLimitLog

val topLevelRoutes: List<Any> = listOf(Home, Search, Likes, Downloads, You)

class Nav(private val navController: NavHostController) {
    fun openWork(feedKey: String, workId: Long) = openUnlessShown(Viewer(feedKey, workId))

    fun openProfile(userId: Long) = openUnlessShown(Profile(userId))

    fun open(destination: Destination) = when (destination) {
        is Viewer -> openUnlessShown(destination)
        is Profile -> openUnlessShown(destination)
    }

    fun openSeries(seriesId: Long) = openUnlessShown(SeriesPage(seriesId))

    fun openResults(word: String, exactTag: Boolean) = openUnlessShown(Results(word, exactTag))

    fun backToSearch(word: String) {
        if (!navController.popBackStack<Search>(inclusive = false)) {
            popToTabRoot()
            openTopLevel(Search)
            navController.popBackStack<Search>(inclusive = false)
        }
        navController.getBackStackEntry<Search>().savedStateHandle[SEARCH_WORD] = word
    }

    fun openFollowing() = openUnlessShown(FollowingList)

    fun openSettings() = openUnlessShown(SettingsPage)

    fun openRateLimitLog() = openUnlessShown(RateLimitLog)

    fun openDownloads() {
        val onTab = navController.currentBackStackEntry?.destination?.hasRoute<Downloads>() == true
        if (onTab || navController.popBackStack<Downloads>(inclusive = false)) return
        openTopLevel(Downloads)
        navController.getBackStackEntry<Downloads>().savedStateHandle[DOWNLOADS_ENTERED] = true
    }

    fun openTopLevel(route: Any) = navController.navigate(route) {
        popUpTo(Home) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    fun back() {
        if (navController.previousBackStackEntry != null) navController.popBackStack()
    }

    fun noteViewedWork(entry: NavBackStackEntry, workId: Long) {
        if (navController.currentBackStackEntry?.id != entry.id) return
        navController.previousBackStackEntry?.savedStateHandle?.set(VIEWED_WORK_ID, workId)
    }

    fun backFromViewer(entry: NavBackStackEntry) {
        if (navController.currentBackStackEntry?.id == entry.id) navController.popBackStack()
    }

    private fun popToTabRoot() {
        val _ = navController.popBackStack<Likes>(inclusive = false) ||
            navController.popBackStack<Downloads>(inclusive = false) ||
            navController.popBackStack<You>(inclusive = false) ||
            navController.popBackStack<Home>(inclusive = false)
    }

    // The second tap of a double tap would open the destination twice.
    private inline fun <reified T : Any> openUnlessShown(route: T) {
        val current = navController.currentBackStackEntry ?: return
        if (current.destination.hasRoute<T>() && current.toRoute<T>() == route) return
        navController.navigate(route)
    }
}
