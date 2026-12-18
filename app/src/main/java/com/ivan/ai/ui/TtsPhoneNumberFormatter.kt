package com.ivan.ai.ui

/**
 * Speech-only formatter for Russian phone numbers.
 *
 * Digits are spoken individually inside short groups so Android TTS does not
 * interpret an entire phone number as one large cardinal number.
 */
internal object TtsPhoneNumberFormatter {
    private val candidate = Regex(
        "(?<![\\p{L}\\d])(?:(\\+7|7|8)[\\s().-]*)?(\\d{3})[\\s().-]*(\\d{3})[\\s.-]*(\\d{2})[\\s.-]*(\\d{2})(?!\\d)"
    )
    private val digitWords = arrayOf(
        "ноль", "один", "два", "три", "четыре",
        "пять", "шесть", "семь", "восемь", "девять"
    )

    fun format(source: String): String = candidate.replace(source) { match ->
        val prefix = when (match.groupValues[1]) {
            "+7" -> "плюс семь"
            "7" -> "семь"
            "8" -> "восемь"
            else -> null
        }
        val groups = (2..5).map { index ->
            match.groupValues[index].map { digit -> digitWords[digit.digitToInt()] }
                .joinToString(" ")
        }
        (listOfNotNull(prefix) + groups).joinToString(", ")
    }
}
