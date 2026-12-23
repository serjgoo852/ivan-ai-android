package com.ivan.ai.plugins.converters

object ConverterEngine {
    /** Canonical base = value * factor + offset. */
    fun convert(value: Double, from: ConverterUnit, to: ConverterUnit): Double {
        require(value.isFinite()) { "Число должно быть конечным." }
        require(from.factor.isFinite() && from.factor > 0.0 && from.offset.isFinite()) {
            "Некорректные коэффициент или смещение исходной единицы."
        }
        require(to.factor.isFinite() && to.factor > 0.0 && to.offset.isFinite()) {
            "Некорректные коэффициент или смещение целевой единицы."
        }
        val base = value * from.factor + from.offset
        val result = (base - to.offset) / to.factor
        require(base.isFinite() && result.isFinite()) { "Результат преобразования выходит за допустимый диапазон." }
        return result
    }
}
