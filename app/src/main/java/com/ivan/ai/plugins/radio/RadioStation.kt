package com.ivan.ai.plugins.radio

import java.net.URI
import java.util.Locale

data class RadioStation(val id: String, val name: String, val streamUrl: String, val genre: String = "Интернет-радио", val userAdded: Boolean = false, val metadataUrl: String? = null, val metadataSource: MetadataSource = MetadataSource.ICECAST_JSON, val imageUrl: String? = null) {
    init {
        require(id.isNotBlank())
        require(name.isNotBlank())
        require(isValidPlaybackUrl(name, streamUrl))
        require(metadataUrl == null || isValidStreamUrl(metadataUrl))
        require(imageUrl == null || isValidStreamUrl(imageUrl))
    }

    companion object {
        private val RADIO_DACHA_HTTP_HOSTS = setOf(
            "listen13.vdfm.ru",
            "control1.craftradio.ru",
            "online2.gkvr.ru",
            "online-1.gkvr.ru",
            "radio.o2promo.ru",
            "nov.rlnk.ru"
        )
        private val RADIO_VANYA_HTTP_HOSTS = setOf(
            "icecast-radiovanya.cdnvideo.ru",
            "nov.rlnk.ru"
        )

        /** HTTPS remains the default. HTTP is allowed only for verified Radio Dacha/Vanya catalogue hosts. */
        fun isValidPlaybackUrl(stationName: String, value: String): Boolean {
            if (isValidStreamUrl(value)) return true
            val uri = runCatching { URI(value.trim()) }.getOrNull() ?: return false
            if (!uri.scheme.equals("http", true) || uri.host.isNullOrBlank() || uri.userInfo != null) return false
            return isAllowedHttpPlaybackHost(stationName, uri.host)
        }

        internal fun isAllowedHttpPlaybackHost(stationName: String, host: String): Boolean {
            val name = stationName.trim().lowercase(Locale.ROOT)
            val normalizedHost = host.trim().lowercase(Locale.ROOT)
            val allowedHosts = when {
                name == "радио дача" || name.startsWith("радио дача ") -> RADIO_DACHA_HTTP_HOSTS
                name == "радио ваня" || name.startsWith("радио ваня ") -> RADIO_VANYA_HTTP_HOSTS
                else -> emptySet()
            }
            return normalizedHost in allowedHosts
        }

        fun isValidStreamUrl(value: String): Boolean {
            val uri = runCatching { URI(value.trim()) }.getOrNull() ?: return false
            return uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null
        }
    }
}
