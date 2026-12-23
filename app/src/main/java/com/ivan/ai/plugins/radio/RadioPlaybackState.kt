package com.ivan.ai.plugins.radio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One in-process source of truth shared by RadioDialog and the chat playback card. */
object RadioPlaybackState {
    data class Snapshot(val state: String, val detail: String, val stationName: String, val installed: Boolean = false)

    private val mutableState = MutableStateFlow(
        Snapshot(RadioPluginBridge.STATUS_STOPPED, "Радио готово к запуску", "")
    )
    val state: StateFlow<Snapshot> = mutableState.asStateFlow()

    fun current(): Snapshot = mutableState.value

    fun setInstalled(installed: Boolean) {
        mutableState.value = mutableState.value.copy(installed = installed)
    }

    fun publish(state: String, detail: String, stationName: String = mutableState.value.stationName) {
        mutableState.value = Snapshot(state, detail, stationName, mutableState.value.installed)
    }
}
