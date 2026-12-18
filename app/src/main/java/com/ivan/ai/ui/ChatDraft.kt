package com.ivan.ai.ui

import com.ivan.ai.model.ChatMessage

internal fun canStartChatSubmission(isGeneratingReply: Boolean): Boolean = !isGeneratingReply

internal fun shouldIgnoreBusyGenerationNotice(error: String?, busyNotice: String): Boolean {
    if (error.isNullOrBlank()) return false
    fun normalize(value: String): String = value.trim()
        .replace(Regex("\\s+"), " ")
        .trimEnd('.', '!', '?', '…')
        .lowercase(java.util.Locale.ROOT)
    val normalized = normalize(error)
    if (normalized.isBlank()) return false
    if (busyNotice.isNotBlank() && normalized == normalize(busyNotice)) return true
    return normalized in setOf("жду", "я жду", "подожди", "подождите", "ожидайте", "ожидаю", "я ожидаю", "уже готовлю ответ", "иван уже готовит ответ")
}

/**
 * Holds editable chat input and staged attachments until the user explicitly sends.
 * Adding or editing draft content has no chat/history or model-generation side effects.
 */
internal class ChatDraft {
    data class StagedAttachment(
        val displayName: String,
        val message: ChatMessage
    )

    data class Submission(
        val message: String,
        val prompt: String,
        val attachments: List<ChatMessage>,
        val imageUris: List<String>,
        val documentUris: List<String>
    )

    private data class Entry(
        val context: String,
        val attachment: StagedAttachment,
        val documentUri: String?
    )

    private var text: String = ""
    private val entries = mutableListOf<Entry>()

    fun currentText(): String = text

    fun replaceText(value: String) {
        text = value
    }

    fun appendRecognizedText(value: String): String {
        val recognized = value.trim()
        if (recognized.isEmpty()) return text
        text = if (text.isBlank()) {
            recognized
        } else {
            text.trimEnd() + "\n" + recognized
        }
        return text
    }

    fun addAttachment(
        context: String,
        message: ChatMessage,
        displayName: String = message.content,
        documentUri: String? = null
    ) {
        entries += Entry(context, StagedAttachment(displayName, message), documentUri)
    }

    fun stagedAttachments(): List<StagedAttachment> = entries.map { it.attachment }

    fun removeAttachment(index: Int): Boolean {
        if (index !in entries.indices) return false
        entries.removeAt(index)
        return true
    }

    fun hasAttachments(): Boolean = entries.isNotEmpty()

    fun canSubmit(): Boolean = text.isNotBlank() || entries.isNotEmpty()

    /**
     * Called only by the explicit Send action. Until then, the draft remains intact.
     */
    fun prepareSubmission(): Submission? {
        if (!canSubmit()) return null
        val message = text.trim()
        val submission = Submission(
            message = message,
            prompt = AttachmentPromptContext.combine(message, entries.map { it.context }),
            attachments = entries.map { it.attachment.message },
            imageUris = entries.mapNotNull { entry ->
                entry.attachment.message
                    .takeIf { it.type == com.ivan.ai.model.ChatMessageType.IMAGE }
                    ?.content
            },
            documentUris = entries.mapNotNull { it.documentUri }
        )
        clear()
        return submission
    }

    private fun clear() {
        text = ""
        entries.clear()
    }
}
