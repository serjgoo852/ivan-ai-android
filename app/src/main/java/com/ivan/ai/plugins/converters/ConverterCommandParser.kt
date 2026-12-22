package com.ivan.ai.plugins.converters

import java.util.Locale

object ConverterCommandParser {
    private val commandPattern = Regex(
        "^([+-]?(?:\\d+(?:[.,]\\d*)?|[.,]\\d+))\\s+(.+?)\\s+(?:в|во|->|→)\\s+(.+)$",
        RegexOption.IGNORE_CASE
    )
    private val prefixPattern = Regex(
        "^(?:переведи(?:те)?|конвертируй(?:те)?|преобразуй(?:те)?|сколько\\s+будет)\\s+",
        RegexOption.IGNORE_CASE
    )

    fun parse(input: String, categories: List<ConverterCategory>): ConverterCommand? {
        val normalized = prefixPattern.replace(input.trim(), "").trim()
        val match = commandPattern.matchEntire(normalized) ?: return null
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        if (!value.isFinite()) return null
        val fromAlias = normalize(match.groupValues[2])
        val toAlias = normalize(match.groupValues[3])
        val matches = categories.mapNotNull { category ->
            val from = category.units.firstOrNull { aliases(it).contains(fromAlias) }
            val to = category.units.firstOrNull { aliases(it).contains(toAlias) }
            if (from != null && to != null) ConverterCommand(category.id, value, from, to) else null
        }
        return matches.singleOrNull()
    }

    fun looksLikeConversionRequest(input: String): Boolean =
        commandPattern.matches(prefixPattern.replace(input.trim(), ""))

    private fun aliases(unit: ConverterUnit): Set<String> =
        (unit.aliases + unit.symbol + unit.title).map(::normalize).filter { it.isNotBlank() }.toSet()

    private fun normalize(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
}
