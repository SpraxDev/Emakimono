package dev.sprax.emakimono.ui.you

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sprax.emakimono.data.settings.AnimationFormat
import dev.sprax.emakimono.data.settings.CacheSize
import dev.sprax.emakimono.data.settings.FileNaming
import dev.sprax.emakimono.data.settings.HomeStart
import dev.sprax.emakimono.data.settings.LocalSettings
import dev.sprax.emakimono.data.settings.Preload
import dev.sprax.emakimono.data.settings.UpdateInterval
import dev.sprax.emakimono.download.JobState
import dev.sprax.emakimono.download.JobWithPages
import dev.sprax.emakimono.ui.common.Messages
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUi(
    val homeStart: HomeStart,
    val fileNaming: FileNaming,
    val parallelDownloads: Int,
    val cacheSize: CacheSize,
    val preload: Preload,
)

fun animationFormatNote(format: AnimationFormat): String? =
    "Larger animations are fetched frame by frame".takeIf { format == AnimationFormat.Mp4OriginalSize }

class SettingsViewModel(
    private val settings: LocalSettings,
    private val startedCacheSize: CacheSize,
    jobs: StateFlow<List<JobWithPages>>,
    private val readCacheUse: suspend () -> Long,
    private val clearImageCache: suspend () -> Unit,
    private val messages: Messages,
) : ViewModel() {
    val state: StateFlow<SettingsUi?> =
        combine(settings.homeStart, settings.fileNaming, settings.parallelDownloads, settings.cacheSize, settings.preload, ::SettingsUi)
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val updateInterval: StateFlow<UpdateInterval?> = settings.updateInterval.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val animationFormat: StateFlow<AnimationFormat?> = settings.animationFormat.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _cacheUse = MutableStateFlow<Long?>(null)
    val cacheUse: StateFlow<Long?> = _cacheUse.asStateFlow()

    val canClearCache: StateFlow<Boolean> =
        jobs.map(::noneActive).stateIn(viewModelScope, SharingStarted.Eagerly, noneActive(jobs.value))

    fun cacheAppliesAtNextStart(size: CacheSize): Boolean = size != startedCacheSize

    fun refreshCacheUse() {
        viewModelScope.launch { _cacheUse.value = readCacheUse() }
    }

    fun clearCache() {
        if (!canClearCache.value) return
        viewModelScope.launch {
            val cleared = try {
                clearImageCache()
                true
            } catch (_: IOException) {
                false
            }
            _cacheUse.value = readCacheUse()
            messages.show(if (cleared) "Cache cleared" else "Couldn't clear the cache")
        }
    }

    fun showMessage(text: String) = messages.show(text)

    fun setHomeStart(v: HomeStart) = write { settings.setHomeStart(v) }

    fun setFileNaming(v: FileNaming) = write { settings.setFileNaming(v) }

    fun setParallelDownloads(v: Int) = write { settings.setParallelDownloads(v) }

    fun setCacheSize(v: CacheSize) = write { settings.setCacheSize(v) }

    fun setPreload(v: Preload) = write { settings.setPreload(v) }

    fun setAnimationFormat(v: AnimationFormat) = write { settings.setAnimationFormat(v) }

    fun setUpdateInterval(v: UpdateInterval) = write { settings.setUpdateInterval(v) }

    private fun write(change: suspend () -> Unit) {
        viewModelScope.launch { change() }
    }

    private fun noneActive(jobs: List<JobWithPages>) =
        jobs.none { it.job.state == JobState.Waiting || it.job.state == JobState.Downloading }
}
