package com.ivan.ai.plugins.notes

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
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
                NotesScreenController.close(app)
                return "Заметки закрыты."
            }
            else -> Unit
        }
        if (!prefs.isEnabled(id, true)) return "Заметки выключены. Скажите «включи заметки»."
        return try {
            when (command) {
                NotesChatIntent.Open -> {
                    Handler(Looper.getMainLooper()).post {
                        runCatching { NotesScreenController.open(app) }.onFailure {
                            Log.e("IvanAI.Notes", "NOTES_OPEN_FAILED", it)
                            Toast.makeText(app, "Не удалось открыть заметки: ${it.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                    "Заметки открываются."
                }
                is NotesChatIntent.Save -> {
                    val parsed = NotesReminderTextParser.parse(command.text)
                    val store = NotesStore(app)
                    val saved = store.save(parsed.text)
                    parsed.reminderAt?.let { store.setReminder(saved.id, it) }
                    "Заметка сохранена: ${saved.text}"
                }
                is NotesChatIntent.Search -> NotesStore(app).search(command.query)
                    .joinToString("\n") { it.text }.ifBlank { "Заметки не найдены." }
                NotesChatIntent.ListAll -> NotesStore(app).all()
                    .joinToString("\n") { it.text }.ifBlank { "Заметок пока нет." }
                else -> null
            }
        } catch (e: Exception) {
            Log.e("IvanAI.Notes", "NOTES_COMMAND_FAILED", e)
            "Ошибка заметок: ${e.message ?: e.javaClass.simpleName}"
        }
    }
}
