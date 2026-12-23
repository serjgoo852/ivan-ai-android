package com.ivan.ai.plugins.converters

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Locale-independent, precision-preserving display for conversion results. */
object ConverterFormatter {
    private val context = MathContext(12, RoundingMode.HALF_UP)

    fun format(value: Double): String {
        require(value.isFinite()) { "Результат должен быть конечным числом." }
        return BigDecimal.valueOf(value)
            .round(context)
            .stripTrailingZeros()
            .toPlainString()
            .replace('.', ',')
    }
}
