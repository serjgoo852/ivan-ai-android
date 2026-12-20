package com.ivan.ai.ui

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
        """(?iu)\b(?:как\s+зовут|имя\s+(?:моей|моего)|кличка\s+(?:моей|моего)|как\s+зовётся|сколько\s+лет|какой\s+возраст)\b.{0,50}\b(?:собак\w*|питом\w*|кошк\w*|кот\w*|dog|pet|cat)\b"""
    )
    private val attachmentReference = Regex(
        """(?iu)\b(?:в\s+(?:этом\s+)?(?:файл\w*|документ\w*|пдф|pdf)|по\s+(?:этому\s+)?(?:файл\w*|документ\w*)|на\s+(?:этом\s+)?(?:фото|картинк\w*|изображени\w*)|(?:пункт\w*|раздел\w*|страниц\w*|абзац\w*|строк\w*|таблиц\w*)|(?:последн\w*|предыдущ\w*|перв\w*|втор\w*)\s+(?:пункт\w*|раздел\w*|страниц\w*|абзац\w*)|что\s+(?:там|в\s+нём|в\s+ней)\s+(?:написан\w*|указан\w*|сказан\w*)|(?:какая|какой|какое)\s+(?:дат\w*|сумм\w*|номер\w*|имя|адрес|стоимост\w*|срок\w*)|(?:указан\w*|написан\w*|содержит\s+документ))\b"""
    )
    private val independentTopic = Regex(
        """(?iu)\b(?:погод\w*|температур\w*|курс\s+(?:евро|доллара|валют\w*)|новост\w*|сейчас\s+врем\w*|который\s+час|сколько\s+времени|привет|здравствуй|как\s+дела|посчитай|вычисли|рассчитай)\b"""
    )

    fun isClearlyNewTopic(message: String): Boolean {
        val text = message.trim()
        if (text.isBlank()) return false

        // An explicit request to write to personal memory always changes the task.
        if (explicitMemoryCommand.containsMatchIn(text)) return true

        // A direct question about a saved pet fact is independent unless it
        // explicitly asks what the uploaded document says about that pet.
        if (memoryFactQuestion.containsMatchIn(text) && !attachmentReference.containsMatchIn(text)) {
            return true
        }

        // Document-specific references take precedence over broad topic words.
        if (attachmentReference.containsMatchIn(text)) return false

        return independentTopic.containsMatchIn(text)
    }
}
