package com.ivan.ai.plugins.notes

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NotesSnapshot(val notes: List<NoteRecord> = emptyList(), val installed: Boolean = false) {
    val count: Int get() = notes.size
    val preview: String get() = notes.take(3).joinToString("\n") {
        val excerpt = it.text.lineSequence().first().take(52)
        "• ${it.title}: ${excerpt}" + if (it.attachments.isNotEmpty()) "  📎 ${it.attachments.size}" else ""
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
    private val attachmentsDirectory = File(appContext.filesDir, ATTACHMENTS_DIRECTORY)
    private val installedMarker = File(appContext.filesDir, "ivan_plugins/" + NotesPackage.PLUGIN_ID + ".json")

    init {
        publishSnapshot(runCatching { readNotes() }.getOrDefault(emptyList()))
    }

    fun markPluginUninstalled() {
        NotesStateFlow.publish(emptyList(), installed = false)
    }

    @Synchronized
    fun all(): List<NoteRecord> {
        val notes = runCatching { readNotes() }.getOrDefault(emptyList())
        publishSnapshot(notes)
        return notes
    }

    @Synchronized
    fun save(
        text: String,
        pinned: Boolean = false,
        reminderAt: Long? = null,
        attachments: List<NoteAttachment> = emptyList()
    ): NoteRecord {
        val body = text.trim()
        require(body.isNotBlank()) { "Нельзя сохранить пустую заметку." }
        require(body.length <= 10000) { "Заметка слишком длинная (максимум 10 000 символов)." }
        require(reminderAt == null || reminderAt > System.currentTimeMillis()) { "Время напоминания должно быть в будущем." }
        require(attachments.size <= MAX_ATTACHMENTS_PER_NOTE) { "В заметке может быть не более 20 вложений." }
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
    fun loadForUi(): List<NoteRecord> = readNotes()

    @Synchronized
    fun update(id: String, text: String, pinned: Boolean): NoteRecord {
        val current = readNotes()
        val old = current.firstOrNull { it.id == id } ?: error("Заметка не найдена.")
        return update(id, text, pinned, old.reminderAt, old.attachments)
    }

    @Synchronized
    fun update(id: String, text: String, pinned: Boolean, reminderAt: Long?): NoteRecord {
        val current = readNotes()
        val old = current.firstOrNull { it.id == id } ?: error("Заметка не найдена.")
        return update(id, text, pinned, reminderAt, old.attachments)
    }

    @Synchronized
    fun update(
        id: String,
        text: String,
        pinned: Boolean,
        reminderAt: Long?,
        attachments: List<NoteAttachment>
    ): NoteRecord {
        val body = text.trim()
        require(body.isNotBlank() && body.length <= 10000) { "Текст должен содержать от 1 до 10 000 символов." }
        require(attachments.size <= MAX_ATTACHMENTS_PER_NOTE) { "В заметке может быть не более 20 вложений." }
        val current = readNotes()
        val old = current.firstOrNull { it.id == id } ?: error("Заметка не найдена.")
        require(reminderAt == null || reminderAt > System.currentTimeMillis() || reminderAt == old.reminderAt) {
            "Новое время напоминания должно быть в будущем."
        }
        val updated = old.copy(
            text = body,
            title = body.lineSequence().first().trim().take(80).ifBlank { "Заметка" },
            pinned = pinned,
            reminderAt = reminderAt,
            updatedAt = System.currentTimeMillis(),
            attachments = attachments.toList()
        )
        persist(mergeNotesById(current, listOf(updated)))
        return updated
    }

    @Synchronized
    fun clearReminder(id: String): Boolean {
        val note = readNotes().firstOrNull { it.id == id } ?: return false
        if (note.reminderAt == null) return false
        update(note.id, note.text, note.pinned, null, note.attachments)
        return true
    }

    /** Copies a SAF-selected file into filesDir/notes_attachments and returns local metadata. */
    @Synchronized
    fun copyAttachment(uri: Uri): NoteAttachment {
        require(uri.scheme.equals("content", ignoreCase = true)) { "Неподдерживаемый источник вложения." }
        val resolver = appContext.contentResolver
        val displayName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull().orEmpty().ifBlank { "attachment" }
        val mimeType = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
        val extension = displayName.substringAfterLast('.', "").lowercase()
            .filter { it.isLetterOrDigit() }.take(10)
            .ifBlank { extensionForMime(mimeType) }
        val id = UUID.randomUUID().toString()
        val safeExtension = extension.ifBlank { "bin" }
        val destination = File(attachmentsDirectory, "$id.$safeExtension")
        attachmentsDirectory.mkdirs()
        var copied = 0L
        try {
            val input = resolver.openInputStream(uri) ?: error("Не удалось открыть выбранный файл.")
            input.use { source ->
                destination.outputStream().buffered().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        copied += count
                        require(copied <= MAX_ATTACHMENT_BYTES) { "Вложение превышает лимит 25 МБ." }
                        output.write(buffer, 0, count)
                    }
                }
            }
            require(copied > 0L) { "Выбранный файл пуст." }
            return NoteAttachment(
                id = id,
                name = displayName.take(240),
                mimeType = mimeType.take(120),
                size = copied,
                relativePath = "$ATTACHMENTS_DIRECTORY/$id.$safeExtension",
                addedAt = System.currentTimeMillis()
            )
        } catch (error: Throwable) {
            destination.delete()
            throw error
        }
    }

    @Synchronized
    fun deleteAttachmentFile(attachment: NoteAttachment) {
        resolveAttachmentFile(attachment.relativePath).delete()
    }

    fun attachmentFile(attachment: NoteAttachment): File? {
        val candidate = resolveAttachmentFile(attachment.relativePath)
        return candidate.takeIf { it.isFile }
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
        NotesStateFlow.publish(if (installed) notes else emptyList(), installed)
    }

    private fun readNotes(): List<NoteRecord> {
        if (!file.isFile && !File(file.path + ".bak").isFile) return emptyList()
        return runCatching {
            NotesJsonCodec.decode(android.util.AtomicFile(file).openRead().bufferedReader(Charsets.UTF_8).use { it.readText() })
        }.getOrElse { throw IllegalStateException("Файл заметок повреждён. Запись заблокирована; сохраните копию файла.", it) }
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
        val retainedAttachmentIds = notes.flatMap { it.attachments }.map { it.id }.toSet()
        previous.flatMap { it.attachments }.filterNot { it.id in retainedAttachmentIds }.forEach { deleteAttachmentFile(it) }
        publishSnapshot(notes)
    }

    private fun resolveAttachmentFile(relativePath: String): File {
        require(relativePath.startsWith("$ATTACHMENTS_DIRECTORY/") && !relativePath.contains("..")) {
            "Недопустимый путь вложения."
        }
        val name = relativePath.substringAfter('/')
        require(name.matches(Regex("[A-Za-z0-9-]{1,64}\\.[A-Za-z0-9]{1,10}"))) {
            "Недопустимое имя файла вложения."
        }
        return File(attachmentsDirectory, name)
    }

    private fun extensionForMime(mimeType: String): String = when (mimeType.lowercase()) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "application/pdf" -> "pdf"
        "text/plain" -> "txt"
        else -> "bin"
    }

    companion object {
        const val ATTACHMENTS_DIRECTORY = "notes_attachments"
        const val MAX_ATTACHMENTS_PER_NOTE = 20
        const val MAX_ATTACHMENT_BYTES = 25L * 1024L * 1024L
    }
}
