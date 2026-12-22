package com.ivan.ai.plugins.timers

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TimerSnapshot(
    val label: String,
    val remainingMillis: Long,
    val isPaused: Boolean,
    val endAtEpochMillis: Long
)

object TimerStateFlow {
    private val mutable = MutableStateFlow<TimerSnapshot?>(null)
    val state: StateFlow<TimerSnapshot?> = mutable.asStateFlow()
    internal fun publish(snapshot: TimerSnapshot?) { mutable.value = snapshot }
}
