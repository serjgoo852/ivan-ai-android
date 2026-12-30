package com.ivan.ai.plugins.radio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.datasource.HttpDataSource
import android.net.TrafficStats
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class RadioPlaybackService : Service() {
    private var player: ExoPlayer? = null
    private var stationName = ""
    private var stationUrl = ""
    private var metadataUrl: String? = null
    private var metadataSource: MetadataSource = MetadataSource.ICECAST_JSON
    private var focusRequest: AudioFocusRequest? = null
    private var retryCount = 0
    private var prepared = false
    private var userPaused = false
    private var focusPaused = false
    private var foregroundStarted = false
    private var playbackAttemptId = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val metadataReader = IcyStreamMetadataReader { metadata ->
        handler.post {
            if (metadata.stationName == stationName && !userPaused) {
                if (metadata.hasTrack) RadioPlaybackState.publishTrack(metadata.artist, metadata.title)
                else if (!metadata.status.isNullOrBlank()) RadioPlaybackState.publishTrackStatus(metadata.status)
            }
        }
    }
    private val jsonMetadataReader = JsonStreamMetadataReader { metadata ->
        handler.post {
            if (metadata.stationName == stationName && !userPaused) {
                RadioPlaybackState.publishTrack(metadata.artist, metadata.title)
            }
        }
    }
    private val audioManager by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private var timeoutAttemptId = 0L
    private var lastStreamDiagnostic = ""
    private var lastPlayerStage = "not_started"
    private var prepareStartedAtElapsedMs = 0L
    private var prepareRxBytesAtStart = TrafficStats.UNSUPPORTED.toLong()
    private val timeout = Runnable {
        if (timeoutAttemptId == playbackAttemptId && !userPaused && !prepared) {
            val now = SystemClock.elapsedRealtime()
            val waitMs = if (prepareStartedAtElapsedMs > 0L) (now - prepareStartedAtElapsedMs).coerceAtLeast(0L) else PREPARE_TIMEOUT_MS
            val rxNow = TrafficStats.getUidRxBytes(Process.myUid())
            val speedText = if (prepareRxBytesAtStart >= 0L && rxNow >= prepareRxBytesAtStart && waitMs > 0L) {
                val bytesPerSecond = (rxNow - prepareRxBytesAtStart) * 1000.0 / waitMs
                "Скорость приёма приложения (оценка, не только радио): ${String.format(java.util.Locale.US, "%.1f", bytesPerSecond / 1024.0)} KB/s"
            } else {
                "Скорость приёма приложения: недоступна"
            }
            val diagnosticSuffix = listOfNotNull(
                lastStreamDiagnostic.takeIf { it.isNotBlank() },
                "Ожидание READY: ${waitMs} мс",
                speedText
            ).joinToString(System.lineSeparator()).let { System.lineSeparator() + it }
            Log.e(TAG, "EXOPLAYER_TIMEOUT station=$stationName attempt=$timeoutAttemptId waitMs=$waitMs stage=$lastPlayerStage $speedText")
            failOrRetry("PREPARE_TIMEOUT: ExoPlayer не перешёл в READY за ${PREPARE_TIMEOUT_MS / 1000} сек. Последний этап: $lastPlayerStage. Плеер освобождён; зависший экземпляр повторно не используется. Нажмите «Воспроизвести» для новой попытки.$diagnosticSuffix")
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
                player?.volume = 1f
                if (focusPaused && !userPaused && prepared) {
                    focusPaused = false
                    runCatching { player?.play() }
                        .onSuccess { publish(STATUS_PLAYING, "Воспроизведение возобновлено: $stationName") }
                        .onFailure { failOrRetry("Не удалось возобновить звук после AudioFocus: ${it.localizedMessage}") }
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                focusPaused = true
                runCatching { player?.pause() }
                    .onFailure { Log.e(TAG, "AudioFocus pause failed change=$change station=$stationName", it) }
                publish(STATUS_PAUSED, "Пауза: Android временно передал аудиофокус другому приложению")
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                focusPaused = false
                runCatching { player?.pause() }
                    .onFailure { Log.e(TAG, "AudioFocus pause failed change=$change station=$stationName", it) }
                publish(STATUS_PAUSED, "Пауза: другое приложение получило аудиофокус")
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                player?.volume = 0.20f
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
                Log.i(TAG, "RADIO_REQUEST station=$stationName url=$stationUrl")
                val selectedStation = RadioStationStore(this).all().firstOrNull { it.streamUrl == stationUrl }
                metadataUrl = selectedStation?.metadataUrl ?: RadioMetadataDefaults.metadataUrl(stationUrl)
                metadataSource = selectedStation?.metadataSource ?: MetadataSource.ICECAST_JSON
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
                metadataReader.stop()
                jsonMetadataReader.stop()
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
                        metadataUrl = station.metadataUrl ?: RadioMetadataDefaults.metadataUrl(stationUrl)
                        metadataSource = station.metadataSource
                    }
                }
                // ACTION_RESUME can also recreate a stopped service. A foreground-service
                // start must enter foreground before asynchronous stream resolution begins.
                if (!foregroundStarted && !ensureForeground("Connecting · ${stationName.ifBlank { "радио" }}")) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                if (prepared && player != null) {
                    if (!requestFocus()) {
                        publish(STATUS_ERROR, "Не удалось возобновить: Android не выдал AudioFocus")
                    } else {
                        runCatching { player?.play() }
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
                metadataUrl = station.metadataUrl ?: RadioMetadataDefaults.metadataUrl(stationUrl)
                metadataSource = station.metadataSource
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
        metadataReader.stop(); jsonMetadataReader.stop(); RadioPlaybackState.clearTrack()
        if (userPaused || stationUrl.isBlank()) return
        handler.removeCallbacks(timeout); handler.removeCallbacks(retry); releasePlayerOnly()
        val attempt = ++playbackAttemptId
        lastStreamDiagnostic = ""
        lastPlayerStage = "exoplayer_direct_url"
        publish(STATUS_CONNECTING, "Прямое подключение к $stationName")
        if (!requestFocus()) { failOrRetry("Android не выдал AudioFocus"); return }
        if (!RadioStation.isValidStreamUrl(stationUrl)) { failTerminal("Некорректный HTTP/HTTPS URL радиопотока"); return }
        prepareDirectStream(stationUrl, attempt)
    }

    private fun prepareDirectStream(streamUrl: String, attempt: Long) {
        if (attempt != playbackAttemptId || userPaused) return
        val host = runCatching { java.net.URL(streamUrl).host }.getOrDefault("?")
        lastStreamDiagnostic = "Host: $host; прямой URL"
        Log.i(TAG, "RADIO_REQUEST station=$stationName url=$streamUrl")
        try {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WAKE_LOCK) != PackageManager.PERMISSION_GRANTED) {
                failTerminal("WAKE_LOCK_PERMISSION_MISSING: отсутствует android.permission.WAKE_LOCK"); return
            }
            val next = ExoPlayer.Builder(this).build(); player = next
            lastPlayerStage = "exoplayer_created"
            next.setAudioAttributes(androidx.media3.common.AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
            next.volume = 1f
            next.setWakeMode(C.WAKE_MODE_NETWORK)
            next.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (next !== player || attempt != playbackAttemptId || userPaused) return
                    when (state) {
                        Player.STATE_BUFFERING -> { lastPlayerStage = "buffering"; publish(STATUS_BUFFERING, "Буферизация: $stationName") }
                        Player.STATE_READY -> { prepared = true; lastPlayerStage = "ready"; handler.removeCallbacks(timeout); retryCount = 0; publish(STATUS_PLAYING, "В эфире: $stationName") }
                        Player.STATE_ENDED -> failOrRetry("Поток завершился со стороны сервера")
                        Player.STATE_IDLE -> lastPlayerStage = "idle"
                    }
                }
                override fun onPlayerError(error: PlaybackException) {
                    if (next !== player || attempt != playbackAttemptId || userPaused) return
                    lastPlayerStage = "player_error: " + error.errorCodeName
                    Log.e(TAG, "EXOPLAYER_ERROR station=$stationName code=" + error.errorCodeName, error)
                    var cause: Throwable? = error
                    val visitedCauses = HashSet<Throwable>()
                    while (cause != null && visitedCauses.add(cause)) {
                        if (cause is HttpDataSource.InvalidResponseCodeException) {
                            Log.e(
                                TAG,
                                "RADIO_HTTP_ERROR station=$stationName " +
                                    "status=${cause.responseCode} " +
                                    "requestUri=${cause.dataSpec.uri} " +
                                    "headers=${cause.headerFields}"
                            )
                            break
                        }
                        cause = cause.cause
                    }
                    failOrRetry("ExoPlayer: " + error.errorCodeName + ": " + (error.localizedMessage ?: "ошибка воспроизведения"))
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) { if (next === player && attempt == playbackAttemptId && !userPaused && isPlaying) publish(STATUS_PLAYING, "В эфире: $stationName") }
            })
            next.setMediaItem(MediaItem.fromUri(streamUrl))
            if (metadataUrl != null) { metadataReader.stop(); jsonMetadataReader.start(metadataUrl!!, stationName, metadataSource) } else { jsonMetadataReader.stop(); metadataReader.start(streamUrl, stationName, mapOf("User-Agent" to "IvanAI-Radio/1.4", "Accept" to "audio/*, application/vnd.apple.mpegurl, application/x-mpegURL, */*", "Icy-MetaData" to "0")) }
            publish(STATUS_BUFFERING, "Прямое подключение ExoPlayer: $stationName")
            timeoutAttemptId = attempt; prepareStartedAtElapsedMs = SystemClock.elapsedRealtime(); prepareRxBytesAtStart = TrafficStats.getUidRxBytes(Process.myUid())
            lastPlayerStage = "prepare"; handler.postDelayed(timeout, PREPARE_TIMEOUT_MS)
            next.prepare(); next.play()
        } catch (e: Exception) {
            lastPlayerStage = "setup_exception: " + e.javaClass.simpleName
            Log.e(TAG, "EXOPLAYER_SETUP_FAILED station=$stationName host=$host", e)
            failOrRetry("EXOPLAYER_SETUP_FAILED [" + e.javaClass.simpleName + "]: " + (e.localizedMessage ?: "ошибка настройки"))
        }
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
        // Network/player failures are reported verbatim. Retrying is user-driven from
        // the Play button so a dead station cannot hammer the host every few seconds.
        failTerminal(reason)
    }

    private fun failTerminal(reason: String) {
        metadataReader.stop()
        jsonMetadataReader.stop()
        RadioPlaybackState.clearTrack()
        playbackAttemptId++
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(retry)
        releasePlayerOnly()
        if (userPaused) return
        abandonAudioFocus()
        retryCount = MAX_RETRIES
        Log.e(TAG, "Stream stopped without automatic retry: $reason")
        publish(STATUS_ERROR, reason)
    }

    private fun publish(state: String, detail: String) {
        Log.i(TAG, "STATE=$state detail=$detail")
        RadioPlaybackState.publish(state, detail, stationName)
        if (foregroundStarted) updateNotification("$state · $detail", state == STATUS_PLAYING)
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
        prepareStartedAtElapsedMs = 0L
        prepareRxBytesAtStart = TrafficStats.UNSUPPORTED.toLong()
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
        metadataReader.stop()
        jsonMetadataReader.stop()
        RadioPlaybackState.clearTrack()
        playbackAttemptId++
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(retry)
        releasePlayerOnly()
        abandonAudioFocus()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopPlayback()
        metadataReader.close()
        jsonMetadataReader.close()
        Log.i(TAG, "Radio service destroyed")
        super.onDestroy()
    }

    companion object {
        private const val TAG = "IvanRadioPlugin"
        private const val CHANNEL_ID = "ivan_radio_playback"
        private const val NOTIFICATION_ID = 8214
        private const val MAX_RETRIES = 0
        private const val RETRY_DELAY_MS = 10_000L
        private const val PREPARE_TIMEOUT_MS = 45_000L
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
        const val EXTRA_NAME = "station_name"
        const val EXTRA_URL = "station_url"
        const val EXTRA_INDEX = "station_index"
    }
}
