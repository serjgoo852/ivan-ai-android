package com.ivan.ai.ui

import com.ivan.ai.llm.LocalMemoryStore

/**
 * Conservative topic router for a retained attachment.
 *
 * It detaches a file only when the new message contains a strong independent-topic
 * signal. Ambiguous short follow-ups stay attached to the document so questions
 * such as "а что насчёт второго пункта?" continue to work.
 */
internal object AttachmentTopicRouter {
    private val explicitMemoryCommand = Regex(
        """(?iu)\b(?:запомни|сохрани|запиши|не\s+забудь|помни|remember|save\s+this|memorize)\b"""
    )
    private val memoryFactQuestion = Regex(
        """(?iu)\b(?:как\s+зовут|имя\s+(?:моей|моего)|кличка\s+(?:моей|моего)|как\s+зовётся|сколько\s+лет|какой\s+возраст)\b.{0,50}\b(?:собак[\p{L}\p{N}_]*|питом[\p{L}\p{N}_]*|кошк[\p{L}\p{N}_]*|кот[\p{L}\p{N}_]*|dog|pet|cat)\b"""
    )
    private val attachmentReference = Regex(
        """(?iu)\b(?:в\s+(?:этом\s+)?(?:файл[\p{L}\p{N}_]*|документ[\p{L}\p{N}_]*|пдф|pdf)|по\s+(?:этому\s+)?(?:файл[\p{L}\p{N}_]*|документ[\p{L}\p{N}_]*)|на\s+(?:этом\s+)?(?:фото|картинк[\p{L}\p{N}_]*|изображени[\p{L}\p{N}_]*)|(?:пункт[\p{L}\p{N}_]*|раздел[\p{L}\p{N}_]*|страниц[\p{L}\p{N}_]*|абзац[\p{L}\p{N}_]*|строк[\p{L}\p{N}_]*|таблиц[\p{L}\p{N}_]*)|(?:последн[\p{L}\p{N}_]*|предыдущ[\p{L}\p{N}_]*|перв[\p{L}\p{N}_]*|втор[\p{L}\p{N}_]*)\s+(?:пункт[\p{L}\p{N}_]*|раздел[\p{L}\p{N}_]*|страниц[\p{L}\p{N}_]*|абзац[\p{L}\p{N}_]*)|что\s+(?:там|в\s+нём|в\s+ней)\s+(?:написан[\p{L}\p{N}_]*|указан[\p{L}\p{N}_]*|сказан[\p{L}\p{N}_]*)|(?:какая|какой|какое)\s+(?:дат[\p{L}\p{N}_]*|сумм[\p{L}\p{N}_]*|номер[\p{L}\p{N}_]*|имя|адрес|стоимост[\p{L}\p{N}_]*|срок[\p{L}\p{N}_]*)|(?:указан[\p{L}\p{N}_]*|написан[\p{L}\p{N}_]*|содержит\s+документ))\b"""
    )
    private val independentTopic = Regex(
        """(?iu)\b(?:погод[\p{L}\p{N}_]*|температур[\p{L}\p{N}_]*|курс\s+(?:евро|доллара|валют[\p{L}\p{N}_]*)|новост[\p{L}\p{N}_]*|сейчас\s+врем[\p{L}\p{N}_]*|который\s+час|сколько\s+времени|привет|здравствуй|как\s+дела|посчитай|вычисли|рассчитай)\b"""
    )

    /**
     * Memory commands and saved-personal-fact questions have priority over any
     * retained attachment. Use the same parsers as LocalMemoryStore so routing
     * and actual memory handling agree on what constitutes a memory operation.
     */
    fun isPersonalMemoryTask(message: String): Boolean {
        val text = message.trim()
        if (text.isBlank()) return false
        // Explicit save commands and declarative personal facts always win.
        if (explicitMemoryCommand.containsMatchIn(text) ||
            LocalMemoryStore.parseExplicitRememberCommand(text) != null ||
            LocalMemoryStore.conversationalFacts(text).isNotEmpty()
        ) return true

        // A pet/name mention explicitly anchored to an attachment is a document
        // question, not a lookup of the user's own saved pet facts.
        if (attachmentReference.containsMatchIn(text)) return false

        return LocalMemoryStore.isPetNameQuestion(text) ||
            memoryFactQuestion.containsMatchIn(text)
    }

    fun isClearlyNewTopic(message: String): Boolean {
        val text = message.trim()
        if (text.isBlank()) return false
        if (isPersonalMemoryTask(text)) return true
        if (attachmentReference.containsMatchIn(text)) return false
        return independentTopic.containsMatchIn(text)
    }
}
