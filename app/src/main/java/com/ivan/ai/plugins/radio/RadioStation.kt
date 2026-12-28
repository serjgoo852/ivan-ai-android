package com.ivan.ai.plugins.radio

data class RadioStation(val id: String, val name: String, val streamUrl: String, val genre: String = "Интернет-радио", val userAdded: Boolean = false, val metadataUrl: String? = null, val metadataSource: MetadataSource = MetadataSource.ICECAST_JSON, val imageUrl: String? = null) {
    init { require(id.isNotBlank()); require(name.isNotBlank()); require(isValidStreamUrl(streamUrl)); require(metadataUrl == null || isValidStreamUrl(metadataUrl)); require(imageUrl == null || isValidStreamUrl(imageUrl)) }
    companion object {
        fun isValidStreamUrl(value: String): Boolean {
            val uri = runCatching { java.net.URI(value.trim()) }.getOrNull() ?: return false
            return uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null
        }

    }
}
