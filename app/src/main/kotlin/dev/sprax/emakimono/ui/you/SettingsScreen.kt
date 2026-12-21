package dev.sprax.emakimono.ui.you

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sprax.emakimono.data.settings.AnimationFormat
import dev.sprax.emakimono.data.settings.CacheSize
import dev.sprax.emakimono.data.settings.FileNaming
import dev.sprax.emakimono.data.settings.HomeStart
import dev.sprax.emakimono.data.settings.Preload
import dev.sprax.emakimono.data.settings.UpdateInterval
import dev.sprax.emakimono.ui.common.TopBar

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onOpenRateLimitLog: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val updateInterval by viewModel.updateInterval.collectAsStateWithLifecycle()
    val animationFormat by viewModel.animationFormat.collectAsStateWithLifecycle()
    Scaffold(modifier = modifier, topBar = { TopBar("Settings", onBack = onBack) }) { padding ->
        val shown = settings ?: return@Scaffold
        val interval = updateInterval ?: return@Scaffold
        val format = animationFormat ?: return@Scaffold
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            HomeGroup(viewModel, shown)
            DownloadsGroup(viewModel, shown, format)
            StorageGroup(viewModel, shown)
            GroupHeading("Links")
            OpenLinksRow { viewModel.showMessage("Open the app's page in Android settings to allow links") }
            GroupHeading("Updates")
            ChoiceSettingRow("Check for updates", UpdateInterval.entries, interval, { it.label }, viewModel::setUpdateInterval)
            GroupHeading("Diagnostics")
            PageRow("Rate-limit log", onOpenRateLimitLog)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun HomeGroup(viewModel: SettingsViewModel, settings: SettingsUi) {
    GroupHeading("Home", first = true)
    ChoiceSettingRow("Home opens on", HomeStart.entries, settings.homeStart, { it.label }, viewModel::setHomeStart)
    ChoiceSettingRow("Preload images", Preload.entries, settings.preload, { it.label }, viewModel::setPreload)
}

@Composable
private fun DownloadsGroup(viewModel: SettingsViewModel, settings: SettingsUi, format: AnimationFormat) {
    GroupHeading("Downloads")
    ChoiceSettingRow("File naming", FileNaming.entries, settings.fileNaming, { it.label }, viewModel::setFileNaming)
    ChoiceSettingRow("Simultaneous downloads", (1..4).toList(), settings.parallelDownloads, { "$it" }, viewModel::setParallelDownloads)
    ChoiceSettingRow(
        "Animation format",
        AnimationFormat.entries,
        format,
        { it.label },
        viewModel::setAnimationFormat,
        note = animationFormatNote(format),
    )
}

@Composable
private fun StorageGroup(viewModel: SettingsViewModel, settings: SettingsUi) {
    val cacheUse by viewModel.cacheUse.collectAsStateWithLifecycle()
    val canClearCache by viewModel.canClearCache.collectAsStateWithLifecycle()
    LaunchedEffect(canClearCache) { viewModel.refreshCacheUse() }
    GroupHeading("Storage")
    ChoiceSettingRow(
        "Image cache size",
        CacheSize.entries,
        settings.cacheSize,
        { it.label },
        viewModel::setCacheSize,
        note = "Applies the next time the app starts".takeIf { viewModel.cacheAppliesAtNextStart(settings.cacheSize) },
    )
    CacheInUseRow(cacheUse, canClearCache, viewModel::clearCache)
}
