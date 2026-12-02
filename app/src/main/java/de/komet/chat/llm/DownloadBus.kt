package de.komet.chat.llm

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Bridges the download foreground service with the ViewModel. */
object DownloadBus {
    private val _state = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val state: StateFlow<Map<String, DownloadState>> = _state.asStateFlow()

    fun publish(modelId: String, state: DownloadState) {
        _state.update { it + (modelId to state) }
    }

    fun clear(modelId: String) {
        _state.update { it - modelId }
    }

    fun clearAll() {
        _state.value = emptyMap()
    }
}
