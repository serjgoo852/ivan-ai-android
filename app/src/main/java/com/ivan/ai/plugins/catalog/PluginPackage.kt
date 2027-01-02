package com.ivan.ai.plugins.catalog

import org.json.JSONObject
import org.json.JSONArray
import com.ivan.ai.plugins.converters.ConverterCategory
import com.ivan.ai.plugins.converters.ConverterUnit

data class StudySubject(
    val id: String,
    val title: String,
    val titleEn: String = "",
    val grades: List<Int> = emptyList(),
    val textbooks: List<String> = emptyList(),
    val note: String = ""
)

data class TimerPreset(val id: String, val title: String, val durationSeconds: Int, val titleEn: String = "")

/**
 * Data-only plugin package. It can select an engine already compiled into Ivan AI;
 * it cannot provide executable code.
 */
data class PluginPackage(
    val id: String,
    val title: String,
    val description: String,
    val version: String,
    val engine: String,
    val templateTitle: String = "",
    val templateNodes: List<String> = emptyList(),
    val timerPresets: List<TimerPreset> = emptyList(),
    val converterCategories: List<ConverterCategory> = emptyList(),
    val titleEn: String = "",
    val descriptionEn: String = "",
    val toyGames: List<String> = emptyList(),
    val toyMelodies: List<String> = listOf("classic", "calm", "retro"),
    val toySoundEnabled: Boolean = true,
    val studySubjects: List<StudySubject> = emptyList()
) {
    companion object {
        const val FORMAT = "ivan-plugin-pack"
        const val TIMER_PLUGIN_ID = "ivan.plugin.timers"
        const val RADIO_PLUGIN_ID = "builtin.radio"
        const val ENGINE_SCHEMA_PNG = "schema_png"
        const val ENGINE_RADIO = "radio"
        const val ENGINE_TIMERS = "timers"
        const val CONVERTER_PLUGIN_ID = "ivan.plugin.converters"
        const val ENGINE_CONVERTERS = "converters"
        const val TOYS_PLUGIN_ID = "ivan.plugin.toys"
        const val ENGINE_TOYS = "toys"
        const val STUDY_ASSISTANT_PLUGIN_ID = "ivan.plugin.study-assistant-8-9"
        const val ENGINE_STUDY_ASSISTANT = "study_assistant"
        private val REQUIRED_CONVERTER_CATEGORY_IDS = setOf(
            "length", "mass", "temperature", "volume", "area", "speed", "time", "digital"
        )
        const val MAX_PACKAGE_BYTES = 32 * 1024
        const val MAX_PACKAGES = 30

        fun parse(json: String): PluginPackage {
            require(json.toByteArray(Charsets.UTF_8).size in 1..MAX_PACKAGE_BYTES) {
                "Plugin package is empty or too large."
            }
            val obj = JSONObject(json)
            val format = obj.optString("format", "").trim()
            require(format.isEmpty() || format == FORMAT) {
                "Неподдерживаемый формат пакета плагина: $format"
            }
            val pluginObj = obj.optJSONObject("plugin") ?: JSONObject()
            // Root values take precedence; nested plugin values are the fallback.
            val id = obj.optString("id", "").trim()
                .ifBlank { pluginObj.optString("id", "").trim() }
            val name = obj.optString("name", "").trim()
                .ifBlank { pluginObj.optString("name", "").trim() }
            val title = obj.optString("title", "").trim()
                .ifBlank { pluginObj.optString("title", "").trim() }
                .ifBlank { name }
                .ifBlank { pluginObj.optString("name", "").trim() }
            val description = obj.optString("description", "").trim()
                .ifBlank { pluginObj.optString("description", "Встроенный плагин Ivan AI.").trim() }
            val titleEn = obj.optString("title_en", obj.optString("name_en", "")).trim()
                .ifBlank { pluginObj.optString("title_en", pluginObj.optString("name_en", "")).trim() }
            val descriptionEn = obj.optString("description_en", "").trim()
                .ifBlank { pluginObj.optString("description_en", "").trim() }
            val version = obj.optString("version", "").trim()
                .ifBlank { pluginObj.optString("version", "").trim() }
            val engine = obj.optString("engine", "").trim()
                .ifBlank { pluginObj.optString("engine", "").trim() }
            require(id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))) { "Invalid plugin id." }
            require(title.isNotBlank() && title.length <= 80) { "Invalid plugin title." }
            require(description.isNotBlank() && description.length <= 240) { "Invalid plugin description." }
            require(titleEn.isBlank() || titleEn.length <= 80) { "Invalid English plugin title." }
            require(descriptionEn.isBlank() || descriptionEn.length <= 240) { "Invalid English plugin description." }
            require(version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))) { "Invalid plugin version." }
            when (engine) {
                ENGINE_SCHEMA_PNG -> {
                    val templateTitle = obj.getString("templateTitle").trim()
                    val nodesJson = obj.getJSONArray("templateNodes")
                    require(templateTitle.isNotBlank() && templateTitle.length <= 80) { "Invalid template title." }
                    require(nodesJson.length() in 1..12) { "A template must contain 1 to 12 blocks." }
                    val nodes = (0 until nodesJson.length()).map { index ->
                        nodesJson.getString(index).trim().also {
                            require(it.isNotBlank() && it.length <= 100) { "Invalid template block." }
                        }
                    }
                    return PluginPackage(id, title, description, version, engine, templateTitle, nodes,
                        titleEn = titleEn, descriptionEn = descriptionEn)
                }
                ENGINE_RADIO -> {
                    require(id == RADIO_PLUGIN_ID) { "Radio package has an unexpected plugin id." }
                    return PluginPackage(id, title, description, version, engine,
                        titleEn = titleEn, descriptionEn = descriptionEn)
                }
                ENGINE_TIMERS -> {
                    require(id == TIMER_PLUGIN_ID) { "Timer package has an unexpected plugin id." }
                    val items = obj.optJSONArray("presets") ?: pluginObj.optJSONArray("presets") ?: JSONArray()
                    require(items.length() <= 16) { "Too many timer presets." }
                    val presets = (0 until items.length()).map { i ->
                        val item = items.getJSONObject(i)
                        val presetId = item.getString("id").trim()
                        val presetTitle = item.optString("title", item.optString("name", "")).trim()
                        val presetTitleEn = item.optString("title_en", item.optString("name_en", "")).trim()
                        val seconds = item.getInt("durationSeconds")
                        require(presetId.matches(Regex("[a-z0-9][a-z0-9_-]{0,31}"))) { "Invalid timer preset id." }
                        require(presetTitle.isNotBlank() && presetTitle.length <= 48 && presetTitleEn.length <= 48) { "Invalid timer preset title." }
                        require(seconds in 1..86400) { "Timer preset duration is out of range." }
                        TimerPreset(presetId, presetTitle, seconds, presetTitleEn)
                    }
                    return PluginPackage(id, title, description, version, engine, timerPresets = presets,
                        titleEn = titleEn, descriptionEn = descriptionEn)
                }
                ENGINE_CONVERTERS -> {
                    require(id == CONVERTER_PLUGIN_ID) { "У движка converters неверный ID плагина." }
                    val items = obj.optJSONArray("categories") ?: pluginObj.optJSONArray("categories") ?: JSONArray()
                    require(items.length() in 1..8) { "Пакет конвертеров должен содержать от 1 до 8 категорий." }
                    val categoryIds = mutableSetOf<String>()
                    val categories = (0 until items.length()).map { index ->
                        val item = items.getJSONObject(index)
                        val categoryId = item.getString("id").trim()
                        val categoryTitle = item.getString("title").trim()
                        val categoryTitleEn = item.optString("title_en", item.optString("name_en", "")).trim()
                        require(categoryId.matches(Regex("[a-z][a-z0-9_-]{1,31}")) && categoryIds.add(categoryId)) { "Некорректный или повторяющийся ID категории конвертации." }
                        require(categoryTitle.isNotBlank() && categoryTitle.length <= 48 && categoryTitleEn.length <= 48) { "Некорректное название категории." }
                        val unitsJson = item.getJSONArray("units")
                        require(unitsJson.length() in 2..32) { "В категории должно быть от 2 до 32 единиц." }
                        val unitIds = mutableSetOf<String>()
                        val aliasOwners = mutableMapOf<String, String>()
                        val units = (0 until unitsJson.length()).map { unitIndex ->
                            val unit = unitsJson.getJSONObject(unitIndex)
                            val unitId = unit.getString("id").trim()
                            val unitTitle = unit.getString("title").trim()
                            val unitTitleEn = unit.optString("title_en", unit.optString("name_en", "")).trim()
                            val symbol = unit.getString("symbol").trim()
                            val factor = unit.getDouble("factor")
                            val offset = unit.optDouble("offset", 0.0)
                            require(unitId.matches(Regex("[a-z][a-z0-9_-]{0,31}")) && unitIds.add(unitId)) { "Некорректный или повторяющийся ID единицы." }
                            require(unitTitle.isNotBlank() && unitTitle.length <= 48 && unitTitleEn.length <= 48 && symbol.isNotBlank() && symbol.length <= 16) { "Некорректное название или обозначение единицы." }
                            require(factor.isFinite() && factor > 0.0 && offset.isFinite()) { "Коэффициент должен быть положительным, коэффициент и смещение — конечными числами." }
                            val aliasesJson = unit.optJSONArray("aliases") ?: JSONArray()
                            require(aliasesJson.length() <= 24) { "Слишком много псевдонимов единицы." }
                            val aliases = (0 until aliasesJson.length()).map { aliasIndex ->
                                aliasesJson.getString(aliasIndex).trim().also { require(it.isNotBlank() && it.length <= 48) { "Некорректный псевдоним единицы." } }
                            }.distinct()
                            (aliases + symbol + unitTitle).forEach { alias ->
                                val key = alias.lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ")
                                val owner = aliasOwners.putIfAbsent(key, unitId)
                                require(owner == null || owner == unitId) { "Псевдоним «" + alias + "» неоднозначен в категории «" + categoryTitle + "»." }
                            }
                            ConverterUnit(unitId, unitTitle, symbol, aliases, factor, offset, unitTitleEn)
                        }
                        ConverterCategory(categoryId, categoryTitle, units, categoryTitleEn)
                    }
                    require(categoryIds == REQUIRED_CONVERTER_CATEGORY_IDS) {
                        "Пакет конвертеров должен содержать ровно восемь поддерживаемых категорий: длина, масса, температура, объём, площадь, скорость, время и цифровые данные."
                    }
                    return PluginPackage(id, title, description, version, engine, converterCategories = categories,
                        titleEn = titleEn, descriptionEn = descriptionEn)
                }
                ENGINE_STUDY_ASSISTANT -> {
                    require(id == STUDY_ASSISTANT_PLUGIN_ID) { "Неверный ID учебного помощника." }
                    val items = obj.optJSONArray("subjects") ?: pluginObj.optJSONArray("subjects") ?: JSONArray()
                    require(items.length() in 1..20) { "Учебный помощник должен содержать от 1 до 20 предметов." }
                    val ids = mutableSetOf<String>()
                    val subjects = (0 until items.length()).map { index ->
                        val item = items.getJSONObject(index)
                        val subjectId = item.getString("id").trim()
                        val subjectTitle = item.getString("title").trim()
                        val subjectTitleEn = item.optString("title_en", "").trim()
                        require(subjectId.matches(Regex("[a-z][a-z0-9_-]{1,47}")) && ids.add(subjectId)) {
                            "Некорректный или повторяющийся ID предмета."
                        }
                        require(subjectTitle.isNotBlank() && subjectTitle.length <= 64 && subjectTitleEn.length <= 64) {
                            "Некорректное название предмета."
                        }
                        val gradesJson = item.optJSONArray("grades") ?: JSONArray()
                        require(gradesJson.length() <= 3) { "Слишком много классов у предмета." }
                        val grades = (0 until gradesJson.length()).map { gradesJson.getInt(it) }
                        require(grades.distinct().size == grades.size && grades.all { it in 7..9 }) {
                            "Некорректный список классов предмета."
                        }
                        val textbooksJson = item.optJSONArray("textbooks") ?: JSONArray()
                        require(textbooksJson.length() <= 12) { "Слишком много учебников у предмета." }
                        val textbooks = (0 until textbooksJson.length()).map { textbookIndex ->
                            textbooksJson.getString(textbookIndex).trim().also {
                                require(it.isNotBlank() && it.length <= 160) { "Некорректная запись учебника." }
                            }
                        }
                        val note = item.optString("note", "").trim()
                        require(note.length <= 240) { "Слишком длинное примечание к предмету." }
                        StudySubject(subjectId, subjectTitle, subjectTitleEn, grades, textbooks, note)
                    }
                    return PluginPackage(id, title, description, version, engine,
                        titleEn = titleEn, descriptionEn = descriptionEn, studySubjects = subjects)
                }
                ENGINE_TOYS -> {
                    require(id == TOYS_PLUGIN_ID) { "У движка toys неверный ID плагина." }
                    val gamesJson = obj.optJSONArray("games") ?: pluginObj.optJSONArray("games") ?: JSONArray()
                    val games = (0 until gamesJson.length()).map { gamesJson.getString(it).trim() }.distinct()
                    require(games.toSet() == setOf("wolf_eggs", "tetris") || games.toSet() == setOf("wolf_eggs", "tetris", "spider_solitaire")) { "Пакет «Игрушки» должен содержать Wolf and Eggs, Tetris и, в актуальной версии, Spider Solitaire." }
                    val melodiesJson = obj.optJSONArray("tetris_melodies") ?: JSONArray().put("classic").put("calm").put("retro")
                    val melodies = (0 until melodiesJson.length()).map { melodiesJson.getString(it).trim() }.distinct()
                    require(melodies.size in 2..3 && melodies.all { it in setOf("classic", "calm", "retro") }) { "Некорректные мелодии Тетриса." }
                    return PluginPackage(id, title, description, version, engine,
                        titleEn = titleEn, descriptionEn = descriptionEn,
                        toyGames = games, toyMelodies = melodies,
                        toySoundEnabled = obj.optBoolean("sound_enabled", true))
                }
                else -> error("Неподдерживаемый движок плагина «$engine».")
            }
        }
    }

    fun toJson(): String = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("description", description)
        if (titleEn.isNotBlank()) put("title_en", titleEn)
        if (descriptionEn.isNotBlank()) put("description_en", descriptionEn)
        put("version", version)
        put("engine", engine)
        if (engine == ENGINE_SCHEMA_PNG) {
            put("templateTitle", templateTitle)
            put("templateNodes", org.json.JSONArray(templateNodes))
        }
        if (engine == ENGINE_CONVERTERS) {
            put("categories", JSONArray().apply {
                converterCategories.forEach { category ->
                    put(JSONObject().put("id", category.id).put("title", category.title).apply {
                        if (category.titleEn.isNotBlank()) put("title_en", category.titleEn)
                    }.put("units", JSONArray().apply {
                        category.units.forEach { unit ->
                            put(JSONObject().put("id", unit.id).put("title", unit.title).apply {
                                if (unit.titleEn.isNotBlank()) put("title_en", unit.titleEn)
                            }.put("symbol", unit.symbol)
                                .put("aliases", JSONArray(unit.aliases)).put("factor", unit.factor).put("offset", unit.offset))
                        }
                    }))
                }
            })
        }
        if (engine == ENGINE_STUDY_ASSISTANT) {
            put("subjects", JSONArray().apply {
                studySubjects.forEach { subject ->
                    put(JSONObject().put("id", subject.id).put("title", subject.title).apply {
                        if (subject.titleEn.isNotBlank()) put("title_en", subject.titleEn)
                        if (subject.grades.isNotEmpty()) put("grades", JSONArray(subject.grades))
                        if (subject.textbooks.isNotEmpty()) put("textbooks", JSONArray(subject.textbooks))
                        if (subject.note.isNotBlank()) put("note", subject.note)
                    })
                }
            })
        }
        if (engine == ENGINE_TOYS) {
            put("games", JSONArray(toyGames))
            put("tetris_melodies", JSONArray(toyMelodies))
            put("sound_enabled", toySoundEnabled)
        }
        if (engine == ENGINE_TIMERS) {
            put("presets", JSONArray().apply {
                timerPresets.forEach { preset ->
                    put(JSONObject().put("id", preset.id).put("title", preset.title)
                        .put("durationSeconds", preset.durationSeconds).apply {
                            if (preset.titleEn.isNotBlank()) put("title_en", preset.titleEn)
                        })
                }
            })
        }
    }.toString()
}
