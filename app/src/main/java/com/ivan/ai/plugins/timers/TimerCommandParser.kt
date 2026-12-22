package com.ivan.ai.plugins.timers

import com.ivan.ai.plugins.catalog.TimerPreset

sealed class TimerCommand {
    data class Start(val durationMillis: Long, val label: String) : TimerCommand()
    data class ShowPresets(val titles: List<String>) : TimerCommand()
    data class Pause(val id: Long? = null) : TimerCommand()
    data class Resume(val id: Long? = null) : TimerCommand()
    data class Stop(val id: Long? = null) : TimerCommand()
    object Status : TimerCommand()
}

object TimerCommandParser {
    private val numberWords = mapOf("один" to 1,"одна" to 1,"одну" to 1,"одно" to 1,"два" to 2,"две" to 2,"три" to 3,"четыре" to 4,"пять" to 5,"шесть" to 6,"семь" to 7,"восемь" to 8,"девять" to 9,"десять" to 10,"одиннадцать" to 11,"двенадцать" to 12,"пятнадцать" to 15,"двадцать" to 20,"тридцать" to 30,"сорок" to 40,"пятьдесят" to 50,"шестьдесят" to 60)
    private val numberWordPattern = numberWords.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private val duration = Regex("(?:^|\\s)(?:на\\s*)?(\\d{1,5}|(?:" + numberWordPattern + ")(?:\\s+(?:" + numberWordPattern + "))?)\\s*(секунд(?:у|ы|а)?|сек|с|минут(?:у|ы|а)?|мин|м|час(?:а|ов)?|ч)(?=$|\\s|[,.;!?])")
    private val idPattern = Regex("(?:номер|№|#)?\\s*(\\d{1,6})\\s*$")
    private fun parseAmount(raw: String): Int? {
        raw.toIntOrNull()?.let { return it }
        val words = raw.split(' ').filter { it.isNotBlank() }
        if (words.size == 1) return numberWords[words[0]]
        if (words.size == 2) {
            val tens = numberWords[words[0]] ?: return null
            val units = numberWords[words[1]] ?: return null
            if (tens >= 20 && tens % 10 == 0 && units in 1..9) return tens + units
        }
        return null
    }
    fun parse(text: String, presets: List<TimerPreset> = emptyList()): TimerCommand? {
        val value = text.lowercase().replace('ё','е').replace(Regex("[^\\p{L}\\p{N}#№\\s]")," ").replace(Regex("\\s+")," ").trim()
        fun target(): Long? = idPattern.find(value)?.groupValues?.get(1)?.toLongOrNull()
        if (value.startsWith("пауза") || value.startsWith("приостанови таймер") || value.startsWith("поставь таймер на паузу"))
            return TimerCommand.Pause(target())
        if (value.startsWith("продолжи") || value.startsWith("возобнови") || value.startsWith("запусти таймер снова"))
            return TimerCommand.Resume(target())
        if (value.startsWith("останови") || value.startsWith("отмени") || value.startsWith("сбрось") || value.startsWith("удали таймер"))
            return TimerCommand.Stop(target())
        if (listOf("сколько осталось","статус таймера","покажи таймер","покажи таймеры","покажи все таймеры","покажи список таймеров","список таймеров","открой таймеры","мои таймеры","таймеры").any { value.startsWith(it) })
            return TimerCommand.Status
        val start = listOf("запусти таймер","запустить таймер","поставь таймер","поставить таймер","включи таймер","включить таймер","старт таймер","начни таймер").any { value.startsWith(it) }
        val startVerb = listOf("запусти","запустить","поставь","поставить","включи","включить").any { value == it || value.startsWith(it + " ") }
        val match = duration.find(value)
        if (match != null && (value.contains("таймер") || start || startVerb)) {
            val raw = match.groupValues[1]
            val amount = parseAmount(raw) ?: return null
            val unit = match.groupValues[2]
            val multiplier = when { unit.startsWith("сек") || unit == "с" -> 1000L; unit.startsWith("мин") || unit == "м" -> 60000L; else -> 3600000L }
            val millis = amount * multiplier
            if (millis !in 1000L..86400000L) return null
            return TimerCommand.Start(millis, (raw + " " + unit).replaceFirstChar { it.uppercase() })
        }
        val preset = presets.firstOrNull { value.contains(it.title.lowercase()) }
        if (preset != null && (start || startVerb || value.contains("таймер"))) return TimerCommand.Start(preset.durationSeconds * 1000L, preset.title)
        if (start || startVerb) return if (presets.isEmpty()) TimerCommand.ShowPresets(emptyList()) else TimerCommand.Start(presets.first().durationSeconds * 1000L, presets.first().title)
        return null
    }
}
