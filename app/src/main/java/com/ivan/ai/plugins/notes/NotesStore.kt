package com.ivan.ai.plugins.notes

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NotesSnapshot(val notes: List<NoteRecord> = emptyList(), val installed: Boolean = false) {
    val count: Int get() = notes.size
    val preview: String get() = notes.take(3).joinToString("\n") {
        val excerpt = it.text.lineSequence().first().take(52)
        "• ${it.title}: ${excerpt}"
    }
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
        val initial = runCatching { readNotes() }.getOrElse { error ->
            Log.e(TAG, "NOTES_STORAGE_INITIAL_READ_FAILED: path=${file.absolutePath}", error)
            emptyList()
        }
        publishSnapshot(initial)
    }

    @Synchronized
    fun markPluginUninstalled() {
        // Uninstall hides the chat card, not the user's persisted notes.
        val persisted = runCatching { readNotes() }.getOrElse { error ->
            Log.e(TAG, "NOTES_STORAGE_READ_ON_UNINSTALL_FAILED: path=${file.absolutePath}", error)
            emptyList()
        }
        NotesStateFlow.publish(persisted, installed = false)
    }

    @Synchronized
    fun all(): List<NoteRecord> {
        val notes = readNotes()
        publishSnapshot(notes)
        return notes
    }

    @Synchronized
    fun save(text: String, pinned: Boolean = false, reminderAt: Long? = null, attachments: List<NoteAttachment> = emptyList()): NoteRecord {
        val body = text.trim()
        require(body.isNotBlank()) { "Нельзя сохранить пустую заметку." }
        require(body.length <= 10000) { "Заметка слишком длинная (максимум 10 000 символов)." }
        require(reminderAt == null || reminderAt > System.currentTimeMillis()) { "Время напоминания должно быть в будущем." }
        require(attachments.size <= 32) { "Можно добавить не более 32 вложений." }
        require(attachments.map { it.id }.distinct().size == attachments.size) { "Повторяется id вложения." }
        attachments.forEach { attachment ->
            require(attachment.fileName.matches(Regex("[A-Za-z0-9._-]{1,160}")) && !attachment.fileName.contains("..")) {
                "Недопустимое имя файла вложения."
            }
        }
        val current = readNotes()
        require(current.size < NotesPackage.MAX_NOTES) { "Достигнут лимит в 2 000 заметок." }
        val now = System.currentTimeMillis()
        val note = NoteRecord(
            id = UUID.randomUUID().toString(),
            title = body.lineSequence().first().trim().take(80).ifBlank { "Заметка" },
            text = body,
            createdAt = now,
            updatedAt = now,
            pinned = pinned,
            reminderAt = reminderAt,
            attachments = attachments.toList()
        )
        persist(mergeNotesById(current, listOf(note)))
        return note
    }

    @Synchronized
    fun loadForUi(): List<NoteRecord> = readNotes().also {
        Log.i(
            TAG,
            "NOTES_UI_LOAD: path=${file.absolutePath}; exists=${file.isFile}; bytes=${file.length()}; " +
                "backupExists=${File(file.path + ".bak").isFile}; count=${it.size}; installed=${installedMarker.isFile}"
        )
        publishSnapshot(it)
    }

    /** Persist the attachment removal first, then delete its private file. A crash can leave an orphan,
     * but can never restore a removed attachment from stale JSON. */
    @Synchronized
    fun removeAttachment(noteId: String, attachmentId: String): NoteRecord {
        val current = readNotes()
        val note = current.firstOrNull { it.id == noteId } ?: error("Заметка не найдена.")
        val (detached, attachment) = detachNoteAttachment(note, attachmentId)
        val updated = detached.copy(updatedAt = System.currentTimeMillis())
        persist(current.map { if (it.id == noteId) updated else it })
        val attachmentDir = File(appContext.filesDir, "notes_attachments").canonicalFile
        val target = File(attachmentDir, attachment.fileName).canonicalFile
        require(target.parentFile == attachmentDir) { "Недопустимый путь вложения." }
        if (target.exists() && !target.delete()) {
            throw IllegalStateException("Вложение удалено из заметки, но файл не удалось удалить: " + attachment.displayName)
        }
        // Re-read the committed JSON after the filesystem operation. The editor and
        // chat snapshot must never reuse a pre-delete attachment list.
        val persisted = readNotes().firstOrNull { it.id == noteId }
            ?: error("Заметка исчезла после удаления вложения.")
        publishSnapshot(readNotes())
        return persisted
    }

    @Synchronized
    fun addAttachment(noteId: String, attachment: NoteAttachment): NoteRecord {
        require(attachment.fileName.matches(Regex("[A-Za-z0-9._-]{1,160}")) && !attachment.fileName.contains("..")) {
            "Недопустимое имя файла вложения."
        }
        val current = readNotes()
        val note = current.firstOrNull { it.id == noteId } ?: error("Заметка не найдена.")
        require(note.attachments.size < 32) { "Можно добавить не более 32 вложений." }
        require(note.attachments.none { it.id == attachment.id || it.fileName == attachment.fileName }) { "Это вложение уже добавлено." }
        val updated = note.copy(attachments = note.attachments + attachment, updatedAt = System.currentTimeMillis())
        persist(current.map { if (it.id == noteId) updated else it })
        return updated
    }

    @Synchronized
    fun update(id: String, text: String, pinned: Boolean): NoteRecord {
        val current = readNotes()
        val old = current.firstOrNull { it.id == id } ?: error("Заметка не найдена.")
        return update(id, text, pinned, old.reminderAt)
    }

    @Synchronized
    fun update(id: String, text: String, pinned: Boolean, reminderAt: Long?): NoteRecord {
        val body = text.trim()
        require(body.isNotBlank() && body.length <= 10000) { "Текст должен содержать от 1 до 10 000 символов." }
        val current = readNotes()
        val old = current.firstOrNull { it.id == id } ?: error("Заметка не найдена.")
        require(reminderAt == null || reminderAt > System.currentTimeMillis() || reminderAt == old.reminderAt) {
            "Новое время напоминания должно быть в будущем."
        }
        val updated = old.copy(text = body, title = body.lineSequence().first().trim().take(80).ifBlank { "Заметка" },
            pinned = pinned, reminderAt = reminderAt, updatedAt = System.currentTimeMillis())
        persist(mergeNotesById(current, listOf(updated)))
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
        return NoteDeleteResult.Deleted(deleted)
    }

    @Synchronized
    fun importPackage(pack: NotesPackage): Int {
        require(pack.plugin.id == NotesPackage.PLUGIN_ID) { "Неверный id пакета заметок." }
        val merged = mergeNotesById(readNotes(), pack.notes)
        require(merged.size <= NotesPackage.MAX_NOTES) { "После импорта будет больше 2 000 заметок." }
        persist(merged)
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
        // Keep the data snapshot independent of plugin installation state. Consumers
        // must use installed=false to hide the chat card; never erase the saved records.
        NotesStateFlow.publish(notes, installed)
        Log.i(TAG, "NOTES_SNAPSHOT_PUBLISHED: count=${notes.size}; installed=$installed")
    }

    private fun readNotes(): List<NoteRecord> {
        val backup = File(file.path + ".bak")
        if (!file.isFile && !backup.isFile) {
            Log.w(TAG, "NOTES_STORAGE_FILE_MISSING: path=${file.absolutePath}; backupExists=false")
            return emptyList()
        }
        return try {
            val json = android.util.AtomicFile(file).openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
            val notes = NotesJsonCodec.decode(json)
            Log.i(
                TAG,
                "NOTES_STORAGE_READ: path=${file.absolutePath}; exists=${file.isFile}; bytes=${file.length()}; " +
                    "backupExists=${backup.isFile}; jsonChars=${json.length}; count=${notes.size}"
            )
            notes
        } catch (error: Exception) {
            Log.e(
                TAG,
                "NOTES_STORAGE_READ_FAILED: path=${file.absolutePath}; exists=${file.isFile}; " +
                    "bytes=${file.length()}; backupExists=${backup.isFile}",
                error
            )
            throw IllegalStateException("Файл заметок повреждён или не читается. Запись заблокирована; сохраните копию файла.", error)
        }
    }

    private companion object {
        const val TAG = "IvanAI.NotesStore"
    }

    private fun persist(notes: List<NoteRecord>) {
        val previous = runCatching { readNotes() }.getOrDefault(emptyList())
        val atomic = android.util.AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(NotesJsonCodec.encode(notes).toByteArray(Charsets.UTF_8))
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            throw e
        }
        val oldById = previous.associateBy { it.id }
        val newById = notes.associateBy { it.id }
        previous.filter { old ->
            old.reminderAt != null && newById[old.id]?.reminderAt != old.reminderAt
        }.forEach { NotesReminderScheduler.cancel(appContext, it.id) }
        notes.filter { current ->
            current.reminderAt != null && oldById[current.id]?.reminderAt != current.reminderAt
        }.forEach { NotesReminderScheduler.schedule(appContext, it) }
        publishSnapshot(notes)
    }
}
