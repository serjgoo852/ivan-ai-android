package com.ivan.ai.plugins.notes

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesReminderRulesTest {
    @Test
    fun reminderBecomesDueAtItsScheduledTimestamp() {
        assertFalse(NotesReminderRules.isDue(null, 100L))
        assertFalse(NotesReminderRules.isDue(101L, 100L))
        assertTrue(NotesReminderRules.isDue(100L, 100L))
        assertTrue(NotesReminderRules.isDue(99L, 100L))
    }

    @Test
    fun onlyFutureRemindersAreRestoredAfterBoot() {
        assertFalse(NotesReminderRules.shouldRestore(null, 100L))
        assertFalse(NotesReminderRules.shouldRestore(100L, 100L))
        assertFalse(NotesReminderRules.shouldRestore(99L, 100L))
        assertTrue(NotesReminderRules.shouldRestore(101L, 100L))
    }
}
