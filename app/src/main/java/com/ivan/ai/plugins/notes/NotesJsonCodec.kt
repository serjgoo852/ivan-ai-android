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
                .put("reminderAt", note.reminderAt ?: JSONObject.NULL)
                .put("attachments", JSONArray().apply {
                    note.attachments.forEach { attachment ->
                        put(JSONObject()
                            .put("id", attachment.id)
                            .put("fileName", attachment.fileName)
                            .put("displayName", attachment.displayName)
                            .put("mimeType", attachment.mimeType)
                            .put("sizeBytes", attachment.sizeBytes))
                    }
                }))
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
            val attachmentArray = item.optJSONArray("attachments")
            val attachments = if (attachmentArray == null) emptyList() else {
                require(attachmentArray.length() <= 32) { "Слишком много вложений в заметке." }
                (0 until attachmentArray.length()).map { attachmentIndex ->
                    val attachment = attachmentArray.getJSONObject(attachmentIndex)
                    val fileName = attachment.getString("fileName").trim()
                    require(fileName.matches(Regex("[A-Za-z0-9._-]{1,160}")) && !fileName.contains("..")) { "Некорректное имя файла вложения." }
                    NoteAttachment(
                        attachment.getString("id"), fileName,
                        attachment.optString("displayName", fileName).trim().take(180),
                        attachment.optString("mimeType", "application/octet-stream").trim().take(120),
                        attachment.optLong("sizeBytes", 0L).coerceAtLeast(0L)
                    )
                }
            }
            parsed[id] = NoteRecord(id, title, text, createdAt, updatedAt, tag,
                item.optBoolean("pinned", false),
                if (item.isNull("reminderAt")) null else item.optLong("reminderAt", 0L).takeIf { it > 0L },
                attachments)
        }
        return parsed.values.sortedWith(compareByDescending<NoteRecord> { it.pinned }.thenByDescending { it.updatedAt })
    }
}
