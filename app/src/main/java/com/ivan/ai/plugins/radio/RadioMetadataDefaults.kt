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

    fun metadataUrl(streamUrl: String): String? {
        val uri = runCatching { URI(streamUrl.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (!uri.host.equals(RADIO_PARADISE_MAIN_STREAM, ignoreCase = true)) return null
        if (uri.path != RADIO_PARADISE_MAIN_PATH || uri.userInfo != null) return null
        return RADIO_PARADISE_MAIN_METADATA
    }
}
