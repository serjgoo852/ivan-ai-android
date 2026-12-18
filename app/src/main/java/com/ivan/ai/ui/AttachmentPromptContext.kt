package com.ivan.ai.ui

/**
 * Builds explicit, bounded text context for files selected before the user's
 * next question. Image pixels are never represented as if Gemma had seen them.
 */
internal object AttachmentPromptContext {
    const val MAX_ATTACHMENT_CONTEXT_CHARS = 1_800

    fun text(displayName: String, content: String): String {
        val safeName = safeName(displayName)
        return "Текстовый файл «$safeName». Содержимое файла:\n${content.trim()}"
    }

    fun image(displayName: String): String {
        val safeName = safeName(displayName)
        return "Пользователь прикрепил изображение «$safeName». Изображение передаётся модели вместе с текстом запроса. " +
            "Используй визуальное содержимое изображения для ответа; не делай выводов о деталях, которых на нём не видно."
    }

    fun combine(question: String, attachments: List<String>): String {
        if (attachments.isEmpty()) return question
        val context = attachments.joinToString("\n\n")
            .take(MAX_ATTACHMENT_CONTEXT_CHARS)
        return "$question\n\n[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\n$context"
    }

    private fun safeName(value: String): String = value
        .replace(Regex("[\\r\\n\\t]"), " ")
        .filterNot(Char::isISOControl)
        .trim()
        .take(120)
        .ifBlank { "без имени" }
}
