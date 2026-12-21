package com.ivan.ai.plugins.radio

sealed class RadioCommand {
    data class Play(val stationQuery: String? = null) : RadioCommand()
    object Pause : RadioCommand()
    object Stop : RadioCommand()
    object Next : RadioCommand()
    object Previous : RadioCommand()
}

object RadioCommandParser {
    fun parse(text: String): RadioCommand? {
        val value = text.trim().lowercase().replace(Regex("\\s+"), " ")
        if (value.isBlank()) return null
        if (Regex("^(выключи|останови|стоп)(\\s+радио)?[.! ]*$").matches(value) || value in setOf("радио стоп", "остановить радио")) return RadioCommand.Stop
        if (Regex("^(пауза|приостанови)(\\s+радио)?[.! ]*$").matches(value)) return RadioCommand.Pause
        if (Regex("^(следующее|дальше|next)(\\s+радио)?[.! ]*$").matches(value)) return RadioCommand.Next
        if (Regex("^(предыдущее|назад|previous)(\\s+радио)?[.! ]*$").matches(value)) return RadioCommand.Previous
        if (Regex("^(включи|запусти|играй|play)(\\s+радио)?[.! ]*$").matches(value) || value in setOf("радио", "включить радио")) return RadioCommand.Play()
        Regex("^радио\\s+(.+)$").matchEntire(value)?.let { return RadioCommand.Play(it.groupValues[1].trim()) }
        Regex("^(?:включи|запусти|поставь)\\s+(.+)$").matchEntire(value)?.let {
            val name = it.groupValues[1].removePrefix("радио ").trim()
            if (name.isNotBlank() && name != "радио") return RadioCommand.Play(name)
        }
        return null
    }
}
