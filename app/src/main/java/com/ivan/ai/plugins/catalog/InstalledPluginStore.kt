package com.ivan.ai.plugins.catalog

import android.content.Context
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject
import com.ivan.ai.plugins.notes.NotesPackage
import com.ivan.ai.plugins.notes.NotesStore

internal object InstalledPluginStorePolicy {
    const val STUDY_ASSISTANT_ASSET_PATH = "plugins/ivan-study-assistant-8-9.json"
    const val STUDY_ASSISTANT_SHA256 = "2d5279de37c1fe84a1ebdc53839a8884390cb7bcc1b96beec3b590da0b527346"

    fun shouldSeedStudyAssistant(installedIds: Set<String>, seedCompleted: Boolean): Boolean =
        PluginPackage.STUDY_ASSISTANT_PLUGIN_ID !in installedIds && !seedCompleted

    fun isStudyAssistant(pack: PluginPackage): Boolean =
        pack.id == PluginPackage.STUDY_ASSISTANT_PLUGIN_ID &&
            pack.engine == PluginPackage.ENGINE_STUDY_ASSISTANT

    fun shouldUpgradeBundledStudyAssistant(installedVersion: String?, bundledVersion: String): Boolean =
        installedVersion == null || compareVersions(bundledVersion, installedVersion) > 0

    fun schemaPngOnly(packages: List<PluginPackage>): List<PluginPackage> =
        packages.filter { it.engine == PluginPackage.ENGINE_SCHEMA_PNG }

    fun findById(packages: List<PluginPackage>, id: String): PluginPackage? =
        packages.firstOrNull { it.id == id }

    fun compareVersions(left: String, right: String): Int {
        val a = left.split(".").map { it.toIntOrNull() ?: 0 }
        val b = right.split(".").map { it.toIntOrNull() ?: 0 }
        for (index in 0 until maxOf(a.size, b.size)) {
            val comparison = (a.getOrElse(index) { 0 }).compareTo(b.getOrElse(index) { 0 })
            if (comparison != 0) return comparison
        }
        return 0
    }

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
}

