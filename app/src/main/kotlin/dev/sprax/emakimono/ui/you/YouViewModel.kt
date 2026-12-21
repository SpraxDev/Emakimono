package dev.sprax.emakimono.ui.you

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.sprax.emakimono.ui.common.Messages
import dev.sprax.emakimono.update.Updates
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class YouViewModel(private val messages: Messages, private val updates: Updates) : ViewModel() {
    private val shownAt = MutableStateFlow(updates.now())

    val version: String = updates.currentVersion

    val availableVersion: StateFlow<String?> = updates.available.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val checkingForUpdates: StateFlow<Boolean> =
        updates.status.map { it.checking }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val updateStatusLine: StateFlow<String> =
        combine(updates.status, shownAt) { status, _ -> updateStatusLine(status, updates.now()) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    fun refreshUpdateStatus() {
        shownAt.value = updates.now()
    }

    fun checkForUpdates() {
        updates.checkNow()
    }

    fun markUpdateSeen() {
        viewModelScope.launch { updates.markSeen() }
    }

    fun showMessage(text: String) = messages.show(text)
}
