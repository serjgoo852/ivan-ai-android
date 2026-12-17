package com.ivan.ai.ui

import com.ivan.ai.model.ChatMessage

/**
 * Holds editable chat input and staged attachments until the user explicitly sends.
 * Adding or editing draft content has no chat/history or model-generation side effects.
 */
internal class ChatDraft {
    data class Submission(
        val message: String,
        val prompt: String,
        val attachments: List<ChatMessage>
    )

    private var text: String = ""
    private val attachmentContexts = mutableListOf<String>()
    private val attachmentMessages = mutableListOf<ChatMessage>()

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

    fun addAttachment(context: String, message: ChatMessage) {
        attachmentContexts += context
        attachmentMessages += message
    }

    fun hasAttachments(): Boolean = attachmentMessages.isNotEmpty()

    fun canSubmit(): Boolean = text.isNotBlank() || attachmentMessages.isNotEmpty()

    /**
     * Called only by the explicit Send action. Until then, the draft remains intact.
     */
    fun prepareSubmission(): Submission? {
        if (!canSubmit()) return null
        val message = text.trim()
        val submission = Submission(
            message = message,
            prompt = AttachmentPromptContext.combine(message, attachmentContexts),
            attachments = attachmentMessages.toList()
        )
        clear()
        return submission
    }

    private fun clear() {
        text = ""
        attachmentContexts.clear()
        attachmentMessages.clear()
    }
}
