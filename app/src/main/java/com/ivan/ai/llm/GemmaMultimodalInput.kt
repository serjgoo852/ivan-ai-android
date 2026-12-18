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
