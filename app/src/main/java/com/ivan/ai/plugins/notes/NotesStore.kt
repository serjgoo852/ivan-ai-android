package com.ivan.ai.plugins.notes

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NotesSnapshot(val notes: List<NoteRecord> = emptyList(), val installed: Boolean = false) {
    val count: Int get() = notes.size
    val preview: String get() = notes.take(3).joinToString("\n") { "• ${it.title}" }
}

object NotesStateFlow {
    private val mutableState = MutableStateFlow(NotesSnapshot())
    val state: StateFlow<NotesSnapshot> = mutableState.asStateFlow()

    internal fun publish(notes: List<NoteRecord>, installed: Boolean) {
        mutableState.value = NotesSnapshot(notes.toList(), installed)
    }
}

sealed class NoteDeleteResult {
    data class Deleted(val note: NoteRecord) : NoteDeleteResult()
    object NotFound : NoteDeleteResult()
    data class Ambiguous(val matches: List<NoteRecord>) : NoteDeleteResult()
}

/** App-private persistent note storage. Imported packages are merged by stable note id. */
class NotesStore(context: Context) {
    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "ivan_notes.json")
    private val installedMarker = File(appContext.filesDir, "ivan_plugins/" + NotesPackage.PLUGIN_ID + ".json")

    init {
        publishSnapshot(readNotes())
    }

    fun markPluginUninstalled() {
        NotesStateFlow.publish(emptyList(), installed = false)
    }

    @Synchronized
    fun all(): List<NoteRecord> {
        val notes = readNotes()
        publishSnapshot(notes)
        return notes
    }

    @Synchronized
    fun save(text: String): NoteRecord {
        val body = text.trim()
        require(body.isNotBlank()) { "Нельзя сохранить пустую заметку." }
        require(body.length <= 10000) { "Заметка слишком длинная (максимум 10 000 символов)." }
        val current = readNotes()
        require(current.size < NotesPackage.MAX_NOTES) { "Достигнут лимит в 2 000 заметок." }
        val now = System.currentTimeMillis()
        val note = NoteRecord(
            id = UUID.randomUUID().toString(),
            title = body.lineSequence().first().trim().take(80).ifBlank { "Заметка" },
            text = body,
            createdAt = now,
            updatedAt = now
        )
        persist(mergeNotesById(current, listOf(note)))
        return note
    }

    @Synchronized
    fun updateText(id: String, text: String): NoteRecord {
        val body = text.trim()
        require(body.isNotBlank() && body.length <= 10000) { "Введите текст заметки (до 10 000 символов)." }
        val current = readNotes()
        val old = current.firstOrNull { it.id == id } ?: error("Заметка не найдена")
        val updated = old.copy(title = body.lineSequence().first().trim().take(80).ifBlank { "Заметка" },
            text = body, updatedAt = System.currentTimeMillis())
        persist(current.map { if (it.id == id) updated else it })
        return updated
    }

    @Synchronized
    fun setReminder(id: String, at: Long?): NoteRecord {
        require(at == null || at > System.currentTimeMillis()) { "Время должно быть в будущем" }
        val current = readNotes()
        val old = current.firstOrNull { it.id == id } ?: error("Заметка не найдена")
        val updated = old.copy(reminderAt = at, updatedAt = System.currentTimeMillis())
        persist(current.map { if (it.id == id) updated else it })
        if (at == null) NotesReminderScheduler.cancel(appContext, id)
        else NotesReminderScheduler.schedule(appContext, updated)
        return updated
    }

    @Synchronized
    fun search(query: String): List<NoteRecord> {
        return searchNotes(all(), query)
    }

    /** Exact title/tag lookup used before the general LLM route. */
    @Synchronized
    fun findExactTitleOrTag(value: String): List<NoteRecord> {
        return exactNotesByTitleOrTag(all(), value)
    }

    @Synchronized
    fun delete(target: String): NoteDeleteResult {
        val value = target.trim()
        if (value.isBlank()) return NoteDeleteResult.NotFound
        val current = readNotes()
        val exactId = current.firstOrNull { it.id.equals(value, ignoreCase = true) }
        val candidates = if (exactId != null) listOf(exactId) else {
            val exactTitle = current.filter { it.title.equals(value, ignoreCase = true) }
            if (exactTitle.isNotEmpty()) exactTitle
            else current.filter { it.title.contains(value, ignoreCase = true) }
        }
        if (candidates.isEmpty()) return NoteDeleteResult.NotFound
        if (candidates.size > 1) return NoteDeleteResult.Ambiguous(candidates)
        val deleted = candidates.single()
        persist(current.filterNot { it.id == deleted.id })
        NotesReminderScheduler.cancel(appContext, deleted.id)
        return NoteDeleteResult.Deleted(deleted)
    }

    @Synchronized
    fun importPackage(pack: NotesPackage): Int {
        require(pack.plugin.id == NotesPackage.PLUGIN_ID) { "Неверный id пакета заметок." }
        val existing = readNotes()
        val merged = mergeNotesById(existing, pack.notes)
        require(merged.size <= NotesPackage.MAX_NOTES) { "После импорта будет больше 2 000 заметок." }
        persist(merged)

        // Imported reminders must be scheduled too; otherwise they remain visible in JSON
        // but never fire on this device. Only touch alarms whose reminder value changed.
        val previousById = existing.associateBy { it.id }
        merged.forEach { note ->
            if (previousById[note.id]?.reminderAt != note.reminderAt) {
                if (note.reminderAt != null && note.reminderAt > System.currentTimeMillis()) {
                    NotesReminderScheduler.schedule(appContext, note)
                } else {
                    NotesReminderScheduler.cancel(appContext, note.id)
                }
            }
        }
        return pack.notes.size
    }

    @Synchronized
    fun exportPackage(): String {
        val installedMetadata = if (installedMarker.isFile) {
            runCatching { NotesPackage.parse(installedMarker.readText(Charsets.UTF_8)).plugin }.getOrNull()
        } else null
        return NotesPackage(
            installedMetadata ?: NotesPluginMetadata(),
            readNotes()
        ).toJson()
    }

    private fun publishSnapshot(notes: List<NoteRecord>) {
        val installed = installedMarker.isFile
        NotesStateFlow.publish(if (installed) notes else emptyList(), installed)
    }

    private fun readNotes(): List<NoteRecord> {
        if (!file.isFile) return emptyList()
        return runCatching {
            val array = JSONArray(file.readText(Charsets.UTF_8))
            val parsed = LinkedHashMap<String, NoteRecord>()
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                val id = item.getString("id")
                val text = item.getString("text")
                val title = item.optString("title", text.lineSequence().first())
                val createdAt = item.optLong("createdAt", 1L).coerceAtLeast(1L)
                val updatedAt = item.optLong("updatedAt", createdAt).coerceAtLeast(createdAt)
                val tag = item.optString("tag", "").trim().take(80)
                if (id.isNotBlank() && text.isNotBlank()) {
                    parsed[id] = NoteRecord(id, title, text, createdAt, updatedAt, tag, item.optLong("reminderAt", 0L).takeIf { it > 0 })
                }
            }
            parsed.values.sortedByDescending { it.updatedAt }
        }.getOrDefault(emptyList())
    }

    private fun persist(notes: List<NoteRecord>) {
        val array = JSONArray()
        notes.forEach { note ->
            array.put(
                JSONObject()
                    .put("id", note.id)
                    .put("title", note.title)
                    .put("text", note.text)
                    .put("createdAt", note.createdAt)
                    .put("updatedAt", note.updatedAt)
                    .put("tag", note.tag)
                    .put("reminderAt", note.reminderAt ?: JSONObject.NULL)
            )
        }
        val temporary = File(file.parentFile, "${file.name}.tmp")
        temporary.writeText(array.toString(), Charsets.UTF_8)
        if (!temporary.renameTo(file)) {
            file.writeText(temporary.readText(Charsets.UTF_8), Charsets.UTF_8)
            temporary.delete()
        }
        publishSnapshot(notes)
    }
}
