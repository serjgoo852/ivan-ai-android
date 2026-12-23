package com.ivan.ai.plugins.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class PluginInstallPayloadTest {
    @Test fun parsesStandaloneRadioJsonManifest() {
        val payload = PluginInstallPayload.parseJson("""{"id":"builtin.radio","title":"Интернет-радио","description":"Радио","version":"1.1.0","engine":"radio"}""")
        assertTrue(payload is PluginInstallPayload.Data)
        val pack = (payload as PluginInstallPayload.Data).pack
        assertEquals("builtin.radio", pack.id)
        assertEquals(PluginPackage.ENGINE_RADIO, pack.engine)
    }
    @Test fun parsesStandaloneNotesJsonPackage() {
        val payload = PluginInstallPayload.parseJson("""{"plugin":{"id":"ivan.plugin.notes","name":"Заметки","version":"1.0.0","cardSchema":"notes.compact.v1","initialData":{"notes":[]}},"notes":[]}""")
        assertTrue(payload is PluginInstallPayload.Notes)
        val pack = (payload as PluginInstallPayload.Notes).pack
        assertEquals("ivan.plugin.notes", pack.plugin.id)
        assertTrue(pack.notes.isEmpty())
    }
    @Test fun parsesNestedTimerPluginManifestAndPresets() {
        val payload = PluginInstallPayload.parseJson("""{"format":"ivan-plugin-pack","plugin":{"id":"ivan.plugin.timers","name":"Таймеры","description":"Таймеры и пресеты","version":"1.0.0","engine":"timers","presets":[{"id":"tea","title":"Чай","durationSeconds":300}]}}""")
        assertTrue(payload is PluginInstallPayload.Data)
        val pack = (payload as PluginInstallPayload.Data).pack
        assertEquals("ivan.plugin.timers", pack.id)
        assertEquals(PluginPackage.ENGINE_TIMERS, pack.engine)
        assertEquals(1, pack.timerPresets.size)
        assertEquals(300, pack.timerPresets.single().durationSeconds)
    }
    @Test fun parsesEightCategoryConverterPackage() {
        val categoryIds = listOf("length", "mass", "temperature", "volume", "area", "speed", "time", "digital")
        val categoryJson = categoryIds.joinToString(",") { id ->
            """{"id":"$id","title":"$id","units":[{"id":"unit_a","title":"A","symbol":"${id}_a","factor":1.0},{"id":"unit_b","title":"B","symbol":"${id}_b","factor":2.0}]}"""
        }
        val manifest = """{"format":"ivan-plugin-pack","plugin":{"id":"ivan.plugin.converters","name":"Конвертеры","description":"Преобразование единиц","version":"1.0.0","engine":"converters"},"categories":[$categoryJson]}"""
        val payload = PluginInstallPayload.parseJson(manifest) as PluginInstallPayload.Data
        assertEquals(PluginPackage.ENGINE_CONVERTERS, payload.pack.engine)
        assertEquals("ivan.plugin.converters", payload.pack.id)
        assertEquals(8, payload.pack.converterCategories.size)
        assertEquals("unit_b", payload.pack.converterCategories.first().units.last().id)
    }

    @Test fun parsesOptionalEnglishPluginMetadataAndKeepsRussianFallback() {
        val payload = PluginInstallPayload.parseJson("""{"id":"ivan.plugin.timers","title":"Таймеры","title_en":"Timers","description":"Таймеры","description_en":"Countdown tools","version":"1.0.0","engine":"timers","presets":[{"id":"tea","title":"Чай","title_en":"Tea","durationSeconds":300}]}""") as PluginInstallPayload.Data
        assertEquals("Таймеры", payload.pack.title)
        assertEquals("Timers", payload.pack.titleEn)
        assertEquals("Countdown tools", payload.pack.descriptionEn)
        assertEquals("Tea", payload.pack.timerPresets.single().titleEn)
    }

    @Test fun parsesOptionalEnglishNotesMetadata() {
        val payload = PluginInstallPayload.parseJson("""{"plugin":{"id":"ivan.plugin.notes","name":"Заметки","name_en":"Notes","description":"Блокнот","description_en":"Notebook","version":"1.0.0","cardSchema":"notes.compact.v1","initialData":{"notes":[]}},"notes":[]}""") as PluginInstallPayload.Notes
        assertEquals("Заметки", payload.pack.plugin.name)
        assertEquals("Notes", payload.pack.plugin.nameEn)
        assertEquals("Notebook", payload.pack.plugin.descriptionEn)
    }

    @Test fun parsesToysJsonManifestAsBuiltInEnginePackage() {
        val payload = PluginInstallPayload.parseJson("""{"id":"ivan.plugin.toys","title":"Игрушки","title_en":"Toys","description":"Игры","description_en":"Games","version":"1.0.0","engine":"toys","games":["wolf_eggs","tetris"],"tetris_melodies":["classic","calm","retro"]}""") as PluginInstallPayload.Data
        assertEquals(PluginPackage.TOYS_PLUGIN_ID, payload.pack.id)
        assertEquals(PluginPackage.ENGINE_TOYS, payload.pack.engine)
        assertEquals(2, payload.pack.toyGames.size)
    }

    @Test fun rejectsUnknownPluginIdWithClearMessage() {
        val error = assertThrows(IllegalStateException::class.java) {
            PluginInstallPayload.parseJson("""{"id":"ivan.plugin.unknown","title":"Неизвестный","description":"Тест","version":"1.0.0","engine":"unknown"}""")
        }
        assertTrue(error.message.orEmpty().contains("не поддерживается"))
    }
}
