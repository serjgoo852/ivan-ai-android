package com.ivan.ai.plugins.radio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.ivan.ai.MainActivity
import com.ivan.ai.R

class RadioPlaybackService : Service() {
    private var player: MediaPlayer? = null
    private var stationName = ""
    private var stationUrl = ""
    private var focusRequest: AudioFocusRequest? = null
    private var retryCount = 0
    private var prepared = false
    private var userPaused = false
    private val handler = Handler(Looper.getMainLooper())
    private val audioManager by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private val timeout = Runnable { failOrRetry("Таймаут: поток не начал воспроизведение за 20 секунд") }
    private val retry = Runnable { Log.w(TAG, "Retrying stream attempt=${retryCount + 1}"); startPlaybackAttempt() }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Интернет-радио", NotificationManager.IMPORTANCE_LOW)
        )
        Log.i(TAG, "Radio service created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                stationName = intent.getStringExtra(EXTRA_NAME).orEmpty()
                stationUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
                if (stationName.isBlank() || !RadioStation.isValidStreamUrl(stationUrl)) {
                    publish(STATUS_ERROR, "Некорректная HTTPS-ссылка станции")
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                retryCount = 0
                userPaused = false
                val index = RadioStationStore(this).all().indexOfFirst { it.streamUrl == stationUrl }
                if (index >= 0) RadioStationStore(this).setCurrentIndex(index)
                startForeground(NOTIFICATION_ID, notification("Connecting · $stationName", false))
                publish(STATUS_CONNECTING, "Подключение к $stationName")
                startPlaybackAttempt()
            }
            ACTION_PAUSE -> {
                userPaused = true
                handler.removeCallbacks(timeout); handler.removeCallbacks(retry)
                runCatching { player?.pause() }
                publish(STATUS_PAUSED, "Пауза")
            }
            ACTION_RESUME -> {
                userPaused = false
                if (prepared && player != null) {
                    runCatching { player?.start() }.onSuccess { publish(STATUS_PLAYING, "В эфире: $stationName") }
                        .onFailure { failOrRetry("Не удалось возобновить: ${it.message}") }
                } else startPlaybackAttempt()
            }
            ACTION_STOP -> {
                publish(STATUS_STOPPED, "Радио остановлено")
                stopPlayback()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
            }
            ACTION_NEXT, ACTION_PREVIOUS -> {
                val stations = RadioStationStore(this).all()
                if (stations.isEmpty()) { publish(STATUS_ERROR, "Список станций пуст"); return START_NOT_STICKY }
                val current = intent.getIntExtra(EXTRA_INDEX, RadioStationStore(this).currentIndex())
                    .coerceIn(0, stations.lastIndex)
                val index = if (intent.action == ACTION_NEXT) (current + 1) % stations.size
                    else (current - 1 + stations.size) % stations.size
                val station = stations[index]
                RadioStationStore(this).setCurrentIndex(index)
                stationName = station.name; stationUrl = station.streamUrl
                retryCount = 0; userPaused = false
                publish(STATUS_CONNECTING, "Подключение к $stationName")
                startForeground(NOTIFICATION_ID, notification("Connecting · $stationName", false))
                startPlaybackAttempt()
            }
        }
        return START_NOT_STICKY
    }

    private fun startPlaybackAttempt() {
        if (userPaused || stationUrl.isBlank()) return
        handler.removeCallbacks(timeout)
        releasePlayerOnly()
        publish(if (retryCount == 0) STATUS_CONNECTING else STATUS_BUFFERING,
            if (retryCount == 0) "Подключение к $stationName" else "Повтор ${retryCount}/3: $stationName")
        if (!requestFocus()) {
            failOrRetry("Android не выдал AudioFocus (другое приложение удерживает звук)")
            return
        }
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        try {
            val next = MediaPlayer()
            player = next
            next.setAudioAttributes(attributes)
            next.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            next.setOnInfoListener { _, what, extra ->
                Log.i(TAG, "MediaPlayer info what=$what extra=$extra")
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) publish(STATUS_BUFFERING, "Буферизация потока")
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) publish(STATUS_CONNECTING, "Буферизация завершена")
                true
            }
            next.setOnPreparedListener { mp ->
                if (mp !== player || userPaused) return@setOnPreparedListener
                prepared = true
                handler.removeCallbacks(timeout)
                try {
                    mp.start()
                    retryCount = 0
                    Log.i(TAG, "PLAYING station=$stationName urlHost=${runCatching { java.net.URL(stationUrl).host }.getOrDefault("?")}")
                    publish(STATUS_PLAYING, "В эфире: $stationName")
                } catch (e: Exception) { failOrRetry("Ошибка запуска аудио: ${e.message}") }
            }
            next.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "MediaPlayer error what=$what extra=$extra station=$stationName")
                failOrRetry("Ошибка потока MediaPlayer ($what/$extra)")
                true
            }
            next.setDataSource(stationUrl)
            publish(STATUS_BUFFERING, "Ожидание данных потока: $stationName")
            handler.postDelayed(timeout, PREPARE_TIMEOUT_MS)
            next.prepareAsync()
            Log.i(TAG, "prepareAsync started station=$stationName attempt=${retryCount + 1}")
        } catch (e: Exception) {
            Log.e(TAG, "Stream setup exception", e)
            failOrRetry("Не удалось открыть поток: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    private fun requestFocus(): Boolean {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        val listener = AudioManager.OnAudioFocusChangeListener { change ->
            Log.i(TAG, "AudioFocus change=$change")
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    player?.setVolume(1f, 1f)
                    if (!userPaused && prepared && player?.isPlaying == false) runCatching { player?.start() }
                }
                AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    runCatching { player?.pause() }
                    publish(STATUS_PAUSED, "Пауза: Android передал аудиофокус другому приложению")
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player?.setVolume(0.25f, 0.25f)
            }
        }
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes).setOnAudioFocusChangeListener(listener).setWillPauseWhenDucked(false).build()
            focusRequest = request
            audioManager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
        Log.i(TAG, "AudioFocus request result=$result")
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun failOrRetry(reason: String) {
        handler.removeCallbacks(timeout)
        releasePlayerOnly()
        if (userPaused) return
        if (retryCount < MAX_RETRIES) {
            retryCount++
            val delay = RETRY_DELAY_MS * retryCount
            Log.w(TAG, "Stream failure: $reason; retry=$retryCount in ${delay}ms")
            publish(STATUS_BUFFERING, "$reason. Повтор через ${delay / 1000} сек.")
            handler.removeCallbacks(retry)
            handler.postDelayed(retry, delay)
        } else {
            Log.e(TAG, "Stream failed permanently: $reason")
            publish(STATUS_ERROR, reason)
            updateNotification("Error · $reason", false)
        }
    }

    private fun publish(state: String, detail: String) {
        Log.i(TAG, "state=$state detail=$detail")
        getSharedPreferences(STATUS_PREFS, MODE_PRIVATE).edit().putString(KEY_STATE, state).putString(KEY_DETAIL, detail).apply()
        updateNotification("$state · $detail", state == STATUS_PLAYING)
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName)
            .putExtra(EXTRA_STATUS, state).putExtra(EXTRA_DETAIL, detail))
    }

    private fun updateNotification(text: String, playing: Boolean) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text, playing))
    }

    private fun notification(status: String, playing: Boolean): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID).setSmallIcon(R.drawable.ic_notification_ivan)
            .setContentTitle("Ivan AI · Радио").setContentText(status).setContentIntent(open)
            .setOnlyAlertOnce(true).setOngoing(playing || status.startsWith("Connecting"))
            .addAction(0, if (playing) "Пауза" else "Продолжить",
                serviceAction(if (playing) ACTION_PAUSE else ACTION_RESUME, 1))
            .addAction(0, "Остановить", serviceAction(ACTION_STOP, 2)).build()
    }

    private fun serviceAction(action: String, request: Int) = PendingIntent.getService(this, request,
        Intent(this, RadioPlaybackService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun releasePlayerOnly() {
        handler.removeCallbacks(timeout)
        prepared = false
        runCatching { player?.setOnPreparedListener(null); player?.setOnErrorListener(null); player?.reset() }
        runCatching { player?.release() }
        player = null
    }

    private fun stopPlayback() {
        handler.removeCallbacks(timeout); handler.removeCallbacks(retry)
        releasePlayerOnly()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(null)
        }
    }

    override fun onDestroy() {
        stopPlayback()
        Log.i(TAG, "Radio service destroyed")
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "IvanRadio"
        private const val CHANNEL_ID = "ivan_radio_playback"
        private const val NOTIFICATION_ID = 8214
        private const val MAX_RETRIES = 3
        private const val RETRY_DELAY_MS = 1_500L
        private const val PREPARE_TIMEOUT_MS = 20_000L
        const val STATUS_PREFS = "ivan_radio_runtime_status"
        const val KEY_STATE = "state"
        const val KEY_DETAIL = "detail"
        const val STATUS_CONNECTING = "Connecting"
        const val STATUS_BUFFERING = "Buffering"
        const val STATUS_PLAYING = "Playing"
        const val STATUS_ERROR = "Error"
        const val STATUS_PAUSED = "Paused"
        const val STATUS_STOPPED = "Stopped"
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
    }
}
