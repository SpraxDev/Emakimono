package dev.sprax.emakimono.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore

class AccountViewModels : ViewModel() {
    private val stores = mutableMapOf<Long, ViewModelStore>()
    private var current: Long? = null

    fun switchTo(userId: Long?): Boolean {
        val dropped = current != null && current != userId
        current = userId
        return dropped
    }

    fun storeFor(userId: Long): ViewModelStore = stores.getOrPut(userId) { ViewModelStore() }

    fun keepOnly(userId: Long?) {
        stores.keys.filter { it != userId }.forEach { stores.remove(it)?.clear() }
    }

    override fun onCleared() = keepOnly(null)
}
