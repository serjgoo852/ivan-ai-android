package com.ivan.ai.plugins.catalog

/** Study navigation is dispatched only on explicit chat submission.
 * A recognized navigation phrase is inserted into the draft for confirmation.
 * Other dictation continues through the existing chat/notes pipeline.
 */
object StudyAssistantChatRouter {
    fun onDictation(text: String, insertDraft: (String) -> Unit): Boolean {
        if (StudyAssistantNavigationCommand.parse(text) == null) return false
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
