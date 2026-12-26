package com.ivan.ai.plugins.catalog

/** Dictation only edits the draft. Navigation requires explicit submission. */
object StudyAssistantChatRouter {
    fun onDictation(text: String, insertDraft: (String) -> Unit): Boolean {
        if (text.isBlank()) return false
        insertDraft(text)
        return true
    }

    fun onSubmit(text: String, onOpen: () -> Unit, onClose: () -> Unit): Boolean {
        return when (StudyAssistantNavigationCommand.parse(text)) {
            StudyAssistantNavigationCommand.Action.OPEN -> { onOpen(); true }
            StudyAssistantNavigationCommand.Action.CLOSE -> { onClose(); true }
            null -> false
        }
    }
}
