package com.ivan.ai.plugins.notes

import org.json.JSONArray
import org.json.JSONObject

data class NoteRecord(
    val id: String,
    val title: String,
    val text: String,
    val createdAt: Long,
    val updatedAt: Long,
    val tag: String = ""
)

data class NotesPluginMetadata(
    val id: String = NotesPackage.PLUGIN_ID,
    val name: String = "Заметки",
    val version: String = "1.0.0",
    val triggers: List<String> = NotesPackage.DEFAULT_TRIGGERS,
    val cardSchema: String = NotesPackage.CARD_SCHEMA
)

data class NotesPackage(
    val plugin: NotesPluginMetadata,
    val notes: List<NoteRecord>
) {
    fun toJson(): String {
        val metadata = JSONObject()
            .put("id", plugin.id)
            .put("name", plugin.name)
            .put("version", plugin.version)
            .put("triggers", JSONArray(plugin.triggers))
            .put("cardSchema", plugin.cardSchema)
            .put("initialData", JSONObject().put("notes", JSONArray()))
        val noteArray = JSONArray()
        notes.forEach { note ->
            noteArray.put(
                JSONObject()
                    .put("id", note.id)
                    .put("title", note.title)
                    .put("text", note.text)
                    .put("createdAt", note.createdAt)
                    .put("updatedAt", note.updatedAt)
                    .put("tag", note.tag)
            )
        }
        return JSONObject().put("plugin", metadata).put("notes", noteArray).toString(2)
    }

    companion object {
        const val PLUGIN_ID = "ivan.plugin.notes"
        const val CARD_SCHEMA = "notes.compact.v1"
        const val MAX_PACKAGE_BYTES = 512 * 1024
        const val MAX_NOTES = 2000
        val DEFAULT_TRIGGERS = listOf(
            "запиши <текст>",
            "найди заметку <запрос>",
            "покажи заметки",
            "удали заметку <id/название>"
        )

        fun parse(json: String): NotesPackage {
            require(json.toByteArray(Charsets.UTF_8).size in 1..MAX_PACKAGE_BYTES) {
                "JSON-пакет заметок пустой или превышает 512 КиБ."
            }
            val root = JSONObject(json)
            val metadata = root.getJSONObject("plugin")
            val id = metadata.getString("id").trim()
            require(id == PLUGIN_ID) { "Это не пакет плагина «Заметки»." }
            val name = metadata.optString("name", "Заметки").trim().ifBlank { "Заметки" }
            require(name.length <= 80) { "Слишком длинное название плагина." }
            val version = metadata.optString("version", "1.0.0").trim()
            require(version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))) { "Неверная версия пакета." }
            val schema = metadata.optString("cardSchema", CARD_SCHEMA).trim()
            require(schema == CARD_SCHEMA) { "Неподдерживаемая схема карточки заметок." }
            val triggersJson = metadata.optJSONArray("triggers")
            val triggers = if (triggersJson == null) DEFAULT_TRIGGERS else {
                require(triggersJson.length() in 1..16) { "Неверный список команд плагина." }
                (0 until triggersJson.length()).map { index ->
                    triggersJson.getString(index).trim().also {
                        require(it.isNotBlank() && it.length <= 64) { "Неверная команда плагина." }
                    }
                }
            }
            val initialData = metadata.opt("initialData")
            require(initialData == null || initialData == JSONObject.NULL || initialData is JSONObject) {
                "Поле initialData должно быть JSON-объектом."
            }

            val array = root.getJSONArray("notes")
            require(array.length() <= MAX_NOTES) { "В пакете слишком много заметок." }
            val parsed = LinkedHashMap<String, NoteRecord>()
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                val noteId = item.getString("id").trim()
                require(noteId.matches(Regex("[A-Za-z0-9._:-]{1,96}"))) { "Неверный id заметки." }
                val text = item.getString("text").trim()
                require(text.isNotBlank() && text.length <= 10000) { "Текст заметки пустой или слишком длинный." }
                val title = item.optString("title", text.lineSequence().first()).trim()
                    .ifBlank { text.lineSequence().first() }.take(80)
                val now = System.currentTimeMillis()
                val createdAt = item.optLong("createdAt", now).coerceAtLeast(1L)
                val updatedAt = item.optLong("updatedAt", createdAt).coerceAtLeast(createdAt)
                val tag = item.optString("tag", "").trim().take(80)
                parsed[noteId] = NoteRecord(noteId, title, text, createdAt, updatedAt, tag)
            }
            return NotesPackage(
                NotesPluginMetadata(id, name, version, triggers, schema),
                parsed.values.sortedByDescending { it.updatedAt }
            )
        }

        fun fromNotes(notes: List<NoteRecord>): NotesPackage =
            NotesPackage(NotesPluginMetadata(), mergeNotesById(emptyList(), notes))
    }
}

internal fun mergeNotesById(
    existing: List<NoteRecord>,
    incoming: List<NoteRecord>
): List<NoteRecord> {
    val byId = LinkedHashMap<String, NoteRecord>()
    existing.forEach { byId[it.id] = it }
    incoming.forEach { byId[it.id] = it }
    return byId.values.sortedByDescending { it.updatedAt }
}


internal fun searchNotes(notes: List<NoteRecord>, query: String): List<NoteRecord> {
    val term = query.trim()
    if (term.isBlank()) return emptyList()
    return notes.filter {
        it.title.contains(term, ignoreCase = true) ||
            it.text.contains(term, ignoreCase = true) ||
            it.tag.contains(term, ignoreCase = true)
    }
}

internal fun exactNotesByTitleOrTag(notes: List<NoteRecord>, value: String): List<NoteRecord> {
    val term = value.trim()
    if (term.isBlank()) return emptyList()
    val exactTitles = notes.filter { it.title.equals(term, ignoreCase = true) }
    return exactTitles.ifEmpty { notes.filter { it.tag.equals(term, ignoreCase = true) } }
}
