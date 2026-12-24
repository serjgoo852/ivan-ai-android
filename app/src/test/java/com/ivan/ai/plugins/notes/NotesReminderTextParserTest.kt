package com.ivan.ai.plugins.notes

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotesReminderTextParserTest {
    private val now: Long = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 24, 8, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test fun extractsReminderFromEndOfLongPhrase() {
        val parsed = NotesReminderTextParser.parse("Купить корм для собаки и позвонить в клинику, напомни завтра в 10:30", now)
        assertEquals("Купить корм для собаки и позвонить в клинику", parsed.text)
        val expected = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 10)
            set(Calendar.MINUTE, 30)
        }.timeInMillis
        assertEquals(expected, parsed.reminderAt)
    }

    @Test fun extractsReminderFromBeginningAndPreservesTaskText() {
        val parsed = NotesReminderTextParser.parse("Напомни мне завтра в 9:15 позвонить маме после работы", now)
        assertEquals("позвонить маме после работы", parsed.text)
        assertEquals(9, Calendar.getInstance().apply { timeInMillis = parsed.reminderAt!! }.get(Calendar.HOUR_OF_DAY))
    }

    @Test fun invalidAndPastReminderPhrasesStayAsText() {
        val past = NotesReminderTextParser.parse("Купить хлеб, напомни сегодня в 07:30", now)
        assertNull(past.reminderAt)
        assertEquals("Купить хлеб, напомни сегодня в 07:30", past.text)
        val invalid = NotesReminderTextParser.parse("Купить хлеб, напомни завтра в 25:99", now)
        assertNull(invalid.reminderAt)
    }
}
