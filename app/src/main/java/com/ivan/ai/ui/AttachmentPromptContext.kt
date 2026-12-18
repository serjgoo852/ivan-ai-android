package com.ivan.ai.ui

/** Question-aware attachment context; relevant passages stay near the question when input is bounded. */
internal object AttachmentPromptContext {
    const val MAX_ATTACHMENT_CONTEXT_CHARS = 12_000
    private val stopWords = setOf(
        "что", "это", "как", "где", "когда", "кто", "для", "или", "при", "над", "под",
        "the", "and", "for", "with", "from", "what", "which", "where", "when", "who",
        "документ", "файл", "текст", "скажи", "ответь", "расскажи", "объясни"
    )

    fun text(displayName: String, content: String): String =
        "Текст документа «${safeName(displayName)}»:\n${content.trim()}"

    fun scannedPdf(displayName: String, pageCount: Int): String =
        "PDF-документ «${safeName(displayName)}» содержит $pageCount стр. Текстового слоя не обнаружено; " +
            "Для визуального чтения передаётся первая страница или страница, номер которой указан в вопросе. " +
            "Не утверждай, что остальные страницы просмотрены."

    fun image(displayName: String): String =
        "Пользователь прикрепил изображение «${safeName(displayName)}». Пиксели изображения передаются модели " +
            "вместе с вопросом. Анализируй только то, что действительно видно; не додумывай неразборчивые детали."

    fun combine(question: String, attachments: List<String>): String {
        if (attachments.isEmpty()) return question
        val selected = selectRelevantPassages(question, attachments)
        val actualQuestion = question.trim().ifBlank {
            "Проанализируй прикреплённые файлы и кратко опиши их содержание."
        }
        return "[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\n$selected\n\n[ВОПРОС ПОЛЬЗОВАТЕЛЯ]\n$actualQuestion"
    }

    internal fun selectRelevantPassages(question: String, attachments: List<String>): String {
        val passages = attachments.flatMapIndexed { fileIndex, attachment ->
            splitIntoPassages(attachment).mapIndexed { passageIndex, text ->
                Passage(fileIndex, passageIndex, text, relevance(question, text))
            }
        }
        if (passages.isEmpty()) return attachments.joinToString("\n\n").takeLast(MAX_ATTACHMENT_CONTEXT_CHARS)
        val ranked = passages.sortedWith(
            compareByDescending<Passage> { it.score }.thenBy { it.fileIndex }.thenBy { it.passageIndex }
        )
        val selected = mutableListOf<Passage>()
        var used = 0
        for (passage in ranked) {
            val addition = passage.text.trim()
            if (addition.isBlank()) continue
            val cost = addition.length + if (selected.isEmpty()) 0 else 2
            if (used + cost > MAX_ATTACHMENT_CONTEXT_CHARS) continue
            selected += passage
            used += cost
        }
        return selected.sortedWith(
            compareBy<Passage> { it.score }.thenBy { it.fileIndex }.thenBy { it.passageIndex }
        ).joinToString("\n\n") { it.text.trim() }.ifBlank {
            attachments.joinToString("\n\n").takeLast(MAX_ATTACHMENT_CONTEXT_CHARS)
        }
    }

    private data class Passage(val fileIndex: Int, val passageIndex: Int, val text: String, val score: Int)

    private fun splitIntoPassages(value: String): List<String> =
        value.split(Regex("\\n{2,}"))
            .flatMap { block -> if (block.length <= 900) listOf(block) else block.chunked(750) }
            .filter { it.isNotBlank() }

    private fun relevance(question: String, passage: String): Int {
        val terms = Regex("[\\p{L}\\p{N}]{3,}")
            .findAll(question.lowercase())
            .map { it.value }
            .filter { it !in stopWords }
            .toSet()
        if (terms.isEmpty()) return 0
        val lower = passage.lowercase()
        return terms.sumOf { term -> Regex(Regex.escape(term)).findAll(lower).count() * minOf(term.length, 8) }
    }

    private fun safeName(value: String): String = value
        .replace(Regex("[\\r\\n\\t]"), " ")
        .filterNot(Char::isISOControl)
        .trim()
        .take(120)
        .ifBlank { "без имени" }
}
