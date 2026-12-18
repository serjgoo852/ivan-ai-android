package com.ivan.ai.ui

/** Question-aware attachment context; relevant passages stay near the question when input is bounded. */
internal object AttachmentPromptContext {
    const val MAX_ATTACHMENT_CONTEXT_CHARS = 12_000
    private val dateQuestionPattern = Regex("""(?iu)(?:дат\p{L}*|когда|числ\p{L}*|год\p{L}*)""")
    private val dateValuePattern = Regex(
        """(?iu)(?:\b\d{1,2}[./-]\d{1,2}[./-]\d{2,4}\b|\b\d{4}[-/]\d{1,2}[-/]\d{1,2}\b|\b\d{1,2}\s+(?:января|февраля|марта|апреля|мая|июня|июля|августа|сентября|октября|ноября|декабря|january|february|march|april|may|june|july|august|september|october|november|december)\b|\b(?:января|февраля|марта|апреля|мая|июня|июля|августа|сентября|октября|ноября|декабря)\s+\d{4}\b|\b(?:january|february|march|april|may|june|july|august|september|october|november|december)\s+\d{1,2},?\s+\d{4}\b|\b(?:19|20)\d{2}\s*(?:г\.?|год(?:а|у)?)?\b)"""
    )
    private val stopWords = setOf(
        "что", "это", "как", "где", "когда", "кто", "для", "или", "при", "над", "под",
        "the", "and", "for", "with", "from", "what", "which", "where", "when", "who",
        "документ", "файл", "текст", "скажи", "ответь", "расскажи", "объясни"
    )

    fun text(displayName: String, content: String): String =
        "Текст документа «${safeName(displayName)}»:\n${content.trim()}"

    fun scannedPdf(displayName: String, pageCount: Int): String =
        "PDF-документ «${safeName(displayName)}» содержит $pageCount стр. Читаемый текстовый слой не обнаружен; " +
            "Для визуального чтения передаётся первая страница с пустым или повреждённым текстовым слоем либо страница, номер которой указан в вопросе. " +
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
        val lower = passage.lowercase()
        val lexicalScore = terms.sumOf { term ->
            Regex(Regex.escape(term)).findAll(lower).count() * minOf(term.length, 8)
        }
        // A date question must retain date-bearing passages even when the PDF omits
        // labels such as "Дата" next to the printed value.
        val dateScore = if (
            dateQuestionPattern.containsMatchIn(question) && dateValuePattern.containsMatchIn(passage)
        ) 10_000 else 0
        return lexicalScore + dateScore
    }

    private fun safeName(value: String): String = value
        .replace(Regex("[\\r\\n\\t]"), " ")
        .filterNot(Char::isISOControl)
        .trim()
        .take(120)
        .ifBlank { "без имени" }
}
