package com.ivan.ai.plugins.catalog

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PluginPackageArchiveTest {
    private val manifest = """{"id":"test.schema","title":"Тестовый инструмент","description":"Тестовый ZIP-плагин","version":"1.0.0","engine":"schema_png","templateTitle":"Тест","templateNodes":["Старт","Финиш"]}"""

    @Test
    fun importsPluginManifestFromZip() {
        val pack = PluginPackageArchive.parse(zipOf("plugin.json" to manifest))
        assertEquals("test.schema", pack.id)
        assertEquals("Тестовый инструмент", pack.title)
        assertEquals(listOf("Старт", "Финиш"), pack.templateNodes)
    }

    @Test
    fun acceptsManifestInSubdirectory() {
        val pack = PluginPackageArchive.parse(zipOf("package/plugin.json" to manifest))
        assertEquals("test.schema", pack.id)
    }

    @Test
    fun rejectsArchiveWithoutManifest() {
        assertThrows(IllegalArgumentException::class.java) {
            PluginPackageArchive.parse(zipOf("README.txt" to "no plugin"))
        }
    }

    @Test
    fun rejectsPathTraversal() {
        assertThrows(IllegalArgumentException::class.java) {
            PluginPackageArchive.parse(zipOf("../plugin.json" to manifest))
        }
    }

    @Test
    fun rejectsMultipleManifests() {
        assertThrows(IllegalArgumentException::class.java) {
            PluginPackageArchive.parse(zipOf("plugin.json" to manifest, "nested/manifest.json" to manifest))
        }
    }

    private fun zipOf(vararg entries: Pair<String, String>): ByteArrayInputStream {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, value) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return ByteArrayInputStream(bytes.toByteArray())
    }
}
