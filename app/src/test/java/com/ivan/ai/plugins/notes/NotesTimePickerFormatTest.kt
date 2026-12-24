package com.ivan.ai.plugins.notes

import org.junit.Assert.assertEquals
import org.junit.Test

class NotesTimePickerFormatTest {
    @Test
    fun formatsHoursAndMinutesAsTwoDigits() {
        assertEquals("00", NotesTimePickerFormat.twoDigits(0))
        assertEquals("07", NotesTimePickerFormat.twoDigits(7))
        assertEquals("12", NotesTimePickerFormat.twoDigits(12))
        assertEquals("23", NotesTimePickerFormat.twoDigits(23))
        assertEquals("59", NotesTimePickerFormat.twoDigits(59))
    }

    @Test
    fun clampsUnexpectedPickerValuesToDisplayRange() {
        assertEquals("00", NotesTimePickerFormat.twoDigits(-1))
        assertEquals("99", NotesTimePickerFormat.twoDigits(100))
    }
}
