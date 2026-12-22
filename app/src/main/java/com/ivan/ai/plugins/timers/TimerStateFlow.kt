package com.ivan.ai.plugins.timers

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TimerSnapshot(
    val id: Long,
    val label: String,
    val remainingMillis: Long,
    val isPaused: Boolean,
    val endAtEpochMillis: Long
)

object TimerStateFlow {
    private val mutable = MutableStateFlow<List<TimerSnapshot>>(emptyList())
    private val legacy = MutableStateFlow<TimerSnapshot?>(null)
    val timers: StateFlow<List<TimerSnapshot>> = mutable.asStateFlow()
    val state: StateFlow<TimerSnapshot?> = legacy.asStateFlow()
    internal fun publish(snapshots: List<TimerSnapshot>) {
        mutable.value = snapshots
        legacy.value = snapshots.firstOrNull()
    }
}
