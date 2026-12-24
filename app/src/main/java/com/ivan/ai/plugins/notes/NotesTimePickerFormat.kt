package com.ivan.ai.plugins.notes

/** Stable two-digit display for the Notes reminder hour/minute wheels. */
internal object NotesTimePickerFormat {
    fun twoDigits(value: Int): String = value.coerceIn(0, 99).toString().padStart(2, '0')
}
