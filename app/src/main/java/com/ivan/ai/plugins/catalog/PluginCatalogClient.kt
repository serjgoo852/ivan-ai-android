package com.ivan.ai.plugins.catalog

import com.ivan.ai.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import com.ivan.ai.plugins.notes.NotesPackage

data class PluginCatalogEntry(
    val id: String,
    val title: String,
    val description: String,
    val packageFile: String,
    val sha256: String,
    val titleEn: String = "",
    val descriptionEn: String = "",
    internal val sourceBaseUrl: String? = null
)

class PluginCatalogClient {
    companion object {
        private const val RELEASE_BASE_URL =
            "https://raw.githubusercontent.com/serjgoo852/ivan-ai-android/refs/heads/main/plugins/"
        private const val DEBUG_BASE_URL =
            "https://raw.githubusercontent.com/serjgoo852/ivan-ai-android/refs/heads/feature/study-assistant-8-9/plugins/"
        private val BASE_URL: String
            get() = if (BuildConfig.DEBUG) DEBUG_BASE_URL else RELEASE_BASE_URL
        private const val MAX_CATALOG_BYTES = 64 * 1024
        // Transitional, checksum-verified source so Notes remains installable in PR builds
        // before its catalog entry reaches main. Once main contains Notes, this is unused.
        private const val NOTES_BOOTSTRAP_URL =
            "https://raw.githubusercontent.com/serjgoo852/ivan-ai-android/refs/heads/feat/notes-plugin-ui/plugins/"
    }

    fun fetchCatalog(): List<PluginCatalogEntry> {
        val primary = parseCatalog(
            JSONObject(readHttps(BASE_URL + "catalog.json", MAX_CATALOG_BYTES)),
            sourceBaseUrl = BASE_URL
        )
        if (primary.any { it.id == NotesPackage.PLUGIN_ID }) return primary

        val notesFallback = runCatching {
            parseCatalog(
                JSONObject(readHttps(NOTES_BOOTSTRAP_URL + "catalog.json", MAX_CATALOG_BYTES)),
                sourceBaseUrl = NOTES_BOOTSTRAP_URL
            ).singleOrNull { it.id == NotesPackage.PLUGIN_ID }
        }.getOrNull()
        return primary + listOfNotNull(notesFallback)
    }

    private fun parseCatalog(root: JSONObject, sourceBaseUrl: String?): List<PluginCatalogEntry> {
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
            val titleEn = item.optString("title_en", item.optString("name_en", "")).trim()
            val descriptionEn = item.optString("description_en", "").trim()
            require(id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))) { "Invalid catalog plugin ID." }
            require(title.isNotBlank() && title.length <= 80) { "Invalid catalog plugin title." }
            require(description.isNotBlank() && description.length <= 240) { "Invalid catalog plugin description." }
            require(titleEn.isBlank() || titleEn.length <= 80) { "Invalid English catalog plugin title." }
            require(descriptionEn.isBlank() || descriptionEn.length <= 240) { "Invalid English catalog plugin description." }
            PluginCatalogEntry(
                id = id,
                title = title,
                description = description,
                packageFile = file,
                sha256 = hash,
                titleEn = titleEn,
                descriptionEn = descriptionEn,
                sourceBaseUrl = sourceBaseUrl
            )
        }
    }

    fun download(entry: PluginCatalogEntry): PluginPackage {
        val bytes = readHttps((entry.sourceBaseUrl ?: BASE_URL) + "packages/" + entry.packageFile, PluginPackage.MAX_PACKAGE_BYTES)
            .toByteArray(Charsets.UTF_8)
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        require(actual == entry.sha256) { "Plugin package checksum mismatch." }
        val plugin = PluginPackage.parse(String(bytes, Charsets.UTF_8))
        require(plugin.id == entry.id) { "Plugin ID does not match the catalog." }
        require(plugin.title == entry.title) { "Plugin title does not match the catalog." }
        return plugin
    }

    fun downloadNotes(entry: PluginCatalogEntry): NotesPackage {
        require(entry.id == NotesPackage.PLUGIN_ID) { "Catalog entry is not the Notes plugin." }
        val bytes = readHttps((entry.sourceBaseUrl ?: BASE_URL) + "packages/" + entry.packageFile, NotesPackage.MAX_PACKAGE_BYTES)
            .toByteArray(Charsets.UTF_8)
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        require(actual == entry.sha256) { "Notes package checksum mismatch." }
        val plugin = NotesPackage.parse(String(bytes, Charsets.UTF_8))
        require(plugin.plugin.id == entry.id) { "Notes plugin ID does not match the catalog." }
        require(plugin.plugin.name == entry.title) { "Notes plugin title does not match the catalog." }
        return plugin
    }

    private fun readHttps(address: String, maxBytes: Int): String {
        val url = URL(address)
        require(url.protocol == "https" && url.host == "raw.githubusercontent.com") {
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
