package com.ivan.ai.plugins.radio

data class RadioStation(val id: String, val name: String, val streamUrl: String, val genre: String = "Интернет-радио", val userAdded: Boolean = false) {
    init { require(id.isNotBlank()); require(name.isNotBlank()); require(isValidStreamUrl(streamUrl)) }
    companion object {
        fun isValidStreamUrl(value: String): Boolean {
            val uri = runCatching { java.net.URI(value.trim()) }.getOrNull() ?: return false
            return uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null
        }
        val DEFAULTS = listOf(
            RadioStation("paradise", "Radio Paradise", "https://stream.radioparadise.com/mp3-128", "Разная музыка"),
            RadioStation("groovesalad", "SomaFM Groove Salad", "https://ice.somafm.com/groovesalad", "Chill / Ambient"),
            RadioStation("indiepop", "SomaFM Indie Pop Rocks!", "https://ice.somafm.com/indiepop", "Indie Pop")
        )
    }
}
