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

    @Test fun parsesAndSerializesEnglishConverterLabelsWithoutChangingRussianFallbacks() {
        val source = JSONObject(packageJson(requiredCategories)).apply {
            getJSONObject("plugin").put("title_en", "Converters").put("description_en", "Offline unit conversion.")
            val firstCategory = getJSONArray("categories").getJSONObject(0)
            firstCategory.put("title_en", "Length")
            firstCategory.getJSONArray("units").getJSONObject(0).put("title_en", "Millimeter")
        }.toString()
        val parsed = PluginPackage.parse(source)
        assertEquals("Конвертеры", parsed.title)
        assertEquals("Converters", parsed.titleEn)
        assertEquals("Offline unit conversion.", parsed.descriptionEn)
        assertEquals("Length", parsed.converterCategories.first { it.id == "length" }.titleEn)
        assertEquals("Millimeter", parsed.converterCategories.first { it.id == "length" }.units.first().titleEn)
        val serialized = JSONObject(parsed.toJson())
        assertEquals("Length", serialized.getJSONArray("categories").getJSONObject(0).getString("title_en"))
        assertEquals("Millimeter", serialized.getJSONArray("categories").getJSONObject(0)
            .getJSONArray("units").getJSONObject(0).getString("title_en"))
    }

    @Test fun parsesEnglishTimerPresetLabelsAndKeepsBlankFallback() {
        val source = """{"format":"ivan-plugin-pack","plugin":{"id":"ivan.plugin.timers","title":"Таймеры","title_en":"Timers","description":"Описание","description_en":"Background timers","version":"1.0.0","engine":"timers"},"presets":[{"id":"tea","title":"Чай","title_en":"Tea","durationSeconds":300},{"id":"coffee","title":"Кофе","durationSeconds":240}]}"""
        val parsed = PluginPackage.parse(source)
        assertEquals("Timers", parsed.titleEn)
        assertEquals("Background timers", parsed.descriptionEn)
        assertEquals("Tea", parsed.timerPresets.first { it.id == "tea" }.titleEn)
        assertEquals("", parsed.timerPresets.first { it.id == "coffee" }.titleEn)
        val serialized = JSONObject(parsed.toJson()).getJSONArray("presets")
        assertEquals("Tea", serialized.getJSONObject(0).getString("title_en"))
        org.junit.Assert.assertFalse(serialized.getJSONObject(1).has("title_en"))
    }

    @Test fun importsLegacyConverterPackageWithoutEnglishMetadata() {
        val parsed = PluginPackage.parse(packageJson(requiredCategories))
        assertEquals("Конвертеры", parsed.title)
        assertEquals("", parsed.titleEn)
        assertEquals("", parsed.descriptionEn)
        assertEquals(true, parsed.converterCategories.all { it.titleEn.isEmpty() })
        assertEquals(true, parsed.converterCategories.flatMap { it.units }.all { it.titleEn.isEmpty() })

        val serialized = JSONObject(parsed.toJson())
        assertEquals(false, serialized.has("title_en"))
        assertEquals(false, serialized.has("description_en"))
        val categories = serialized.getJSONArray("categories")
        for (index in 0 until categories.length()) {
            val category = categories.getJSONObject(index)
            assertEquals(false, category.has("title_en"))
            val units = category.getJSONArray("units")
            for (unitIndex in 0 until units.length()) {
                assertEquals(false, units.getJSONObject(unitIndex).has("title_en"))
            }
        }
    }

    @Test fun importsLegacyTimerPackageWithoutEnglishMetadata() {
        val source = """{"format":"ivan-plugin-pack","plugin":{"id":"ivan.plugin.timers","title":"Таймеры","description":"Старые пользовательские таймеры","version":"1.0.0","engine":"timers"},"presets":[{"id":"tea","title":"Чай","durationSeconds":300}]}"""
        val parsed = PluginPackage.parse(source)
        assertEquals("Таймеры", parsed.title)
        assertEquals("", parsed.titleEn)
        assertEquals("", parsed.descriptionEn)
        assertEquals("", parsed.timerPresets.single().titleEn)

        val serialized = JSONObject(parsed.toJson())
        assertEquals(false, serialized.has("title_en"))
        assertEquals(false, serialized.has("description_en"))
        assertEquals(false, serialized.getJSONArray("presets").getJSONObject(0).has("title_en"))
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

    @Test fun parsesToysManifestWithSpiderSolitaireAsThirdGame() {
        val pack = PluginPackage.parse("""{"format":"ivan-plugin-pack","id":"ivan.plugin.toys","title":"Игрушки","description":"Игры","version":"1.0.0","engine":"toys","games":["wolf_eggs","tetris","spider_solitaire"]}""")
        assertEquals(setOf("wolf_eggs", "tetris", "spider_solitaire"), pack.toyGames.toSet())
        assertEquals(3, pack.toyGames.size)
        assertEquals(setOf("wolf_eggs", "tetris", "spider_solitaire"),
            JSONObject(pack.toJson()).getJSONArray("games").let { array ->
                (0 until array.length()).map { array.getString(it) }.toSet()
            })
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
