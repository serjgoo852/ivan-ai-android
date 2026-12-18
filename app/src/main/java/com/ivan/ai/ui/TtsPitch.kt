package com.ivan.ai.ui

object TtsPitch {
    const val MIN_PROGRESS = 50
    const val MAX_PROGRESS = 150
    const val DEFAULT = 1.0f

    fun normalize(value: Float): Float =
        if (value.isNaN()) DEFAULT else value.coerceIn(0.50f, 1.50f)
}
