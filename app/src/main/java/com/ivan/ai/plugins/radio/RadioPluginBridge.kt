package com.ivan.ai.plugins.radio

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.IBinder
import androidx.core.content.ContextCompat

/** Signature-protected command IPC plus Binder callback status reads for the separately installed radio APK. */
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

    private const val MSG_GET_STATUS = 1
    private const val MSG_STATUS = 2
    private const val STATUS_QUERY_TIMEOUT_MS = 3_000L

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /**
     * Read persisted playback state through Binder. This must never start the service:
     * status polling is not a playback command and is safe while the host is backgrounded.
     */
    fun queryStatus(context: Context, onStatus: (String, String) -> Unit) {
        val appContext = context.applicationContext
        if (!isInstalled(appContext)) {
            onStatus(STATUS_ERROR, "Отдельный плагин радио не установлен.")
            return
        }

        var bound = false
        lateinit var connection: ServiceConnection
        val replyHandler = Handler(Looper.getMainLooper()) { message ->
            if (message.what != MSG_STATUS) return@Handler false
            onStatus(
                message.data.getString(EXTRA_STATUS) ?: STATUS_STOPPED,
                message.data.getString(EXTRA_DETAIL) ?: "Радио не запущено"
            )
            if (bound) {
                runCatching { appContext.unbindService(connection) }
                bound = false
            }
            true
        }
        val replyMessenger = Messenger(replyHandler)
        val timeout = Runnable {
            if (bound) {
                runCatching { appContext.unbindService(connection) }
                bound = false
                onStatus(STATUS_ERROR, "Таймаут ответа службы радио на запрос состояния.")
            }
        }

        connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (binder == null) {
                    if (bound) runCatching { appContext.unbindService(this) }
                    bound = false
                    onStatus(STATUS_ERROR, "Служба радио вернула пустое Binder-соединение.")
                    return
                }
                try {
                    Messenger(binder).send(Message.obtain(null, MSG_GET_STATUS).apply {
                        replyTo = replyMessenger
                    })
                } catch (error: RemoteException) {
                    if (bound) runCatching { appContext.unbindService(this) }
                    bound = false
                    onStatus(STATUS_ERROR, "Не удалось запросить состояние радио: ${error.localizedMessage ?: error.javaClass.simpleName}")
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (bound) {
                    runCatching { appContext.unbindService(this) }
                    bound = false
                }
                onStatus(STATUS_ERROR, "Соединение со службой радио потеряно.")
            }
        }

        bound = try {
            appContext.bindService(
                Intent().setComponent(ComponentName(PACKAGE, SERVICE)),
                connection,
                Context.BIND_AUTO_CREATE
            )
        } catch (error: Exception) {
            onStatus(STATUS_ERROR, "Не удалось подключиться к службе радио: ${error.localizedMessage ?: error.javaClass.simpleName}")
            false
        }
        if (!bound) {
            onStatus(STATUS_ERROR, "Android не разрешил подключиться к службе радио.")
            return
        }
        replyHandler.postDelayed(timeout, STATUS_QUERY_TIMEOUT_MS)
    }

    fun send(
        context: Context,
        action: String,
        stationName: String? = null,
        stationUrl: String? = null,
        index: Int? = null
    ) {
        require(action != ACTION_STATUS) { "Состояние радио запрашивается через bindService, не через startService." }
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
