package com.ivan.ai.plugins.radio

import java.net.URI

/**
 * Known, station-specific metadata endpoints.
 * Never infer a provider API from a station name or apply one provider's endpoint to another stream.
 */
internal object RadioMetadataDefaults {
    private const val RADIO_PARADISE_MAIN_STREAM = "stream.radioparadise.com"
    private const val RADIO_PARADISE_MAIN_PATH = "/mp3-128"
    private const val RADIO_PARADISE_MAIN_METADATA =
        "https://api.radioparadise.com/api/now_playing?chan=0"

    private const val SOMAFM_HOST_SUFFIX = ".somafm.com"

    fun metadataUrl(streamUrl: String): String? {
        val uri = runCatching { URI(streamUrl.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.userInfo != null) return null

        if (uri.host.equals(RADIO_PARADISE_MAIN_STREAM, ignoreCase = true) &&
            uri.path == RADIO_PARADISE_MAIN_PATH
        ) {
            return RADIO_PARADISE_MAIN_METADATA
        }

        val host = uri.host.orEmpty().lowercase()
        if (!host.endsWith(SOMAFM_HOST_SUFFIX)) return null
        val path = uri.path.orEmpty().trim('/').lowercase()
        return when {
            path.matches(Regex("groovesalad(?:-\\d{2,3}-(?:mp3|aac))?")) ->
                "https://somafm.com/songs/groovesalad.json"
            path.matches(Regex("indiepop(?:-\\d{2,3}-(?:mp3|aac))?")) ->
                "https://somafm.com/songs/indiepop.json"
            else -> null
        }
    }
}
