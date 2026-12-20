package com.ivan.ai.llm

/**
 * JVM-testable representation of the multimodal request before conversion to
 * LiteRT-LM Content objects. Image parts remain ordered before the text prompt.
 */
internal sealed class GemmaInputPart {
    data class ImageBytes(val bytes: ByteArray) : GemmaInputPart()
    data class Text(val text: String) : GemmaInputPart()
}

internal fun buildMultimodalParts(
    prompt: String,
    imageBytes: List<ByteArray>
): List<GemmaInputPart> = buildList {
    imageBytes.forEach { bytes -> add(GemmaInputPart.ImageBytes(bytes)) }
    add(GemmaInputPart.Text(prompt))
}

/** Keeps standalone vision payloads within a conservative pixel budget before PNG encoding. */
internal fun boundedVisionImageDimensions(
    width: Int,
    height: Int,
    maxDimension: Int = 512
): Pair<Int, Int> {
    require(width > 0 && height > 0 && maxDimension > 0)
    val scale = minOf(
        maxDimension.toFloat() / width,
        maxDimension.toFloat() / height,
        1f
    )
    return (width * scale).toInt().coerceAtLeast(1) to
        (height * scale).toInt().coerceAtLeast(1)
}

internal fun shouldRetryImageWithCpuVision(statusCode: Int?, hasImages: Boolean, cpuVisionAlreadyUsed: Boolean): Boolean =
    statusCode == 13 && hasImages && !cpuVisionAlreadyUsed

/** Documents receive a larger per-request decode allowance; ordinary chat stays unchanged. */
internal fun selectOutputTokenLimit(
    hasDocumentAttachment: Boolean,
    defaultOutputTokens: Int,
    documentOutputTokens: Int
): Int = if (hasDocumentAttachment) documentOutputTokens else defaultOutputTokens

/** Documents retain their full answer budget; standalone image answers use a smaller decode budget. */
internal fun selectOutputTokenLimit(
    hasDocumentAttachment: Boolean,
    hasImages: Boolean,
    defaultOutputTokens: Int,
    documentOutputTokens: Int,
    imageOutputTokens: Int
): Int = when {
    hasDocumentAttachment -> documentOutputTokens
    hasImages -> imageOutputTokens
    else -> defaultOutputTokens
}

/**
 * Keeps the most recently attached document available for follow-up questions.
 * This is session-only state and deliberately independent of the short model
 * conversation history, which may evict old turns or be rebuilt after errors.
 */
/** Keep the document in its dedicated session cache, not duplicated in every history turn. */
internal fun promptForConversationHistory(prompt: String): String {
    val questionMarker = "[ВОПРОС ПОЛЬЗОВАТЕЛЯ]"
    val questionStart = prompt.lastIndexOf(questionMarker)
    return if (prompt.contains("[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]") && questionStart >= 0) {
        prompt.substring(questionStart + questionMarker.length).trim()
    } else {
        prompt
    }
}

/** Attachment prompt markers keep PDF/document state separate from image-only state. */
private fun attachmentContextBlock(prompt: String): String {
    val marker = "[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]"
    if (!prompt.contains(marker)) return ""
    return prompt.substringAfter(marker).substringBefore("[ВОПРОС ПОЛЬЗОВАТЕЛЯ]")
}

internal fun hasDocumentAttachmentPrompt(prompt: String): Boolean {
    val block = attachmentContextBlock(prompt)
    return block.contains("Текст документа") ||
        block.contains("Текст файла") ||
        block.contains("Текст билета") ||
        block.contains("PDF-документ")
}

internal fun hasImageAttachmentPrompt(prompt: String): Boolean =
    attachmentContextBlock(prompt).contains("Пользователь прикрепил изображение")

internal fun isImageOnlyAttachmentPrompt(prompt: String): Boolean =
    hasImageAttachmentPrompt(prompt) && !hasDocumentAttachmentPrompt(prompt)

internal class GemmaSessionDocumentContext {
    @Volatile private var activeDocument: String = ""
    @Volatile private var enabled: Boolean = true

    @Synchronized
    fun resolve(prompt: String, hasIncomingImages: Boolean = false): String {
        val incomingDocument = extractDocumentBlock(prompt)
        val hasIncomingDocument = hasDocumentAttachmentPrompt(prompt)
        if (incomingDocument != null && hasIncomingDocument) {
            activeDocument = incomingDocument
            enabled = true
            return prompt
        }
        // Prefer the actual image payload over prompt-caption detection. This also
        // handles image requests restored after OverlayController/config recreation.
        // Keep a document when a scanned PDF page is submitted with its PDF marker.
        if ((hasIncomingImages && !hasIncomingDocument) || isImageOnlyAttachmentPrompt(prompt)) {
            activeDocument = ""
            enabled = true
            return prompt
        }
        val retained = activeDocument
        if (retained.isBlank() || !enabled) return prompt
        return buildString {
            append("[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\n")
            append(retained)
            append("\n\n[ВОПРОС ПОЛЬЗОВАТЕЛЯ]\n")
            append(prompt.trim())
        }
    }

    @Synchronized
    fun suspend() {
        if (activeDocument.isNotBlank()) enabled = false
    }

    @Synchronized
    fun resume(): Boolean {
        enabled = activeDocument.isNotBlank()
        return enabled
    }

    @Synchronized
    fun clear() {
        activeDocument = ""
        enabled = true
    }

