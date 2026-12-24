package com.ivan.ai.plugins.notes

import java.util.Calendar
import java.util.Locale

data class ParsedNoteReminder(val text: String, val reminderAt: Long?)

/**
 * Extracts a reminder phrase wherever it occurs in a long dictated note.
 * Supported forms: "напомни завтра в 10:30", "напомни сегодня в 17",
 * "напомни 25.12.2026 в 09:15". Invalid or past phrases remain ordinary note text.
 */
object NotesReminderTextParser {
    private val reminderPattern = Regex(
        """(?iu)(?:^|[,;]\s*|\s+)(?:напомни(?:ть)?(?:\s+мне)?|напоминание(?:\s+мне)?)\s+(сегодня|завтра|послезавтра|[0-9]{1,2}[./][0-9]{1,2}[./][0-9]{2,4})\s+в\s+([0-9]{1,2})(?::([0-9]{2}))?(?![0-9])"""
    )

    fun parse(input: String, nowMillis: Long = System.currentTimeMillis()): ParsedNoteReminder {
        val match = reminderPattern.find(input) ?: return ParsedNoteReminder(input.trim(), null)
        val hour = match.groupValues[2].toIntOrNull() ?: return ParsedNoteReminder(input.trim(), null)
        val minute = match.groupValues[3].takeIf { it.isNotBlank() }?.toIntOrNull() ?: 0
        if (hour !in 0..23 || minute !in 0..59) return ParsedNoteReminder(input.trim(), null)

        val calendar = Calendar.getInstance().apply { timeInMillis = nowMillis }
        when (val date = match.groupValues[1].lowercase(Locale.ROOT)) {
            "сегодня" -> Unit
            "завтра" -> calendar.add(Calendar.DAY_OF_YEAR, 1)
            "послезавтра" -> calendar.add(Calendar.DAY_OF_YEAR, 2)
            else -> {
                val parts = date.split('.', '/')
                if (parts.size != 3) return ParsedNoteReminder(input.trim(), null)
                val day = parts[0].toIntOrNull() ?: return ParsedNoteReminder(input.trim(), null)
                val month = parts[1].toIntOrNull() ?: return ParsedNoteReminder(input.trim(), null)
                var year = parts[2].toIntOrNull() ?: return ParsedNoteReminder(input.trim(), null)
                if (parts[2].length == 2) year += 2000
                calendar.set(Calendar.YEAR, year)
                calendar.set(Calendar.MONTH, month - 1)
                calendar.set(Calendar.DAY_OF_MONTH, day)
                if (calendar.get(Calendar.YEAR) != year || calendar.get(Calendar.MONTH) != month - 1 ||
                    calendar.get(Calendar.DAY_OF_MONTH) != day
                ) return ParsedNoteReminder(input.trim(), null)
            }
        }
        calendar.set(Calendar.HOUR_OF_DAY, hour)
        calendar.set(Calendar.MINUTE, minute)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        val reminderAt = calendar.timeInMillis
        if (reminderAt <= nowMillis) return ParsedNoteReminder(input.trim(), null)

        val body = (input.substring(0, match.range.first) + " " + input.substring(match.range.last + 1))
            .replace(Regex("""[,;]\s*([,;])"""), "$1")
            .replace(Regex("""\s+([,;])"""), "$1")
            .replace(Regex("""[,;]\s*$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', ',', ';', ':', '-', '—')
            .trim()
        return if (body.isBlank()) ParsedNoteReminder(input.trim(), null)
        else ParsedNoteReminder(body, reminderAt)
    }
}
