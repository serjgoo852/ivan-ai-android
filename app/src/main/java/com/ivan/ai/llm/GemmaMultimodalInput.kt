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

internal fun shouldRetryImageWithCpuVision(statusCode: Int?, hasImages: Boolean, cpuVisionAlreadyUsed: Boolean): Boolean =
    statusCode == 13 && hasImages && !cpuVisionAlreadyUsed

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
    @Synchronized fun resolve(incomingImages: List<ByteArray>): List<ByteArray> {
        if (incomingImages.isNotEmpty()) activeImages = incomingImages.map { it.copyOf() }
        return activeImages.map { it.copyOf() }
    }
    @Synchronized fun clear() { activeImages = emptyList() }
}

internal fun localModelErrorMessage(statusCode: Int?, outOfMemory: Boolean = false, detail: String = ""): String = when {
    outOfMemory -> "Недостаточно оперативной памяти для работы Ивана. Закройте другие приложения и повторите попытку."
    statusCode == 7 -> "Локальная модель отклонила операцию. Сеанс обновлён; повторите запрос."
    statusCode == 3 -> "Входной контекст превысил безопасный размер. История очищена, сеанс пересоздан; повторите запрос."
    statusCode == 9 -> "Локальный контекст достиг ограничения. Сеанс обновлён; запрос не потерян — повторите его."
    statusCode == 13 -> "Внутренняя ошибка локальной модели. Сеанс обновлён; повторите запрос."
    else -> "Не удалось выполнить локальный запрос${detail.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()}. Сеанс восстановлен; повторите запрос."
}


/** Retains the latest image for follow-up turns in the same model session. */
internal class GemmaSessionImageContext {
    private var activeImages: List<ByteArray> = emptyList()
    @Synchronized fun resolve(incomingImages: List<ByteArray>): List<ByteArray> {
        if (incomingImages.isNotEmpty()) activeImages = incomingImages.map { it.copyOf() }
        return activeImages.map { it.copyOf() }
    }
    @Synchronized fun clear() { activeImages = emptyList() }
}

internal fun localModelErrorMessage(statusCode: Int?, outOfMemory: Boolean = false, detail: String = ""): String = when {
    outOfMemory -> "Недостаточно оперативной памяти для работы Ивана. Закройте другие приложения и повторите попытку."
    statusCode == 7 -> "Локальная модель отклонила операцию. Сеанс обновлён; повторите запрос."
    statusCode == 3 -> "Входной контекст превысил безопасный размер. История очищена, сеанс пересоздан; повторите запрос."
    statusCode == 9 -> "Локальный контекст достиг ограничения. Сеанс обновлён; запрос не потерян — повторите его."
    statusCode == 13 -> "Внутренняя ошибка локальной модели. Сеанс обновлён; повторите запрос."
    else -> "Не удалось выполнить локальный запрос${detail.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()}. Сеанс восстановлен; повторите запрос."
}