    @Synchronized
    fun hasDocument(): Boolean = activeDocument.isNotBlank()

    @Synchronized
    fun isEnabled(): Boolean = activeDocument.isNotBlank() && enabled

    private fun extractDocumentBlock(prompt: String): String? {
        val marker = "[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]"
        val questionMarker = "[ВОПРОС ПОЛЬЗОВАТЕЛЯ]"
        val markerStart = prompt.indexOf(marker)
        if (markerStart < 0) return null
        val contentStart = markerStart + marker.length
        val questionStart = prompt.indexOf(questionMarker, contentStart)
        val contentEnd = if (questionStart >= 0) questionStart else prompt.length
        return prompt.substring(contentStart, contentEnd).trim()
            .takeIf { it.isNotBlank() }
    }
}

/** Keep factual document answers short, but require complete values and sentences. */
internal fun addDocumentResponseGuidance(prompt: String, hasDocumentAttachment: Boolean): String {
    if (!hasDocumentAttachment) return prompt
    return prompt + "\n\n[ТРЕБОВАНИЕ К ОТВЕТУ ПО ДОКУМЕНТУ]\n" +
        "Сначала дай прямой ответ на вопрос. Если спрашивают о дате, сначала найди дату, указанную в документе, " +
        "и определи её назначение; не подставляй сегодняшнюю календарную дату. Если в документе несколько дат, " +
        "выбери относящуюся к вопросу. Если подходящей даты нет или она неразборчива, прямо скажи об этом. " +
        "Переписывай дату, имя, адрес и числовые значения полностью. " +
        "Заверши каждую фразу; не обрывай ответ посреди слова, даты или числа. Если точного значения в документе нет, так и скажи."
}

/** Adds a concise completion instruction only when the request actually carries an image. */
internal fun addImageResponseGuidance(prompt: String, hasImage: Boolean): String {
    if (!hasImage) return prompt
    return prompt + "\n\n[ТРЕБОВАНИЕ К ОТВЕТУ ПО ИЗОБРАЖЕНИЮ]\n" +
        "Отвечай законченными, грамматически полными фразами. Если спрашивают о дате, сначала прочитай дату, " +
        "которая действительно видна на изображении; не подставляй сегодняшнюю календарную дату. " +
        "Если дата отсутствует или неразборчива, прямо скажи об этом. При подсчёте всегда называй и число, и сам объект " +
        "(например: «Вижу 1 печать»), не заканчивай ответ сразу после числа. Не обрывай слова или предложения. " +
        "Если надпись или деталь неразборчива, прямо укажи это, не додумывай."
}

/**
 * Computes the conservative UTF-8 input-byte budget after reserving model context
 * for output, safety margin, cached conversation tokens and visual image tokens.
 */
internal fun calculateSafeInputByteBudget(
    contextTokenLimit: Int,
    outputTokenLimit: Int,
    safetyTokenReserve: Int,
    cachedTokenCount: Int,
    imageCount: Int,
    tokensPerImage: Int
): Int {
    require(imageCount >= 0)
    require(tokensPerImage >= 0)
    return (contextTokenLimit - outputTokenLimit - safetyTokenReserve - cachedTokenCount - imageCount * tokensPerImage)
        .coerceAtLeast(0)
}


/** Retains the latest image for follow-up turns in the same model session. */
internal class GemmaSessionImageContext {
    private var activeImages: List<ByteArray> = emptyList()
    private var enabled: Boolean = true
    @Synchronized fun resolve(incomingImages: List<ByteArray>): List<ByteArray> {
        if (incomingImages.isNotEmpty()) {
            activeImages = incomingImages.map { it.copyOf() }
            enabled = true
        }
        return if (enabled) activeImages.map { it.copyOf() } else emptyList()
    }
    @Synchronized fun hasImages(): Boolean = activeImages.isNotEmpty()
    @Synchronized fun isEnabled(): Boolean = activeImages.isNotEmpty() && enabled
    @Synchronized fun suspend() { if (activeImages.isNotEmpty()) enabled = false }
    @Synchronized fun resume(): Boolean { enabled = activeImages.isNotEmpty(); return enabled }
    @Synchronized fun clear() { activeImages = emptyList(); enabled = true }
}

internal fun localModelErrorMessage(statusCode: Int?, outOfMemory: Boolean = false, detail: String = ""): String {
    // Native exception details may contain the internal model brand or implementation names.
    val safeDetail = detail.takeIf {
        it.isNotBlank() && !it.contains("gemma", ignoreCase = true) && !it.contains("джемма", ignoreCase = true)
    }
    return when {
        outOfMemory -> "Недостаточно оперативной памяти для работы Ивана. Закройте другие приложения и повторите попытку."
        statusCode == 7 -> "Локальная модель отклонила операцию. Сеанс обновлён; повторите запрос."
        statusCode == 3 -> "Входной контекст превысил безопасный размер. История очищена, сеанс пересоздан; повторите запрос."
        statusCode == 9 -> "Локальный контекст достиг ограничения. Сеанс обновлён; запрос не потерян — повторите его."
        statusCode == 13 -> "Внутренняя ошибка локальной модели. Сеанс обновлён; повторите запрос."
        else -> "Не удалось выполнить локальный запрос${safeDetail?.let { " ($it)" }.orEmpty()}. Сеанс восстановлен; повторите запрос."
    }
}
