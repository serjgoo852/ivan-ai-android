package com.ivan.ai.plugins.catalog

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Reads a data-only plugin package from ZIP. No archive entry is extracted to disk
 * and no executable code is accepted.
 */
object PluginPackageArchive {
    private const val MAX_ENTRIES = 64
    private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 128 * 1024
    private const val MAX_MANIFEST_BYTES = PluginPackage.MAX_PACKAGE_BYTES
    private val EXECUTABLE_EXTENSIONS = setOf("apk", "dex", "jar", "so", "class", "js", "py", "sh", "wasm")

    fun parse(input: InputStream): PluginPackage = PluginPackage.parse(readManifest(input))
    fun parsePayload(input: InputStream): PluginInstallPayload =
        PluginInstallPayload.parseJson(readManifest(input))

    internal fun readManifest(input: InputStream): String {
        var manifest: String? = null
        var entryCount = 0
        var totalBytes = 0

        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entryCount++
                require(entryCount <= MAX_ENTRIES) { "В ZIP слишком много файлов." }

                val safeName = entry.name.replace('\\', '/')
                require(safeName.isNotBlank() && !safeName.startsWith("/") &&
                    !safeName.split('/').any { it == ".." }) {
                    "В ZIP обнаружен небезопасный путь."
                }

                if (!entry.isDirectory) {
                    val baseName = safeName.substringAfterLast('/')
                    val extension = baseName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    require(extension !in EXECUTABLE_EXTENSIONS) {
                        "ZIP содержит исполняемый файл. Разрешены только пакеты данных."
                    }

                    val isManifest = baseName.equals("plugin.json", true) ||
                        baseName.equals("manifest.json", true)
                    val output = if (isManifest) ByteArrayOutputStream() else null
                    val buffer = ByteArray(4096)
                    var entryBytes = 0
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        entryBytes += count
                        totalBytes += count
                        require(totalBytes <= MAX_TOTAL_UNCOMPRESSED_BYTES) {
                            "Содержимое ZIP превышает допустимый размер."
                        }
                        if (isManifest) {
                            require(entryBytes <= MAX_MANIFEST_BYTES) {
                                "Файл описания плагина слишком большой."
                            }
                            output?.write(buffer, 0, count)
                        }
                    }

                    if (isManifest) {
                        require(manifest == null) { "В ZIP найдено несколько файлов описания плагина." }
                        require(entryBytes in 1..MAX_MANIFEST_BYTES) {
                            "Файл описания плагина пустой или слишком большой."
                        }
                        manifest = output?.toString(Charsets.UTF_8.name())
                    }
                }
                zip.closeEntry()
            }
        }

        return requireNotNull(manifest) { "В ZIP не найден plugin.json или manifest.json." }
    }
}
