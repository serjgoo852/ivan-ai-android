package com.ivan.ai.plugins.notes

import android.content.Context
import com.ivan.ai.plugins.api.PluginContract
import com.ivan.ai.plugins.api.PluginDescriptor
import com.ivan.ai.plugins.api.PluginResult
import com.ivan.ai.plugins.api.PluginToolDescriptor

class NotesPlugin : PluginContract {
    override val descriptor = PluginDescriptor(
        id = PLUGIN_ID,
        title = "Заметки",
        version = "1.0.0",
        description = "Локальный быстрый блокнот. Заметки хранятся на устройстве.",
        tools = listOf(
            PluginToolDescriptor(TOOL_SAVE, "Записать", "Сохраняет текст заметки."),
            PluginToolDescriptor(TOOL_SEARCH, "Найти", "Ищет заметки по тексту."),
            PluginToolDescriptor(TOOL_LIST, "Показать", "Показывает список заметок."),
            PluginToolDescriptor(TOOL_DELETE, "Удалить", "Удаляет заметку по id или названию.")
        ),
        enabledByDefault = true
    )

    override fun execute(context: Context?, toolId: String, input: Map<String, String>): PluginResult {
        val appContext = context?.applicationContext
            ?: return PluginResult.Failure("Контекст приложения недоступен.", "NO_CONTEXT")
        val store = NotesStore(appContext)
        return runCatching {
            val message = when (toolId) {
                TOOL_SAVE -> {
                    val note = store.save(input["text"].orEmpty())
                    "Записал заметку «${note.title}».\nID: ${note.id}"
                }
                TOOL_SEARCH -> {
                    val found = store.search(input["query"].orEmpty()).take(10)
                    if (found.isEmpty()) "Подходящих заметок не найдено."
                    else "Найдено заметок: ${found.size}\n" + found.joinToString("\n\n") {
                        "• ${it.title} [${it.id}]\n${it.text}"
                    }
                }
                TOOL_LIST -> {
                    val notes = store.all().take(10)
                    if (notes.isEmpty()) "Список заметок пуст."
                    else "Всего заметок: ${store.all().size}\n" + notes.joinToString("\n\n") {
                        "• ${it.title} [${it.id}]\n${it.text}"
                    }
                }
                TOOL_DELETE -> when (val deleted = store.delete(input["target"].orEmpty())) {
                    is NoteDeleteResult.Deleted -> "Удалил заметку «${deleted.note.title}»."
                    NoteDeleteResult.NotFound -> "Заметка не найдена. Проверь id или название."
                    is NoteDeleteResult.Ambiguous -> "Нашёл несколько заметок с таким названием. Укажи точный id:\n" +
                        deleted.matches.joinToString("\n") { "• ${it.title} — ${it.id}" }
                }
                else -> return PluginResult.Failure("Неизвестная команда заметок.", "NOT_FOUND")
            }
            PluginResult.Success(message)
        }.getOrElse {
            PluginResult.Failure(it.message ?: "Не удалось выполнить команду заметок.", "NOTES_ERROR")
        }
    }

    companion object {
        const val PLUGIN_ID = NotesPackage.PLUGIN_ID
        const val TOOL_SAVE = "save"
        const val TOOL_SEARCH = "search"
        const val TOOL_LIST = "list"
        const val TOOL_DELETE = "delete"
    }
}
