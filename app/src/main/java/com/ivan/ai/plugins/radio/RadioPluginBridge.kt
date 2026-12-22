package com.ivan.ai.plugins.radio

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import androidx.core.content.ContextCompat

/** Explicit signature-protected IPC contract for the separately installed radio APK. */
object RadioPluginBridge {
    const val PACKAGE = "com.ivan.ai.radio.plugin"
    const val SERVICE = "com.ivan.ai.radio.plugin.RadioPlaybackService"
    const val CONTROL_PERMISSION = "com.ivan.ai.radio.permission.CONTROL"
    const val ACTION_PLAY = "com.ivan.ai.radio.PLAY"
    const val ACTION_PAUSE = "com.ivan.ai.radio.PAUSE"
    const val ACTION_RESUME = "com.ivan.ai.radio.RESUME"
    const val ACTION_STOP = "com.ivan.ai.radio.STOP"
    const val ACTION_NEXT = "com.ivan.ai.radio.NEXT"
    const val ACTION_PREVIOUS = "com.ivan.ai.radio.PREVIOUS"
    const val ACTION_STATUS = "com.ivan.ai.radio.STATUS"
    const val ACTION_STATUS_QUERY = "com.ivan.ai.radio.STATUS_QUERY"
    const val EXTRA_NAME = "station_name"
    const val EXTRA_URL = "station_url"
    const val EXTRA_INDEX = "station_index"
    const val EXTRA_STATUS = "radio_status"
    const val EXTRA_DETAIL = "radio_detail"
    const val STATUS_CONNECTING = "Connecting"
    const val STATUS_BUFFERING = "Buffering"
    const val STATUS_PLAYING = "Playing"
    const val STATUS_ERROR = "Error"
    const val STATUS_PAUSED = "Paused"
    const val STATUS_STOPPED = "Stopped"

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    fun send(context: Context, action: String, stationName: String? = null, stationUrl: String? = null, index: Int? = null) {
        check(isInstalled(context)) { "Отдельный плагин радио не установлен. Установи Ivan-Radio-Plugin.apk." }
        val intent = Intent(action).setComponent(ComponentName(PACKAGE, SERVICE))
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
