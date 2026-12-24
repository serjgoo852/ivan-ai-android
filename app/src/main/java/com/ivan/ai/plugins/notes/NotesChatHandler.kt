package com.ivan.ai.plugins.notes

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.security.MessageDigest
import com.ivan.ai.plugins.catalog.InstalledPluginStore
import com.ivan.ai.plugins.core.PluginPreferences
import com.ivan.ai.plugins.ui.NotesScreenController

/** Shared by submitted chat text and final speech results. Never handles ordinary prompts. */
object NotesChatHandler {
    fun handle(context: Context, text: String): String? {
        val command = NotesChatIntentParser.parse(text) ?: return null
        val app = context.applicationContext
        val id = NotesPackage.PLUGIN_ID
        if (!InstalledPluginStore(app).isInstalled(id)) return "Плагин «Заметки» не установлен."
        val prefs = PluginPreferences(app)
        when (command) {
            NotesChatIntent.Enable -> {
                prefs.setEnabled(id, true)
                return "Заметки включены."
            }
            NotesChatIntent.Disable -> {
                prefs.setEnabled(id, false)
                return "Заметки выключены."
            }
            NotesChatIntent.Close -> {
                return "Заметки закрыты."
            }
            else -> Unit
        }
        if (!prefs.isEnabled(id, true)) return "Заметки выключены. Скажите «включи заметки»."
        return try {
            when (command) {
                NotesChatIntent.Open -> "Заметки открыты в чате."
                is NotesChatIntent.Save -> {
                    val parsed = NotesReminderTextParser.parse(command.text)
                    val store = NotesStore(app)
                    val saved = store.save(parsed.text)
                    parsed.reminderAt?.let { store.setReminder(saved.id, it) }
                    "Заметка сохранена: ${saved.text}"
                }
                is NotesChatIntent.Search -> NotesStore(app).search(command.query)
                    .joinToString("\n") { it.text }.ifBlank { "Заметки не найдены." }
                is NotesChatIntent.Delete -> {
                    when (val result = NotesStore(app).delete(command.target)) {
                        is NoteDeleteResult.Deleted -> {
                            attachmentFolder(app, result.note.id).deleteRecursively()
                            "Заметка удалена: ${result.note.title}"
                        }
                        is NoteDeleteResult.Ambiguous -> "Найдено несколько заметок. Уточните название: " +
                            result.matches.take(10).joinToString("; ") { it.title }
                        NoteDeleteResult.NotFound -> "Заметка не найдена."
                    }
                }
                NotesChatIntent.ListAll -> NotesStore(app).all()
                    .joinToString("\n") { it.text }.ifBlank { "Заметок пока нет." }
                else -> null
            }
        } catch (e: Exception) {
            Log.e("IvanAI.Notes", "NOTES_COMMAND_FAILED", e)
            "Ошибка заметок: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private fun attachmentFolder(context: Context, id: String): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(id.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(File(context.filesDir, "notes_attachments"), hash)
    }
}
