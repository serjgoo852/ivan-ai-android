package com.ivan.ai.plugins.catalog

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class PluginCatalogEntry(
    val id: String,
    val title: String,
    val description: String,
    val packageFile: String,
    val sha256: String
)

class PluginCatalogClient {
    companion object {
        private const val BASE_URL =
            "https://raw.githubusercontent.com/serjgoo852/ivan-ai-android/refs/heads/feature/plugin-system-png/plugins/"
        private const val MAX_CATALOG_BYTES = 64 * 1024
    }

    fun fetchCatalog(): List<PluginCatalogEntry> {
        val root = JSONObject(readHttps(BASE_URL + "catalog.json", MAX_CATALOG_BYTES))
        val entries = root.getJSONArray("plugins")
        require(entries.length() in 1..PluginPackage.MAX_PACKAGES) { "Invalid catalog size." }
        return (0 until entries.length()).map { index ->
            val item = entries.getJSONObject(index)
            val file = item.getString("packageFile")
            val hash = item.getString("sha256").lowercase()
            require(file.matches(Regex("[a-z0-9][a-z0-9._-]{1,80}\\.json"))) {
                "Invalid package filename."
            }
            require(hash.matches(Regex("[a-f0-9]{64}"))) { "Invalid package checksum." }
            val id = item.getString("id")
            val title = item.getString("title")
            val description = item.getString("description")
            require(id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))) { "Invalid catalog plugin ID." }
            require(title.isNotBlank() && title.length <= 80) { "Invalid catalog plugin title." }
            require(description.isNotBlank() && description.length <= 240) { "Invalid catalog plugin description." }
            PluginCatalogEntry(
                id = id,
                title = title,
                description = description,
                packageFile = file,
                sha256 = hash
            )
        }
    }

    fun downloadFromUrl(address: String): PluginPackage {
        val parsed = URL(address.trim())
        require(parsed.protocol == "https" && parsed.userInfo == null &&
            (parsed.port == -1 || parsed.port == 443) && parsed.host.isNotBlank()) {
            "Only direct HTTPS plugin links are supported."
        }
        require(parsed.host !in setOf("localhost", "127.0.0.1", "10.0.2.2")) {
            "Local addresses are not allowed."
        }
        return PluginPackage.parse(readHttps(parsed.toString(), PluginPackage.MAX_PACKAGE_BYTES, allowAnyHttpsHost = true))
    }

    fun download(entry: PluginCatalogEntry): PluginPackage {
        val bytes = readHttps(BASE_URL + "packages/" + entry.packageFile, PluginPackage.MAX_PACKAGE_BYTES)
            .toByteArray(Charsets.UTF_8)
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        require(actual == entry.sha256) { "Plugin package checksum mismatch." }
        val plugin = PluginPackage.parse(String(bytes, Charsets.UTF_8))
        require(plugin.id == entry.id) { "Plugin ID does not match the catalog." }
        require(plugin.title == entry.title) { "Plugin title does not match the catalog." }
        return plugin
    }

    private fun readHttps(address: String, maxBytes: Int, allowAnyHttpsHost: Boolean = false): String {
        val url = URL(address)
        require(url.protocol == "https" && (url.host == "raw.githubusercontent.com" || allowAnyHttpsHost)) {
            "Untrusted plugin catalog host."
        }
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 20_000
            requestMethod = "GET"
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "IvanAI-PluginCatalog/1")
        }
        try {
            require(connection.responseCode == HttpURLConnection.HTTP_OK) {
                "Catalog server returned HTTP ${connection.responseCode}."
            }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= maxBytes) { "Downloaded plugin data is too large." }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }
}
