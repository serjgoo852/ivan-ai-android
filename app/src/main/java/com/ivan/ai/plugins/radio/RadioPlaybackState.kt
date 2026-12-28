package com.ivan.ai.plugins.radio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One in-process source of truth shared by RadioDialog and the chat playback card. */
object RadioPlaybackState {
    data class Snapshot(val state: String, val detail: String, val stationName: String, val installed: Boolean = false, val artist: String = "", val title: String = "", val downloadUrl: String? = null) {
        val hasTrack: Boolean get() = artist.isNotBlank() || title.isNotBlank()
        val trackLabel: String get() = if (hasTrack) listOf(artist, title).filter { it.isNotBlank() }.joinToString(" — ") else "Тег недоступен"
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
    fun publishTrack(
        artist: String?,
        title: String?,
        downloadUrl: String? = null,
        source: MetadataSource = MetadataSource.ICECAST_JSON
    ) {
        val normalizedArtist = artist.orEmpty().trim()
        val normalizedTitle = title.orEmpty().trim()
        if (normalizedArtist.isBlank() && normalizedTitle.isBlank()) return
        val current = mutableState.value
        val sameTrack = current.artist.equals(normalizedArtist, ignoreCase = true) &&
            current.title.equals(normalizedTitle, ignoreCase = true)
        // ICY carries only the playing title. Preserve a JSON-provided file URL only
        // while the track identity is unchanged; never let ICY overwrite that URL.
        val safeDownloadUrl = if (source == MetadataSource.ICY) {
            if (sameTrack) current.downloadUrl else null
        } else {
            downloadUrl?.let { value ->
                runCatching {
                    val uri = java.net.URI(value.trim())
                    require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null)
                    uri.toASCIIString()
                }.getOrNull()
            }
        }
        mutableState.value = current.copy(
            artist = normalizedArtist,
            title = normalizedTitle,
            downloadUrl = safeDownloadUrl
        )
    }

    /** Explicit station/stop transition: unlike an empty metadata poll, this must clear stale UI state. */
    fun clearTrack() {
        mutableState.value = mutableState.value.copy(artist = "", title = "", downloadUrl = null)
    }
}
