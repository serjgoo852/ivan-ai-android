package com.ivan.ai.radio.plugin

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.PowerManager
import java.util.concurrent.Executors
import android.util.Log
import androidx.core.app.NotificationCompat

class RadioPlaybackService : Service() {
    private var player: MediaPlayer? = null
    private var stationName = ""
    private var stationUrl = ""
    private var focusRequest: AudioFocusRequest? = null
    private var retryCount = 0
    private var prepared = false
    private var userPaused = false
    private var focusPaused = false
    private var foregroundStarted = false
    private var playbackAttemptId = 0L
    private val resolverExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Ivan-Radio-StreamResolver").apply { isDaemon = true }
    }
    private val handler = Handler(Looper.getMainLooper())
    private val statusMessenger by lazy {
        Messenger(Handler(Looper.getMainLooper(), Handler.Callback { message ->
            if (message.what != MSG_GET_STATUS) return@Callback false
            val prefs = getSharedPreferences(STATUS_PREFS, MODE_PRIVATE)
            val reply = Message.obtain(null, MSG_STATUS).apply {
                data = Bundle().apply {
                    putString(EXTRA_STATUS, prefs.getString(KEY_STATE, STATUS_STOPPED) ?: STATUS_STOPPED)
                    putString(EXTRA_DETAIL, prefs.getString(KEY_DETAIL, "Радио не запущено") ?: "Радио не запущено")
                }
            }
            try {
                message.replyTo?.send(reply)
            } catch (error: RemoteException) {
                Log.w(TAG, "Status reply failed", error)
            }
            true
        }))
    }
    private val audioManager by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private var timeoutAttemptId = 0L
    private val timeout = Runnable {
        if (timeoutAttemptId == playbackAttemptId && !userPaused) {
            Log.e(TAG, "PLAYBACK_TIMEOUT station=$stationName attempt=$timeoutAttemptId timeoutMs=$PREPARE_TIMEOUT_MS")
            failOrRetry("PLAYBACK_TIMEOUT: сервер не подготовил аудиопоток за ${PREPARE_TIMEOUT_MS / 1000} сек. Плеер сброшен; выполняется повтор.")
        }
    }
    private val retry = Runnable {
        Log.w(TAG, "Retrying stream attempt=${retryCount + 1}/${MAX_RETRIES}")
        startPlaybackAttempt()
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        Log.i(TAG, "AudioFocus change=$change")
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                player?.setVolume(1f, 1f)
                if (focusPaused && !userPaused && prepared) {
                    focusPaused = false
                    runCatching { player?.start() }
                        .onSuccess { publish(STATUS_PLAYING, "Воспроизведение возобновлено: $stationName") }
                        .onFailure { failOrRetry("Не удалось возобновить звук после AudioFocus: ${it.localizedMessage}") }
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                focusPaused = true
                runCatching { player?.pause() }
                publish(STATUS_PAUSED, "Пауза: Android временно передал аудиофокус другому приложению")
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                focusPaused = false
                runCatching { player?.pause() }
                publish(STATUS_PAUSED, "Пауза: другое приложение получило аудиофокус")
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                player?.setVolume(0.20f, 0.20f)
                Log.i(TAG, "AudioFocus duck: volume=0.20")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Интернет-радио", NotificationManager.IMPORTANCE_LOW)
        )
        Log.i(TAG, "Radio service created; sdk=${Build.VERSION.SDK_INT}")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "onStartCommand action=${intent?.action ?: "null"} startId=$startId")
        when (intent?.action) {
            ACTION_PLAY -> {
                stationName = intent.getStringExtra(EXTRA_NAME).orEmpty()
                stationUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
                if (stationName.isBlank() || !RadioStation.isValidStreamUrl(stationUrl)) {
                    publish(STATUS_ERROR, "Некорректная станция: требуется название и HTTPS URL аудиопотока")
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                if (!ensureForeground("Connecting · $stationName")) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                retryCount = 0
                userPaused = false
                focusPaused = false
                val stationStore = RadioStationStore(this)
                var index = stationStore.all().indexOfFirst { it.streamUrl == stationUrl }
                if (index < 0) {
                    runCatching { stationStore.add(stationName, stationUrl) }
                    index = stationStore.all().indexOfFirst { it.streamUrl == stationUrl }
                }
                if (index >= 0) stationStore.setCurrentIndex(index)
                publish(STATUS_CONNECTING, "Подключение к $stationName")
                startPlaybackAttempt()
            }
            ACTION_PAUSE -> {
                playbackAttemptId++
                if (stationUrl.isBlank() && player == null) {
                    publish(STATUS_STOPPED, "Радио не запущено")
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                userPaused = true
                focusPaused = false
                handler.removeCallbacks(timeout)
                handler.removeCallbacks(retry)
                runCatching { player?.pause() }
                abandonAudioFocus()
                publish(STATUS_PAUSED, "Пауза")
            }
            ACTION_RESUME -> {
                userPaused = false
                focusPaused = false
                if (stationUrl.isBlank()) {
                    val stations = RadioStationStore(this).all()
                    val station = stations.getOrNull(RadioStationStore(this).currentIndex())
                    if (station != null) {
                        stationName = station.name
                        stationUrl = station.streamUrl
                    }
                }
                if (prepared && player != null) {
                    if (!requestFocus()) {
                        publish(STATUS_ERROR, "Не удалось возобновить: Android не выдал AudioFocus")
                    } else {
                        runCatching { player?.start() }
                            .onSuccess { publish(STATUS_PLAYING, "Воспроизведение: $stationName") }
                            .onFailure { failOrRetry("Не удалось возобновить поток: ${it.localizedMessage}") }
                    }
                } else {
                    retryCount = 0
                    startPlaybackAttempt()
                }
            }
            ACTION_STOP -> {
                publish(STATUS_STOPPED, "Радио остановлено")
                stopPlayback()
                stopForeground(STOP_FOREGROUND_REMOVE)
                foregroundStarted = false
                stopSelf(startId)
            }
            ACTION_NEXT, ACTION_PREVIOUS -> {
                val stations = RadioStationStore(this).all()
                if (stations.isEmpty()) {
                    publish(STATUS_ERROR, "Список станций пуст. Открой каталог радио.")
                    return START_NOT_STICKY
                }
                if (!ensureForeground("Connecting · переключение станции")) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                val current = intent.getIntExtra(EXTRA_INDEX, RadioStationStore(this).currentIndex())
                    .coerceIn(0, stations.lastIndex)
                val index = if (intent.action == ACTION_NEXT) (current + 1) % stations.size
                    else (current - 1 + stations.size) % stations.size
                val station = stations[index]
                RadioStationStore(this).setCurrentIndex(index)
                stationName = station.name
                stationUrl = station.streamUrl
                retryCount = 0
                userPaused = false
                focusPaused = false
                publish(STATUS_CONNECTING, "Подключение к $stationName")
                startPlaybackAttempt()
            }
            else -> Log.w(TAG, "Unknown or empty service action")
        }
        return START_NOT_STICKY
    }

    private fun ensureForeground(label: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification(label, false),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification(label, false))
            }
            foregroundStarted = true
            Log.i(TAG, "Foreground service started type=mediaPlayback")
            true
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
            publish(STATUS_ERROR, "FOREGROUND_SERVICE_START_FAILED [${e.javaClass.simpleName}]: ${e.localizedMessage ?: "нет подробностей"}")
            false
        }
    }

    private fun startPlaybackAttempt() {
        if (userPaused || stationUrl.isBlank()) return
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(retry)
        releasePlayerOnly()
        val attempt = ++playbackAttemptId
        publish(
            if (retryCount == 0) STATUS_CONNECTING else STATUS_BUFFERING,
            if (retryCount == 0) "Проверка адреса и подключение к $stationName"
            else "Повтор $retryCount/$MAX_RETRIES: $stationName"
        )
        if (!requestFocus()) {
            failOrRetry("Android не выдал AudioFocus: звук занят другим приложением или система отклонила запрос")
            return
        }
        // URL resolution has its own bounded HTTP deadline. The 12-second watchdog
        // starts only after prepareAsync() is invoked, so it covers the actual player prepare phase.
        val requestedUrl = stationUrl
        resolverExecutor.execute {
            val resolved = runCatching { RadioStreamResolver.resolve(requestedUrl) }
            handler.post {
                if (attempt != playbackAttemptId || userPaused) return@post
                resolved.onSuccess { source ->
                    Log.i(
                        TAG,
                        "STREAM_RESOLVED station=$stationName redirects=${source.redirectCount} " +
                            "playlists=${source.playlistDepth} contentType=${source.contentType} " +
                            "host=${runCatching { java.net.URL(source.url).host }.getOrDefault("?")}"
                    )
                    prepareResolvedStream(source, attempt)
                }.onFailure { error ->
                    Log.e(TAG, "STREAM_RESOLVE_FAILED station=$stationName", error)
                    failOrRetry("STREAM_RESOLVE_FAILED [${error.javaClass.simpleName}]: ${error.localizedMessage ?: "нет подробностей"}")
                }
            }
        }
    }

    private fun prepareResolvedStream(source: RadioStreamResolver.Resolved, attempt: Long) {
        if (attempt != playbackAttemptId || userPaused) return
        val resolvedUrl = source.url
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        try {
            val next = MediaPlayer()
            player = next
            next.setAudioAttributes(attributes)
            next.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            next.setOnInfoListener { mp, what, extra ->
                Log.i(TAG, "MediaPlayer info what=$what extra=$extra")
                when (what) {
                    MediaPlayer.MEDIA_INFO_BUFFERING_START -> publish(STATUS_BUFFERING, "Буферизация аудиопотока: $stationName")
                    MediaPlayer.MEDIA_INFO_BUFFERING_END -> {
                        if (mp.isPlaying) publish(STATUS_PLAYING, "В эфире: $stationName")
                        else publish(STATUS_BUFFERING, "Буферизация продолжается: $stationName")
                    }
                }
                true
            }
            next.setOnPreparedListener { mp ->
                if (mp !== player || attempt != playbackAttemptId || userPaused) return@setOnPreparedListener
                prepared = true
                handler.removeCallbacks(timeout)
                try {
                    mp.start()
                    retryCount = 0
                    Log.i(TAG, "PLAYING station=$stationName resolvedHost=${runCatching { java.net.URL(resolvedUrl).host }.getOrDefault("?")}")
                    publish(STATUS_PLAYING, "В эфире: $stationName")
                } catch (e: Exception) {
                    failOrRetry("Сервер подготовил поток, но аудио не запустилось: ${e.localizedMessage ?: e.javaClass.simpleName}")
                }
            }
            next.setOnCompletionListener { mp ->
                if (mp === player && attempt == playbackAttemptId && !userPaused) {
                    failOrRetry("Поток завершился со стороны сервера")
                }
            }
            next.setOnErrorListener { mp, what, extra ->
                if (mp === player && attempt == playbackAttemptId) {
                    val reason = mediaErrorReason(what, extra)
                    Log.e(TAG, "MediaPlayer error what=$what extra=$extra reason=$reason station=$stationName")
                    failOrRetry(reason)
                }
                true
            }
            Log.i(TAG, "setDataSource resolvedHost=${runCatching { java.net.URL(resolvedUrl).host }.getOrDefault("?")}")
            // Pass the same request headers used by the resolver to MediaPlayer.
            // Several radio hosts reject the platform's default user agent or require ICY negotiation.
            next.setDataSource(this, Uri.parse(resolvedUrl), source.requestHeaders)
            publish(STATUS_BUFFERING, "Адрес разрешён; ожидание аудиоданных: $stationName")
            timeoutAttemptId = attempt
            handler.removeCallbacks(timeout)
            next.prepareAsync()
            // Arm the watchdog only after prepareAsync() has returned successfully.
            handler.postDelayed(timeout, PREPARE_TIMEOUT_MS)
            Log.i(TAG, "prepareAsync started station=$stationName timeoutMs=$PREPARE_TIMEOUT_MS attempt=${retryCount + 1}/$MAX_RETRIES")
        } catch (e: Exception) {
            Log.e(TAG, "Stream setup exception", e)
            failOrRetry("MEDIA_PLAYER_SETUP_FAILED [${e.javaClass.simpleName}]: ${e.localizedMessage ?: "нет подробностей"}")
        }
    }

    private fun mediaErrorReason(what: Int, extra: Int): String {
        val cause = when (what) {
            MediaPlayer.MEDIA_ERROR_SERVER_DIED -> "аудиосервер Android перезапустился"
            MediaPlayer.MEDIA_ERROR_IO -> "ошибка сети или чтения потока"
            MediaPlayer.MEDIA_ERROR_MALFORMED -> "неподдерживаемый или повреждённый аудиоформат"
            MediaPlayer.MEDIA_ERROR_UNSUPPORTED -> "кодек или формат потока не поддерживается устройством"
            MediaPlayer.MEDIA_ERROR_TIMED_OUT -> "сервер не ответил вовремя"
            else -> "ошибка MediaPlayer"
        }
        return "Поток не воспроизводится: $cause (код $what/$extra)"
    }

    private fun requestFocus(): Boolean {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Reuse the same request across retries; replacing it without abandoning the old
            // request loses the handle needed to release that focus entry later.
            val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener(focusListener, handler)
                .setWillPauseWhenDucked(false)
                .build()
                .also { focusRequest = it }
            audioManager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
        Log.i(TAG, "AudioFocus request result=$result")
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun failOrRetry(reason: String) {
        playbackAttemptId++
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(retry)
        releasePlayerOnly()
        if (userPaused) return
        if (retryCount < MAX_RETRIES) {
            retryCount++
            val delay = RETRY_DELAY_MS * retryCount
            Log.w(TAG, "Stream failure: $reason; retry=$retryCount/$MAX_RETRIES in ${delay}ms")
            // Surface the actual failure immediately; do not disguise it as endless Connecting.
            publish(STATUS_ERROR, "$reason. Повтор через ${delay / 1000} сек.")
            handler.postDelayed(retry, delay)
        } else {
            abandonAudioFocus()
            Log.e(TAG, "Stream failed permanently: $reason")
            publish(STATUS_ERROR, reason)
        }
    }

    private fun publish(state: String, detail: String) {
        Log.i(TAG, "STATE=$state detail=$detail")
        getSharedPreferences(STATUS_PREFS, MODE_PRIVATE).edit()
            .putString(KEY_STATE, state).putString(KEY_DETAIL, detail).apply()
        if (foregroundStarted) updateNotification("$state · $detail", state == STATUS_PLAYING)
        sendBroadcast(Intent(ACTION_STATUS).setPackage(HOST_PACKAGE)
            .putExtra(EXTRA_STATUS, state).putExtra(EXTRA_DETAIL, detail), CONTROL_PERMISSION)
    }

    private fun updateNotification(text: String, playing: Boolean) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text, playing))
    }

    private fun notification(status: String, playing: Boolean): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID).setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Ivan AI · Радио").setContentText(status)
            .setOnlyAlertOnce(true)
            .setOngoing(playing || status.startsWith("Connecting") || status.startsWith("Buffering"))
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
        runCatching {
            player?.setOnPreparedListener(null)
            player?.setOnCompletionListener(null)
            player?.setOnInfoListener(null)
            player?.setOnErrorListener(null)
            player?.reset()
        }
        runCatching { player?.release() }
        player = null
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusListener)
        }
        focusPaused = false
    }

    private fun stopPlayback() {
        playbackAttemptId++
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(retry)
        releasePlayerOnly()
        abandonAudioFocus()
    }

    override fun onDestroy() {
        stopPlayback()
        resolverExecutor.shutdownNow()
        Log.i(TAG, "Radio service destroyed")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder = statusMessenger.binder

    companion object {
        private const val TAG = "IvanRadioPlugin"
        private const val HOST_PACKAGE = "com.ivan.ai.next"
        private const val CHANNEL_ID = "ivan_radio_playback"
        private const val NOTIFICATION_ID = 8214
        private const val MAX_RETRIES = 3
        private const val RETRY_DELAY_MS = 1_500L
        private const val PREPARE_TIMEOUT_MS = 12_000L
        private const val MSG_GET_STATUS = 1
        private const val MSG_STATUS = 2
        const val STATUS_PREFS = "ivan_radio_runtime_status"
        const val KEY_STATE = "state"
        const val KEY_DETAIL = "detail"
        const val STATUS_CONNECTING = "Connecting"
        const val STATUS_BUFFERING = "Buffering"
        const val STATUS_PLAYING = "Playing"
        const val STATUS_ERROR = "Error"
        const val STATUS_PAUSED = "Paused"
        const val STATUS_STOPPED = "Stopped"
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
    }
}
