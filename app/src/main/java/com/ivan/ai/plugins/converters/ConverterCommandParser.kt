package com.ivan.ai.plugins.converters

import java.util.Locale

object ConverterCommandParser {
    private val numberPattern = Regex("^([+-]?(?:\\d+(?:[.,]\\d*)?|[.,]\\d+))\\s+(.+)$")
    private val prefixPattern = Regex(
        "^(?:переведи(?:те)?|конвертируй(?:те)?|преобразуй(?:те)?|сколько\\s+будет)\\s+",
        RegexOption.IGNORE_CASE
    )
    private val separatorPattern = Regex("\\s+(?:в|во|->|→)\\s+")
    private val knownAliases = setOf(
        "мм", "миллиметр", "миллиметра", "миллиметров", "см", "сантиметр", "сантиметра",
        "м", "метр", "метра", "метров", "метры", "км", "километр", "километра", "километров", "километры",
        "дюйм", "дюйма", "дюймов", "фут", "фута", "футов", "футы", "ярд", "ярда", "ярдов",
        "ми", "миля", "мили", "миль", "мг", "миллиграмм", "г", "грамм", "грамма", "граммов",
        "кг", "килограмм", "килограмма", "килограммов", "килограммы", "т", "тонна", "тонны", "тонн",
        "унц", "унция", "унции", "унций", "фунт", "фунта", "фунтов", "фунты",
        "°c", "цельсий", "цельсия", "°f", "фаренгейт", "фаренгейта", "k", "кельвин", "кельвина",
        "мл", "миллилитр", "л", "литр", "литра", "литров", "м³", "кубический метр", "кубометр",
        "гал", "галлон", "галлона", "галлонов", "пинта", "пинты", "пинт",
        "см²", "квадратный сантиметр", "м²", "квадратный метр", "км²", "квадратный километр",
        "га", "гектар", "акр", "акра", "акров", "м/с", "метр в секунду", "метров в секунду",
        "км/ч", "километр в час", "километров в час", "километры в час", "миль/ч", "мили в час", "уз", "узел", "узлов",
        "мс", "миллисекунда", "с", "секунда", "секунды", "секунд", "сек", "мин", "минута", "минуты",
        "минут", "ч", "час", "часа", "часов", "сут", "сутки", "суток", "день", "дня", "неделя", "недели", "недель", "неделю", "дни", "week", "weeks",
        "б", "байт", "байта", "байтов", "кб", "килобайт", "килобайта", "килобайтов",
        "мб", "мегабайт", "мегабайта", "мегабайтов", "гб", "гигабайт", "гигабайта", "гигабайтов",
        "тб", "терабайт", "терабайта", "терабайтов", "киб", "кибибайт", "миб", "мебибайт",
        "гиб", "гибибайт", "тиб", "тебибайт"
    )

    fun parse(input: String, categories: List<ConverterCategory>): ConverterCommand? {
        val normalized = prefixPattern.replace(input.trim(), "").trim()
        val match = numberPattern.matchEntire(normalized) ?: return null
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        if (!value.isFinite()) return null
        val remainder = match.groupValues[2].trim()
        val matches = mutableListOf<ConverterCommand>()
        separatorPattern.findAll(remainder).forEach { separator ->
            val fromAlias = normalize(remainder.substring(0, separator.range.first))
            val toAlias = normalize(remainder.substring(separator.range.last + 1))
            categories.forEach { category ->
                val from = category.units.firstOrNull { aliases(it).contains(fromAlias) }
                val to = category.units.firstOrNull { aliases(it).contains(toAlias) }
                if (from != null && to != null) matches += ConverterCommand(category.id, value, from, to)
            }
        }
        return matches.distinctBy { Triple(it.categoryId, it.fromUnit.id, it.toUnit.id) }.singleOrNull()
    }

    fun looksLikeConversionRequest(input: String): Boolean {
        val normalized = prefixPattern.replace(input.trim(), "").trim()
        val match = numberPattern.matchEntire(normalized) ?: return false
        val remainder = match.groupValues[2]
        return separatorPattern.findAll(remainder).any { separator ->
            val from = normalize(remainder.substring(0, separator.range.first))
            val to = normalize(remainder.substring(separator.range.last + 1))
            from in knownAliases && to in knownAliases
        }
    }

    private fun aliases(unit: ConverterUnit): Set<String> =
        (unit.aliases + unit.symbol + unit.title + if (unit.id == "day") listOf("дни") else emptyList()).map(::normalize).filter { it.isNotBlank() }.toSet()

    private fun normalize(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
}
