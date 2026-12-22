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
        var value = text.trim().lowercase().replace(Regex("\\s+"), " ")
        if (value.isBlank()) return null
        // Assistant name is an address phrase, not a station name.
        value = value.replace(Regex("^(?:иван|ваня|иванчик)[,!:; ]+"), "").trim()
        if (value.isBlank()) return null

        if (Regex("^(выключи|останови|стоп)(\\s+радио)?[.! ]*$").matches(value) ||
            value in setOf("радио стоп", "остановить радио")) return RadioCommand.Stop
        if (Regex("^(пауза|приостанови)(\\s+радио)?[.! ]*$").matches(value)) return RadioCommand.Pause
        if (Regex("^(следующее|дальше|next)(\\s+радио)?[.! ]*$").matches(value)) return RadioCommand.Next
        if (Regex("^(предыдущее|назад|previous)(\\s+радио)?[.! ]*$").matches(value)) return RadioCommand.Previous
        if (Regex("^(включи|запусти|играй|play)(\\s+радио)?[.! ]*$").matches(value) ||
            value in setOf("радио", "включить радио")) return RadioCommand.Play()

        Regex("^радио\\s+(.+)$").matchEntire(value)?.let {
            val query = stripAssistantSuffix(it.groupValues[1].trim())
            return if (query.isBlank()) RadioCommand.Play() else RadioCommand.Play(query)
        }
        Regex("^(?:включи|запусти|поставь)\\s+(.+)$").matchEntire(value)?.let {
            var query = it.groupValues[1].trim()
            if (query.startsWith("радио ")) query = query.removePrefix("радио ").trim()
            query = stripAssistantSuffix(query)
            if (query.isBlank() || query in ASSISTANT_NAMES) return RadioCommand.Play()
            return RadioCommand.Play(query)
        }
        return null
    }

    private fun stripAssistantSuffix(query: String): String =
        query.replace(Regex("[, ]+(?:иван|ваня|иванчик)$"), "").trim()

    private val ASSISTANT_NAMES = setOf("иван", "ваня", "иванчик")
}
