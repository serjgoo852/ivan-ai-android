package com.ivan.ai.ui

object TtsPitch {
    const val MIN_PROGRESS = 75
    const val MAX_PROGRESS = 125
    const val DEFAULT = 1.0f

    fun normalize(value: Float): Float =
        if (value.isNaN()) DEFAULT else value.coerceIn(0.75f, 1.25f)
}
