package com.ivan.ai.plugins.radio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One in-process source of truth shared by RadioDialog and the chat playback card. */
object RadioPlaybackState {
    data class Snapshot(val state: String, val detail: String, val stationName: String, val installed: Boolean = false, val artist: String = "", val title: String = "", val metadataStatus: String = "") {
        val hasTrack: Boolean get() = artist.isNotBlank() || title.isNotBlank()
        val trackLabel: String get() = if (hasTrack) listOf(artist, title).filter { it.isNotBlank() }.joinToString(" — ") else metadataStatus.ifBlank { "Тег недоступен" }
        val searchQuery: String get() = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" - ")
    }

    private val mutableState = MutableStateFlow(
        Snapshot(RadioPluginBridge.STATUS_STOPPED, "Радио готово к запуску", "")
    )
    val state: StateFlow<Snapshot> = mutableState.asStateFlow()

    fun current(): Snapshot = mutableState.value

    fun setInstalled(installed: Boolean) {
        mutableState.value = mutableState.value.copy(installed = installed)
    }

    fun publish(state: String, detail: String, stationName: String = mutableState.value.stationName) {
        mutableState.value = mutableState.value.copy(state = state, detail = detail, stationName = stationName)
    }

    /** Ignore empty/intermediate metadata updates; station changes explicitly clear the track. */
    fun publishTrack(artist: String?, title: String?) {
        val normalizedArtist = artist.orEmpty().trim()
        val normalizedTitle = title.orEmpty().trim()
        if (normalizedArtist.isBlank() && normalizedTitle.isBlank()) return
        mutableState.value = mutableState.value.copy(artist = normalizedArtist, title = normalizedTitle, metadataStatus = "")
    }

    fun publishTrackStatus(status: String) {
        mutableState.value = mutableState.value.copy(artist = "", title = "", metadataStatus = status)
    }

    /** Explicit station/stop transition: unlike an empty metadata poll, this must clear stale UI state. */
    fun clearTrack() {
        mutableState.value = mutableState.value.copy(artist = "", title = "", metadataStatus = "")
    }
}
