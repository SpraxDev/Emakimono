package dev.sprax.emakimono.ui.search

import androidx.lifecycle.ViewModel
import dev.sprax.emakimono.data.api.AppApi
import dev.sprax.emakimono.data.api.TrendingTag
import dev.sprax.emakimono.data.api.toApiError
import dev.sprax.emakimono.data.feed.LoadState
import dev.sprax.emakimono.data.model.Tag
import dev.sprax.emakimono.data.settings.LocalSettings
import dev.sprax.emakimono.data.store.EntityStore
import dev.sprax.emakimono.ui.common.Messages
import dev.sprax.emakimono.ui.common.message
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TrendingTileUi(val tag: Tag, val imageUrl: String)

data class TrendingUi(val tiles: List<TrendingTileUi>, val load: LoadState, val isEmpty: Boolean)

private data class Suggested(val word: String, val tags: List<Tag>)

private const val DEBOUNCE_MILLIS = 400L

class SearchViewModel(
    private val appApi: AppApi,
    private val settings: LocalSettings,
    private val store: EntityStore,
    private val messages: Messages,
    private val scope: CoroutineScope,
) : ViewModel(scope) {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query

    private val suggested = MutableStateFlow(NO_SUGGESTIONS)
    private val submitted = MutableStateFlow<String?>(null)

    val suggestions: StateFlow<List<Tag>> = combine(_query, suggested, ::visibleSuggestions)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val showsStart: StateFlow<Boolean> = combine(_query, submitted, ::isStart)
        .stateIn(scope, SharingStarted.Eagerly, true)

    val recent: StateFlow<List<String>> = settings.recentSearches.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val trendingTags = MutableStateFlow<List<TrendingTag>?>(null)
    private val trendingLoad = MutableStateFlow<LoadState>(LoadState.Idle)
    private var trendingJob: Job? = null

    val trending: StateFlow<TrendingUi> = combine(trendingTags, trendingLoad, ::toTrendingUi)
        .stateIn(scope, SharingStarted.Eagerly, toTrendingUi(null, LoadState.Idle))

    init {
        scope.launch {
            _query.map { it.trim() }.distinctUntilChanged().collectLatest { word ->
                if (word != submitted.value) submitted.value = null
                if (word.isEmpty() || word == suggested.value.word) return@collectLatest
                delay(DEBOUNCE_MILLIS)
                if (word == submitted.value) return@collectLatest
                suggested.value = suggestionsFor(word)
            }
        }
    }

    fun setQuery(text: String) {
        _query.value = text
    }

    fun removeRecent(word: String) {
        scope.launch { settings.removeRecentSearch(word) }
    }

    fun load() {
        if (trendingTags.value == null) refreshTrending()
    }

    fun refreshTrending() {
        if (trendingJob?.isActive == true) return
        trendingLoad.value = LoadState.Loading
        trendingJob = scope.launch {
            try {
                val result = appApi.trendingTags()
                store.merge(result.tags.map { it.work }, result.users)
                trendingTags.value = result.tags.distinctBy { it.tag.name }
                trendingLoad.value = LoadState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportTrendingFailure(e)
            }
        }
    }

    fun submit(word: String): String? {
        val trimmed = word.trim().removePrefix("#").trim().ifEmpty { return null }
        showSubmitted(trimmed)
        scope.launch { settings.addRecentSearch(trimmed) }
        return trimmed
    }

    fun showSubmitted(word: String) {
        submitted.value = word
        _query.value = word
    }

    private fun reportTrendingFailure(e: Exception) {
        val error = e.toApiError()
        trendingLoad.value = LoadState.Failed(error)
        if (!trendingTags.value.isNullOrEmpty()) messages.show(error.message())
    }

    // Suggestions are a convenience: a refused or failed request shows none and is not retried.
    private suspend fun suggestionsFor(word: String): Suggested = try {
        Suggested(word, appApi.autocomplete(word).distinctBy { it.name })
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        NO_SUGGESTIONS
    }
}

private val NO_SUGGESTIONS = Suggested("", emptyList())

private fun isStart(query: String, submitted: String?) = query.isBlank() || query.trim() == submitted

private fun visibleSuggestions(query: String, suggested: Suggested): List<Tag> {
    val word = query.trim()
    val stillFits = suggested.word.isNotEmpty() && word.startsWith(suggested.word, ignoreCase = true)
    return if (stillFits) suggested.tags else emptyList()
}

private fun toTrendingUi(tags: List<TrendingTag>?, load: LoadState): TrendingUi {
    val tiles = tags.orEmpty().mapNotNull { trend ->
        trend.work.pages.firstOrNull()?.let { TrendingTileUi(trend.tag, it.squareUrl) }
    }
    return TrendingUi(tiles, load, isEmpty = tags != null && tiles.isEmpty() && load == LoadState.Idle)
}
