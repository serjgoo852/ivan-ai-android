package com.ivan.ai.plugins.radio

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** In-process radio controls. Playback state is delivered directly by RadioPlaybackState. */
object RadioPluginBridge {
    const val ACTION_PLAY = "com.ivan.ai.radio.PLAY"
    const val ACTION_PAUSE = "com.ivan.ai.radio.PAUSE"
    const val ACTION_RESUME = "com.ivan.ai.radio.RESUME"
    const val ACTION_STOP = "com.ivan.ai.radio.STOP"
    const val ACTION_NEXT = "com.ivan.ai.radio.NEXT"
    const val ACTION_PREVIOUS = "com.ivan.ai.radio.PREVIOUS"
    const val EXTRA_NAME = "station_name"
    const val EXTRA_URL = "station_url"
    const val EXTRA_INDEX = "station_index"

    const val STATUS_CONNECTING = "Connecting"
    const val STATUS_BUFFERING = "Buffering"
    const val STATUS_PLAYING = "Playing"
    const val STATUS_ERROR = "Error"
    const val STATUS_PAUSED = "Paused"
    const val STATUS_STOPPED = "Stopped"

    fun send(
        context: Context,
        action: String,
        stationName: String? = null,
        stationUrl: String? = null,
        index: Int? = null
    ) {
        require(action in setOf(ACTION_PLAY, ACTION_PAUSE, ACTION_RESUME, ACTION_STOP, ACTION_NEXT, ACTION_PREVIOUS)) {
            "Неизвестная команда радио: $action"
        }
        val intent = Intent(context, RadioPlaybackService::class.java).setAction(action)
        stationName?.let { intent.putExtra(EXTRA_NAME, it) }
        stationUrl?.let { intent.putExtra(EXTRA_URL, it) }
        index?.let { intent.putExtra(EXTRA_INDEX, it) }
        if (action == ACTION_PLAY || action == ACTION_RESUME || action == ACTION_NEXT || action == ACTION_PREVIOUS) {
            ContextCompat.startForegroundService(context, intent)
        } else {
            context.startService(intent)
        }
    }
}
