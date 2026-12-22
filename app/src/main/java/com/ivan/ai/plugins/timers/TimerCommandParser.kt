package com.ivan.ai.plugins.timers

import com.ivan.ai.plugins.catalog.TimerPreset

sealed class TimerCommand {
    data class Start(val durationMillis: Long, val label: String) : TimerCommand()
    object Pause : TimerCommand()
    object Resume : TimerCommand()
    object Stop : TimerCommand()
    object Status : TimerCommand()
}

object TimerCommandParser {
    private val duration = Regex("(?:на\\s*)?(\\d{1,5})\\s*(секунд(?:у|ы)?|сек|с|минут(?:у|ы)?|мин|м|час(?:а|ов)?|ч)", RegexOption.IGNORE_CASE)
    private val pause = listOf("пауза таймера", "приостанови таймер", "поставь таймер на паузу", "пауза")
    private val resume = listOf("продолжи таймер", "возобнови таймер", "запусти таймер снова")
    private val stop = listOf("останови таймер", "отмени таймер", "сбрось таймер", "удали таймер")
    private val status = listOf(
        "сколько осталось", "статус таймера", "покажи таймер", "покажи таймеры",
        "покажи все таймеры", "покажи список таймеров", "список таймеров",
        "открой таймеры", "открыть таймеры", "мои таймеры", "таймеры", "таймер сколько"
    )

    fun parse(text: String, presets: List<TimerPreset> = emptyList()): TimerCommand? {
        val value = text.trim().lowercase()
        if (pause.any { value == it || value.startsWith("$it ") }) return TimerCommand.Pause
        if (resume.any { value == it || value.startsWith("$it ") }) return TimerCommand.Resume
        if (stop.any { value == it || value.startsWith("$it ") }) return TimerCommand.Stop
        if (status.any { value == it || value.startsWith("$it ") }) return TimerCommand.Status
        val preset = presets.firstOrNull {
            value == "таймер ${it.title.lowercase()}" || value == "поставь таймер ${it.title.lowercase()}"
        }
        if (preset != null) return TimerCommand.Start(preset.durationSeconds * 1000L, preset.title)
        if (!value.contains("таймер")) return null
        val match = duration.find(value) ?: return null
        val amount = match.groupValues[1].toLongOrNull() ?: return null
        val unit = match.groupValues[2]
        val multiplier = when {
            unit.startsWith("сек") || unit == "с" -> 1_000L
            unit.startsWith("мин") || unit == "м" -> 60_000L
            else -> 3_600_000L
        }
        val millis = amount * multiplier
        if (amount !in 1..1440 || millis !in 1_000L..86_400_000L) return null
        return TimerCommand.Start(millis, "Таймер")
    }
}
