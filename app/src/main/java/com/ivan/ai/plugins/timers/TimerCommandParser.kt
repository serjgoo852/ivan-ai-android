package com.ivan.ai.plugins.timers

import com.ivan.ai.plugins.catalog.TimerPreset

sealed class TimerCommand {
    data class Start(val durationMillis: Long, val label: String) : TimerCommand()
    data class ShowPresets(val titles: List<String>) : TimerCommand()
    object Pause : TimerCommand()
    object Resume : TimerCommand()
    object Stop : TimerCommand()
    object Status : TimerCommand()
}

object TimerCommandParser {
    private val pause = listOf("пауза таймера", "приостанови таймер", "поставь таймер на паузу", "пауза")
    private val resume = listOf("продолжи таймер", "возобнови таймер", "запусти таймер снова")
    private val stop = listOf("останови таймер", "отмени таймер", "сбрось таймер", "удали таймер")
    private val status = listOf(
        "сколько осталось", "статус таймера", "покажи таймер", "покажи таймеры",
        "покажи все таймеры", "покажи список таймеров", "список таймеров",
        "открой таймеры", "открыть таймеры", "мои таймеры", "таймеры", "таймер сколько"
    )
    private val startPhrases = listOf(
        "запусти таймер", "запустить таймер", "поставь таймер", "поставить таймер",
        "включи таймер", "включить таймер", "старт таймер", "начни таймер", "начать таймер"
    )
    private val numberWords = mapOf(
        "ноль" to 0, "один" to 1, "одна" to 1, "одно" to 1, "одну" to 1,
        "два" to 2, "две" to 2, "двух" to 2,
        "три" to 3, "трех" to 3, "трёх" to 3,
        "четыре" to 4, "четырех" to 4, "четырёх" to 4,
        "пять" to 5, "пяти" to 5, "шесть" to 6, "шести" to 6,
        "семь" to 7, "семи" to 7, "восемь" to 8, "восьми" to 8,
        "девять" to 9, "девяти" to 9, "десять" to 10, "десяти" to 10,
        "одиннадцать" to 11, "двенадцать" to 12, "тринадцать" to 13,
        "четырнадцать" to 14, "пятнадцать" to 15, "шестнадцать" to 16,
        "семнадцать" to 17, "восемнадцать" to 18, "девятнадцать" to 19,
        "двадцать" to 20, "тридцать" to 30, "сорок" to 40, "пятьдесят" to 50,
        "шестьдесят" to 60, "семьдесят" to 70, "восемьдесят" to 80, "девяносто" to 90,
        "сто" to 100
    )
    private val numberWordPattern = numberWords.keys
        .sortedByDescending { it.length }
        .joinToString("|") { Regex.escape(it) }
    private val duration = Regex(
        "(?:^|\\s)(?:на\\s*)?(\\d{1,5}|(?:$numberWordPattern)(?:\\s+(?:$numberWordPattern))?)\\s*" +
            "(секунд(?:у|ы|а)?|сек|с|минут(?:у|ы|а)?|мин|м|час(?:а|ов)?|ч)(?=$|\\s|[,.;!?])",
        RegexOption.IGNORE_CASE
    )


    fun parse(text: String, presets: List<TimerPreset> = emptyList()): TimerCommand? {
        val value = normalize(text)
        if (pause.any { value == it || value.startsWith("$it ") }) return TimerCommand.Pause
        if (resume.any { value == it || value.startsWith("$it ") }) return TimerCommand.Resume
        if (stop.any { value == it || value.startsWith("$it ") }) return TimerCommand.Stop
        if (status.any { value == it || value.startsWith("$it ") }) return TimerCommand.Status

        val startIntent = startPhrases.any { value == it || value.startsWith("$it ") } ||
            value.startsWith("таймер запусти ") || value.startsWith("таймер запустить ")
        val startVerb = listOf("запусти", "запустить", "поставь", "поставить", "включи", "включить")
            .any { value == it || value.startsWith("$it ") }
        if (!value.contains("таймер") && !startIntent && !startVerb) return null

        val match = duration.find(value)
        if (match != null) {
            val amount = parseAmount(match.groupValues[1]) ?: return null
            val unit = match.groupValues[2]
            val multiplier = when {
                unit.startsWith("сек") || unit == "с" -> 1_000L
                unit.startsWith("мин") || unit == "м" -> 60_000L
                else -> 3_600_000L
            }
            val millis = amount.toLong() * multiplier
            if (amount !in 1..1440 || millis !in 1_000L..86_400_000L) return null
            val requestedLabel = match.groupValues[1].trim() + " " + unit
            val label = requestedLabel.replaceFirstChar { it.uppercase() }
            return TimerCommand.Start(millis, label)
        }

        val preset = presets.firstOrNull { candidate ->
            val title = normalize(candidate.title)
            title.isNotBlank() && Regex("(^|\\s)${Regex.escape(title)}($|\\s)").containsMatchIn(value)
        }
        if (preset != null && (startIntent || startVerb || value.contains("таймер"))) {
            return TimerCommand.Start(preset.durationSeconds * 1000L, preset.title)
        }

        if (startIntent) {
            val first = presets.firstOrNull()
            return if (first != null) {
                TimerCommand.Start(first.durationSeconds * 1000L, first.title)
            } else {
                TimerCommand.ShowPresets(presets.map { it.title })
            }
        }
        return null
    }

    private fun parseAmount(raw: String): Int? {
        raw.toIntOrNull()?.let { return it }
        val words = normalize(raw).split(' ').filter { it.isNotBlank() }
        if (words.size == 1) return numberWords[words[0]]
        if (words.size == 2) {
            val tens = numberWords[words[0]] ?: return null
            val units = numberWords[words[1]] ?: return null
            if (tens < 20 || tens % 10 != 0 || units !in 1..9) return null
            return tens + units
        }
        return null
    }

    private fun normalize(text: String): String = text.lowercase()
        .replace('ё', 'е')
        .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
