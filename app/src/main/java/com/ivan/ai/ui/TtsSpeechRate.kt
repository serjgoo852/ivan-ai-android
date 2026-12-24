package com.ivan.ai.ui

/** Safe Android TTS speech-rate range. */
object TtsSpeechRate {
    const val MIN = 0.85f
    const val MAX = 1.15f
    const val DEFAULT = 1.0f

    fun normalize(value: Float): Float = when {
        value.isNaN() || value.isInfinite() -> DEFAULT
        else -> value.coerceIn(MIN, MAX)
    }

    const val MIN_PROGRESS = 85
    const val MAX_PROGRESS = 115
}
