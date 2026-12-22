package com.ivan.ai.plugins.radio

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Same-process observable playback state shared by RadioPlaybackService and RadioDialog.
 * No broadcasts, Binder status requests, polling, or response timeout are involved.
 */
object RadioPlaybackState {
    data class Snapshot(val state: String, val detail: String)

    @Volatile
    private var latest = Snapshot(RadioPluginBridge.STATUS_STOPPED, "Радио готово к запуску")

    private val listeners = CopyOnWriteArrayList<(Snapshot) -> Unit>()

    fun current(): Snapshot = latest

    fun subscribe(listener: (Snapshot) -> Unit): AutoCloseable {
        listeners.add(listener)
        listener(latest)
        return AutoCloseable { listeners.remove(listener) }
    }

    fun publish(state: String, detail: String) {
        val snapshot = Snapshot(state, detail)
        latest = snapshot
        listeners.forEach { callback -> runCatching { callback(snapshot) } }
    }
}