class InstalledPluginStore(context: Context) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, "ivan_plugins").apply { mkdirs() }
    private val notesRegistrationPreferences = appContext.getSharedPreferences(
        "ivan_notes_plugin_registration_v1", Context.MODE_PRIVATE
    )

    private fun notesExplicitlyUninstalled(): Boolean =
        notesRegistrationPreferences.getBoolean("notes_explicitly_uninstalled", false)

    init {
        // One-time migration: the previous app version shipped Radio and Notes as
        // always-registered built-ins. Persist removable manifests so users can
        // uninstall them; the migration flag prevents reinstalling after removal.
        val migration = appContext.getSharedPreferences("ivan_plugin_install_migration_v1", Context.MODE_PRIVATE)
        if (!migration.getBoolean("legacy_plugins_migrated", false)) {
            if (!isInstalled("builtin.radio")) {
                install(
                    PluginPackage(
                        id = "builtin.radio",
                        title = "Интернет-радио",
                        description = "Интернет-радиостанции и пользовательские HTTPS-потоки.",
                        version = "1.1.0",
                        engine = PluginPackage.ENGINE_RADIO
                    )
                )
            }
            if (!notesExplicitlyUninstalled() && notesPackage() == null) {
                installNotes(NotesPackage.fromNotes(emptyList()))
            }
            migration.edit().putBoolean("legacy_plugins_migrated", true).apply()
        }

        // Self-heal a missing or corrupt registration marker on every app start.
        // An explicit user uninstall is persisted separately and is never undone.
        if (NotesPluginRegistrationPolicy.shouldRestore(
                packageIsValid = notesPackage() != null,
                explicitlyUninstalled = notesExplicitlyUninstalled()
            )
        ) {
            installNotes(NotesPackage.fromNotes(emptyList()))
        }
        notesRegistrationPreferences.edit()
            .putBoolean("notes_registration_restored", true)
            .apply()

        seedStudyAssistantPackageIfNeeded()

        // Publish the repaired installation state after registration has settled.
        // ChatAdapter may construct NotesStore before this store; this refresh keeps
        // NotesStateFlow consistent without changing adapter rendering behavior.
        NotesStore(appContext)
    }

    private fun seedStudyAssistantPackageIfNeeded() {
        val migration = appContext.getSharedPreferences(
            "ivan_plugin_install_migration_v1", Context.MODE_PRIVATE
        )
        // Read and validate the bundled manifest on every store initialization.
        // Older installed packages are upgraded in place; newer user-installed
        // versions are never downgraded. This also repairs stale restored app data.
        val bytes = appContext.assets.open(InstalledPluginStorePolicy.STUDY_ASSISTANT_ASSET_PATH).use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= PluginPackage.MAX_PACKAGE_BYTES) { "Study assistant asset is too large." }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        require(InstalledPluginStorePolicy.sha256(bytes) == InstalledPluginStorePolicy.STUDY_ASSISTANT_SHA256) {
            "Study assistant asset checksum mismatch."
        }
        val pack = PluginPackage.parse(String(bytes, Charsets.UTF_8))
        require(InstalledPluginStorePolicy.isStudyAssistant(pack)) {
            "Study assistant asset has an unexpected plugin identity."
        }
        val installed = studyAssistantPackage()
        if (InstalledPluginStorePolicy.shouldUpgradeBundledStudyAssistant(installed?.version, pack.version)) {
            install(pack)
        }
        migration.edit().putBoolean("study_assistant_asset_seeded_v1", true).apply()
    }

    /** All installed data-only packages, regardless of their compiled engine. */
    @Synchronized
    fun all(): List<PluginPackage> = directory.listFiles()
        ?.filter { it.isFile && it.extension == "json" }
        ?.sortedBy { it.name }
        ?.mapNotNull { file -> runCatching { PluginPackage.parse(file.readText(Charsets.UTF_8)) }.getOrNull() }
        .orEmpty()

    /** Only packages handled by the downloaded Schema-PNG adapter. */
    @Synchronized
    fun schemaPngPackages(): List<PluginPackage> =
        InstalledPluginStorePolicy.schemaPngOnly(all())

    @Synchronized
    fun findById(id: String): PluginPackage? = InstalledPluginStorePolicy.findById(all(), id)

    @Synchronized
    fun timerPackage(): PluginPackage? {
        val file = File(directory, "ivan.plugin.timers.json")
        if (!file.isFile) return null
        return runCatching { PluginPackage.parse(file.readText(Charsets.UTF_8)) }
            .getOrNull()?.takeIf { it.engine == PluginPackage.ENGINE_TIMERS }
    }

    @Synchronized
    fun convertersPackage(): PluginPackage? {
        val file = File(directory, PluginPackage.CONVERTER_PLUGIN_ID + ".json")
        if (!file.isFile) return null
        return runCatching { PluginPackage.parse(file.readText(Charsets.UTF_8)) }
            .getOrNull()?.takeIf { it.engine == PluginPackage.ENGINE_CONVERTERS }
    }

    @Synchronized
    fun toysPackage(): PluginPackage? {
        val file = File(directory, PluginPackage.TOYS_PLUGIN_ID + ".json")
        if (!file.isFile) return null
        return runCatching { PluginPackage.parse(file.readText(Charsets.UTF_8)) }
            .getOrNull()?.takeIf { it.engine == PluginPackage.ENGINE_TOYS }
    }

    @Synchronized
    fun studyAssistantPackage(): PluginPackage? {
        val file = File(directory, PluginPackage.STUDY_ASSISTANT_PLUGIN_ID + ".json")
        if (!file.isFile) return null
        return runCatching { PluginPackage.parse(file.readText(Charsets.UTF_8)) }
            .getOrNull()?.takeIf { it.engine == PluginPackage.ENGINE_STUDY_ASSISTANT }
    }

    @Synchronized
    fun radioPackage(): PluginPackage? {
        val file = File(directory, "builtin.radio.json")
        if (!file.isFile) return null
        return runCatching { PluginPackage.parse(file.readText(Charsets.UTF_8)) }
            .getOrNull()?.takeIf { it.engine == PluginPackage.ENGINE_RADIO }
    }

    @Synchronized
    fun notesPackage(): NotesPackage? {
        val file = File(directory, "${NotesPackage.PLUGIN_ID}.json")
        if (!file.isFile) return null
        return runCatching { NotesPackage.parse(file.readText(Charsets.UTF_8)) }.getOrNull()
    }

    @Synchronized
    fun isInstalled(id: String): Boolean = File(directory, "$id.json").isFile

    @Synchronized
    fun uninstall(id: String): Boolean {
        require(id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))) { "Invalid plugin id." }
        val target = File(directory, "$id.json")
        val removed = !target.exists() || target.delete()
        if (removed && id == NotesPackage.PLUGIN_ID) {
            notesRegistrationPreferences.edit()
                .putBoolean("notes_explicitly_uninstalled", true)
                .apply()
        }
        return removed
    }

    @Synchronized
    fun installedVersion(id: String): String? {
        require(id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))) { "Invalid plugin id." }
        val file = File(directory, "$id.json")
        if (!file.isFile) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            if (root.has("plugin")) root.getJSONObject("plugin").optString("version").takeIf { it.isNotBlank() }
            else root.optString("version").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    @Synchronized
    fun install(plugin: PluginPackage) {
        require(plugin.id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))) { "Invalid plugin id." }
        require(plugin.engine in setOf(PluginPackage.ENGINE_SCHEMA_PNG, PluginPackage.ENGINE_RADIO, PluginPackage.ENGINE_TIMERS, PluginPackage.ENGINE_CONVERTERS, PluginPackage.ENGINE_TOYS, PluginPackage.ENGINE_STUDY_ASSISTANT)) {
            "Unsupported installed plugin engine."
        }
        writeAtomically(plugin.id, plugin.toJson())
    }

    @Synchronized
    fun installNotes(plugin: NotesPackage) {
        require(plugin.plugin.id == NotesPackage.PLUGIN_ID) { "Invalid notes plugin id." }
        writeAtomically(plugin.plugin.id, plugin.toJson())
        notesRegistrationPreferences.edit()
            .putBoolean("notes_explicitly_uninstalled", false)
            .putBoolean("notes_registration_restored", true)
            .apply()
    }

    private fun writeAtomically(id: String, json: String) {
        val target = File(directory, "$id.json")
        val temporary = File(directory, "$id.json.tmp")
        val backup = File(directory, "$id.json.bak")
        temporary.writeText(json, Charsets.UTF_8)
        if (target.exists()) {
            if (backup.exists()) check(backup.delete()) { "Could not prepare plugin backup." }
            check(target.renameTo(backup)) { "Could not prepare previous plugin version." }
        }
        if (!temporary.renameTo(target)) {
            if (backup.exists()) backup.renameTo(target)
            temporary.delete()
            error("Could not save installed plugin.")
        }
        if (backup.exists()) backup.delete()
    }
}
