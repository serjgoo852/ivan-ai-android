package com.ivan.ai.plugins.notes

import org.json.JSONArray
import org.json.JSONObject

/** Pure JSON codec for the app-private ivan_notes.json file; kept JVM-testable. */
object NotesJsonCodec {
    fun encode(notes: List<NoteRecord>): String {
        val array = JSONArray()
        notes.forEach { note ->
            val attachments = JSONArray()
            note.attachments.forEach { attachment ->
                attachments.put(JSONObject()
                    .put("id", attachment.id)
                    .put("name", attachment.name)
                    .put("mimeType", attachment.mimeType)
                    .put("size", attachment.size)
                    .put("relativePath", attachment.relativePath)
                    .put("addedAt", attachment.addedAt))
            }
            array.put(JSONObject()
                .put("id", note.id)
                .put("title", note.title)
                .put("text", note.text)
                .put("createdAt", note.createdAt)
                .put("updatedAt", note.updatedAt)
                .put("tag", note.tag)
                .put("pinned", note.pinned)
                .put("reminderAt", note.reminderAt ?: JSONObject.NULL)
                .put("attachments", attachments))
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
            val attachmentsJson = item.optJSONArray("attachments")
            val attachments = if (attachmentsJson == null) emptyList() else {
                require(attachmentsJson.length() <= 20) { "Слишком много вложений в заметке." }
                (0 until attachmentsJson.length()).map { attachmentIndex ->
                    val attachment = attachmentsJson.getJSONObject(attachmentIndex)
                    val attachmentId = attachment.getString("id").trim()
                    val name = attachment.getString("name").trim().take(240)
                    val mimeType = attachment.getString("mimeType").trim().take(120)
                    val size = attachment.optLong("size", -1L)
                    val relativePath = attachment.getString("relativePath").trim()
                    val addedAt = attachment.optLong("addedAt", 1L).coerceAtLeast(1L)
                    require(attachmentId.matches(Regex("[A-Za-z0-9-]{1,64}")) &&
                        name.isNotBlank() && mimeType.isNotBlank() && size >= 0L &&
                        relativePath.matches(Regex("notes_attachments/[A-Za-z0-9-]{1,64}\\.[A-Za-z0-9]{1,10}"))) {
                        "Некорректное вложение заметки."
                    }
                    NoteAttachment(attachmentId, name, mimeType, size, relativePath, addedAt)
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
