package com.ivan.ai.plugins.catalog

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PluginPackageTest {
    private val requiredCategories = listOf(
        "length", "mass", "temperature", "volume", "area", "speed", "time", "digital"
    )

    @Test fun acceptsExactlyTheEightSupportedConverterCategories() {
        val parsed = PluginPackage.parse(packageJson(requiredCategories))
        assertEquals(requiredCategories.toSet(), parsed.converterCategories.map { it.id }.toSet())
    }

    @Test fun rejectsMissingConverterCategory() {
        assertThrows(IllegalArgumentException::class.java) {
            PluginPackage.parse(packageJson(requiredCategories.dropLast(1)))
        }
    }

    @Test fun rejectsUnknownConverterCategoryEvenWhenCountIsEight() {
        val ids = requiredCategories.dropLast(1) + "currency"
        assertThrows(IllegalArgumentException::class.java) {
            PluginPackage.parse(packageJson(ids))
        }
    }

    @Test fun parsesToysManifestWithTwoGamesAndThreeMelodies() {
        val pack = PluginPackage.parse("""{"format":"ivan-plugin-pack","id":"ivan.plugin.toys","title":"Игрушки","title_en":"Toys","description":"Игры","description_en":"Games","version":"1.0.0","engine":"toys","games":["wolf_eggs","tetris"],"sound_enabled":true,"tetris_melodies":["classic","calm","retro"]}""")
        assertEquals(PluginPackage.TOYS_PLUGIN_ID, pack.id)
        assertEquals(PluginPackage.ENGINE_TOYS, pack.engine)
        assertEquals(setOf("wolf_eggs", "tetris"), pack.toyGames.toSet())
        assertEquals(listOf("classic", "calm", "retro"), pack.toyMelodies)
        assertEquals(true, pack.toySoundEnabled)
    }

    @Test fun rejectsUnknownToyGame() {
        assertThrows(IllegalArgumentException::class.java) {
            PluginPackage.parse("""{"id":"ivan.plugin.toys","title":"Игрушки","description":"Игры","version":"1.0.0","engine":"toys","games":["wolf_eggs","snake"]}""")
        }
    }

    @Test fun rejectsUnsupportedTetrisMelody() {
        assertThrows(IllegalArgumentException::class.java) {
            PluginPackage.parse("""{"id":"ivan.plugin.toys","title":"Игрушки","description":"Игры","version":"1.0.0","engine":"toys","games":["wolf_eggs","tetris"],"tetris_melodies":["classic","metal"]}""")
        }
    }

    private fun packageJson(categoryIds: List<String>): String = JSONObject().apply {
        put("format", PluginPackage.FORMAT)
        put("plugin", JSONObject()
            .put("id", PluginPackage.CONVERTER_PLUGIN_ID)
            .put("title", "Конвертеры")
            .put("description", "Тестовый пакет")
            .put("version", "1.0.0")
            .put("engine", PluginPackage.ENGINE_CONVERTERS))
        put("categories", JSONArray().apply {
            categoryIds.forEach { id ->
                put(JSONObject().put("id", id).put("title", id).put("units", JSONArray()
                    .put(JSONObject().put("id", "unit_a").put("title", "A").put("symbol", "unit_a").put("factor", 1.0))
                    .put(JSONObject().put("id", "unit_b").put("title", "B").put("symbol", "unit_b").put("factor", 2.0))))
            }
        })
    }.toString()
}
