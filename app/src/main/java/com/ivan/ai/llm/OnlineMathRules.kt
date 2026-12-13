package com.ivan.ai.llm

import java.math.BigDecimal
import java.math.MathContext

/** Deterministic arithmetic for short user-entered expressions; no Android/model APIs. */
internal object OnlineMathRules {
    private val commandPrefix = Regex(
        """(?iu)^\s*(?:(?:сколько\s+будет|посчитай|вычисли|реши|рассчитай|сдача|остаток)\s*[:=]?\s*)"""
    )
    private val allowedExpression = Regex("""[0-9\s()+\-*/.,]+""")
    private val shortAnswerSuffix = Regex(
        """(?iu)^(.*?)[?!.]?\s+(?:ответь\s+коротко|коротко)[.!?]?\s*$"""
    )

    private fun extractExpression(prompt: String): String? {
        val withoutCommand = commandPrefix.replace(prompt.trim(), "")
        val withoutSuffix = shortAnswerSuffix.matchEntire(withoutCommand)?.groupValues?.get(1)
            ?: withoutCommand
        val expression = withoutSuffix.trim().trimEnd('?', '!', ';', ':').trim()
        return expression.takeIf { it.isNotEmpty() && allowedExpression.matches(it) }
    }

    fun evaluateRequest(prompt: String): String? {
        val expression = extractExpression(prompt) ?: return null
        if (!expression.any { it in "+-*/" }) return null
        val value = runCatching { Parser(expression).parse() }.getOrNull() ?: return null
        val normalized = value.stripTrailingZeros()
        return if (normalized.compareTo(BigDecimal.ZERO) == 0) "0" else normalized.toPlainString()
    }

    fun trustedContext(prompt: String): String? {
        val expression = extractExpression(prompt) ?: return null
        val answer = evaluateRequest(prompt) ?: return null
        return "ДЕТЕРМИНИРОВАННЫЙ МАТЕМАТИЧЕСКИЙ РЕЗУЛЬТАТ: $expression = $answer. " +
            "Вычисление выполнено программно. Не пересчитывай его и не заменяй другим числом. " +
            "Дай пользователю короткий прямой ответ."
    }

    private class Parser(private val source: String) {
        private var position = 0

        fun parse(): BigDecimal {
            val result = expression()
            skipSpaces()
            require(position == source.length)
            return result
        }

        private fun expression(): BigDecimal {
            var value = term()
            while (true) {
                skipSpaces()
                value = when {
                    consume('+') -> value.add(term(), MathContext.DECIMAL128)
                    consume('-') -> value.subtract(term(), MathContext.DECIMAL128)
                    else -> return value
                }
            }
        }

        private fun term(): BigDecimal {
            var value = factor()
            while (true) {
                skipSpaces()
                value = when {
                    consume('*') -> value.multiply(factor(), MathContext.DECIMAL128)
                    consume('/') -> {
                        val divisor = factor()
                        require(divisor.compareTo(BigDecimal.ZERO) != 0)
                        value.divide(divisor, MathContext.DECIMAL128)
                    }
                    else -> return value
                }
            }
        }

        private fun factor(): BigDecimal {
            skipSpaces()
            if (consume('+')) return factor()
            if (consume('-')) return factor().negate()
            if (consume('(')) {
                val value = expression()
                skipSpaces()
                require(consume(')'))
                return value
            }
            val start = position
            while (position < source.length &&
                (source[position].isDigit() || source[position] == '.' || source[position] == ',')
            ) position++
            require(position > start)
            val token = source.substring(start, position).replace(',', '.')
            require(token.count { it == '.' } <= 1)
            return BigDecimal(token)
        }

        private fun consume(char: Char): Boolean {
            if (position < source.length && source[position] == char) {
                position++
                return true
            }
            return false
        }

        private fun skipSpaces() {
            while (position < source.length && source[position].isWhitespace()) position++
        }
    }
}
