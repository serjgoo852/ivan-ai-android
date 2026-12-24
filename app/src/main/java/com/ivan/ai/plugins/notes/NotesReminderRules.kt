package com.ivan.ai.plugins.notes

/** Pure time predicates shared by reminder delivery and reboot restoration. */
internal object NotesReminderRules {
    fun isDue(reminderAt: Long?, now: Long): Boolean = reminderAt != null && reminderAt <= now
    fun shouldRestore(reminderAt: Long?, now: Long): Boolean = reminderAt != null && reminderAt > now
}
