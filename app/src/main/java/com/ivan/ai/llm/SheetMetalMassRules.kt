package com.ivan.ai.llm

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/** Deterministic steel-sheet mass calculation; dimensions are converted to metres first. */
internal object SheetMetalMassRules {
    private val sheetPattern = Regex("""(?iu)лист\p{L}*|sheet""")
    private val materialPattern = Regex(
        """(?iu)(?:металл\p{L}*|стал\p{L}*|steel|metal|алюмини\p{L}*|мед\p{L}*|латун\p{L}*|титан\p{L}*|свинц\p{L}*|нержав\p{L}*|alumin\p{L}*|copper|brass|titanium|lead)"""
    )
    private val massIntentPattern = Regex(
        """(?iu)(?:вес\p{L}*|масса\p{L}*|сколько\s+весит|сколько\s+будет\s+весить|рассчита\p{L}*|посчита\p{L}*|вычисли\p{L}*|calculate|weight|mass)"""
    )
    private val dimensionPattern = Regex(
        """(?iu)(\d+(?:[.,]\d+)?)\s*(мм|mm|см|cm|м|m)?\s*(?:[×xх*]|на)\s*(\d+(?:[.,]\d+)?)\s*(мм|mm|см|cm|м|m)\b"""
    )
    private val thicknessPattern = Regex(
        """(?iu)(?:толщин\p{L}*|при|thickness)\s*[:=]?\s*(\d+(?:[.,]\d+)?)\s*(мм|mm|см|cm|м|m)\b"""
    )
    private val densityPattern = Regex(
        """(?iu)(?:плотност\p{L}*(?:\s+(?:стали|металла|материала))?|density)\s*[:=]?\s*(?:около\s+|примерно\s+|about\s+)?(\d+(?:[.,]\d+)?)\s*(?:кг\s*/\s*м[³3]|kg\s*/\s*m[³3])"""
    )
    private val nonSteelPattern = Regex(
        """(?iu)(?:алюмини\p{L}*|мед\p{L}*|латун\p{L}*|титан\p{L}*|свинц\p{L}*|alumin\p{L}*|copper|brass|titanium|lead)"""
    )
    private val defaultSteelDensity = BigDecimal("7850")

    private data class Dimensions(val lengthMeters: BigDecimal, val widthMeters: BigDecimal)

    fun answerFor(prompt: String): String? {
        if (!sheetPattern.containsMatchIn(prompt) ||
            !materialPattern.containsMatchIn(prompt) ||
            !massIntentPattern.containsMatchIn(prompt)
        ) return null

        val dimensionMatch = dimensionPattern.find(prompt)
            ?: return "Для расчёта массы листа укажите длину и ширину с единицами измерения (мм, см или м)."
        val lengthUnit = dimensionMatch.groupValues[2].ifBlank { dimensionMatch.groupValues[4] }
        val widthUnit = dimensionMatch.groupValues[4]
        val dimensions = runCatching {
            Dimensions(
                toMeters(decimal(dimensionMatch.groupValues[1]), lengthUnit),
                toMeters(decimal(dimensionMatch.groupValues[3]), widthUnit)
            )
        }.getOrNull() ?: return "Проверьте длину и ширину: укажите положительные размеры и единицы мм, см или м."
        if (dimensions.lengthMeters.signum() <= 0 || dimensions.widthMeters.signum() <= 0) {
            return "Проверьте длину и ширину: размеры должны быть больше нуля."
        }

        val thicknessMatch = thicknessPattern.find(prompt)
            ?: return "Укажите толщину листа с единицей измерения, например 0,1 мм."
        val thickness = runCatching {
            toMeters(decimal(thicknessMatch.groupValues[1]), thicknessMatch.groupValues[2])
        }.getOrNull() ?: return "Проверьте толщину: укажите положительное значение в мм, см или м."
        if (thickness.signum() <= 0) return "Проверьте толщину: значение должно быть больше нуля."

        val densityMatch = densityPattern.find(prompt)
        if (densityMatch == null && nonSteelPattern.containsMatchIn(prompt)) {
            return "Укажите плотность этого материала в кг/м³. Значение 7850 кг/м³ используется по умолчанию только для стали."
        }
        val density = if (densityMatch == null) {
            defaultSteelDensity
        } else {
            runCatching { decimal(densityMatch.groupValues[1]) }.getOrNull()
                ?: return "Плотность должна быть положительным числом в кг/м³."
        }
        if (density.signum() <= 0) return "Плотность должна быть положительным числом в кг/м³."

        val volume = dimensions.lengthMeters.multiply(dimensions.widthMeters).multiply(thickness)
        val mass = volume.multiply(density)
        if (volume.signum() <= 0 || mass.signum() <= 0) {
            return "Не удалось получить положительный объём и массу. Проверьте единицы измерения."
        }
        val checkedDensity = mass.divide(volume)
        require(checkedDensity.compareTo(density) == 0) {
            "Проверка объём × плотность не совпала с расчётной массой."
        }

        val densityLabel = if (densityMatch == null) "Плотность стали по умолчанию" else "Заданная плотность материала"
        return buildString {
            append("Масса листа: ")
            append(format(mass, 2))
            append(" кг.\n")
            append("Размеры в метрах: ")
            append(format(dimensions.lengthMeters, 9))
            append(" м × ")
            append(format(dimensions.widthMeters, 9))
            append(" м; толщина: ")
            append(format(thickness, 9))
            append(" м.\n")
            append("Объём: ")
            append(format(volume, 9))
            append(" м³.\n")
            append(densityLabel)
            append(": ")
            append(format(density, 2))
            append(" кг/м³.\n")
            append("Проверка порядка величины: ")
            append(format(volume, 9))
            append(" м³ × ")
            append(format(density, 2))
            append(" кг/м³ = ")
            append(format(mass, 6))
            append(" кг; итог: ")
            append(format(mass, 2))
            append(" кг.")
        }
    }

    private fun decimal(raw: String): BigDecimal =
        BigDecimal(raw.replace(',', '.')).also { require(it.signum() > 0) }

    private fun toMeters(value: BigDecimal, unit: String): BigDecimal {
        val factor = when (unit.lowercase(Locale.ROOT)) {
            "мм", "mm" -> BigDecimal("0.001")
            "см", "cm" -> BigDecimal("0.01")
            "м", "m" -> BigDecimal.ONE
            else -> error("Неизвестная единица длины.")
        }
        return value.multiply(factor)
    }

    private fun format(value: BigDecimal, scale: Int): String =
        value.setScale(scale, RoundingMode.HALF_UP).stripTrailingZeros()
            .toPlainString().replace('.', ',')
}
