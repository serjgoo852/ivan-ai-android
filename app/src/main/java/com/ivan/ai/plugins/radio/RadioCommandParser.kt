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
        value = value.replace(Regex("^(?:иван|ваня|иванчик)[,!:; ]+"), "").trim()
        value = value.replace(Regex("[.!?…]+$"), "").trim()
        if (value.isBlank()) return null

        if (Regex("^(выключи|останови|стоп)(\\s+радио)?$").matches(value) ||
            value in setOf("радио стоп", "остановить радио", "стоп радио")) return RadioCommand.Stop
        if (Regex("^(пауза|приостанови)(\\s+радио)?$").matches(value)) return RadioCommand.Pause
        if (Regex("^(следующее|дальше|next)(\\s+радио)?$").matches(value) || value == "следующее радио") return RadioCommand.Next
        if (Regex("^(предыдущее|назад|previous)(\\s+радио)?$").matches(value)) return RadioCommand.Previous

        // Explicit radio intent is parsed before generic "включи <что-либо>" wording.
        Regex("^(?:включи|включай|подключи|подключай|запусти|поставь|играй|play)\\s+радио(?:\\s+(.+))?$").matchEntire(value)?.let {
            val query = it.groupValues.getOrNull(1)?.trim().orEmpty()
            if (query.isBlank()) return RadioCommand.Play()
            if (query.matches(Regex("\\d+"))) return null // Numeric station indexes are not commands.
            return RadioCommand.Play(query)
        }
        if (value in setOf("радио", "включить радио", "включи радио", "запусти радио")) return RadioCommand.Play()

        Regex("^радио\\s+(.+)$").matchEntire(value)?.let {
            val query = it.groupValues[1].trim()
            if (query.matches(Regex("\\d+"))) return null
            return if (query.isBlank()) RadioCommand.Play() else RadioCommand.Play(query)
        }
        Regex("^(?:включи|включай|подключи|подключай|запусти|поставь)\\s+(.+)$").matchEntire(value)?.let {
            var query = it.groupValues[1].trim()
            if (query.startsWith("радио ")) query = query.removePrefix("радио ").trim()
            if (query.isBlank()) return RadioCommand.Play()
            if (query.matches(Regex("\\d+"))) return null
            return RadioCommand.Play(query)
        }
        return null
    }
}
