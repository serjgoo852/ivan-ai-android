package com.ivan.ai.plugins.catalog

import android.content.Context
import java.io.File

class InstalledPluginStore(context: Context) {
    private val directory = File(context.filesDir, "ivan_plugins").apply { mkdirs() }

    @Synchronized
    fun all(): List<PluginPackage> = directory.listFiles()
        ?.filter { it.isFile && it.extension == "json" }
        ?.sortedBy { it.name }
        ?.mapNotNull { file -> runCatching { PluginPackage.parse(file.readText(Charsets.UTF_8)) }.getOrNull() }
        .orEmpty()

    @Synchronized
    fun isInstalled(id: String): Boolean = File(directory, "$id.json").isFile

    @Synchronized
    fun install(plugin: PluginPackage) {
        require(plugin.id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))) { "Invalid plugin id." }
        val target = File(directory, "${plugin.id}.json")
        val temporary = File(directory, "${plugin.id}.json.tmp")
        temporary.writeText(plugin.toJson(), Charsets.UTF_8)
        check(temporary.renameTo(target)) { "Could not save installed plugin." }
    }
}
