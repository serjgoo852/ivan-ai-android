package com.ivan.ai.plugins.notes

import org.json.JSONArray
import org.json.JSONObject

/** Pure JSON codec for the app-private ivan_notes.json file; kept JVM-testable. */
object NotesJsonCodec {
    fun encode(notes: List<NoteRecord>): String {
        val array = JSONArray()
        notes.forEach { note ->
            array.put(JSONObject()
                .put("id", note.id)
                .put("title", note.title)
                .put("text", note.text)
                .put("createdAt", note.createdAt)
                .put("updatedAt", note.updatedAt)
                .put("tag", note.tag)
                .put("pinned", note.pinned)
                .put("reminderAt", note.reminderAt ?: JSONObject.NULL))
        }
        return array.toString()
    }

    fun decode(json: String): List<NoteRecord> {
        val array = JSONArray(json)
        val parsed = LinkedHashMap<String, NoteRecord>()
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val id = item.getString("id")
            val text = item.getString("text")
            val title = item.optString("title", text.lineSequence().first())
            val createdAt = item.optLong("createdAt", 1L).coerceAtLeast(1L)
            val updatedAt = item.optLong("updatedAt", createdAt).coerceAtLeast(createdAt)
            val tag = item.optString("tag", "").trim().take(80)
            require(id.isNotBlank() && text.isNotBlank() && !parsed.containsKey(id)) { "Некорректная запись заметки." }
            parsed[id] = NoteRecord(id, title, text, createdAt, updatedAt, tag,
                item.optBoolean("pinned", false),
                if (item.isNull("reminderAt")) null else item.optLong("reminderAt", 0L).takeIf { it > 0L })
        }
        return parsed.values.sortedWith(compareByDescending<NoteRecord> { it.pinned }.thenByDescending { it.updatedAt })
    }
}
