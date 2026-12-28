package com.ivan.ai.plugins.radio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.util.concurrent.Executors
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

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
    private val resolverExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Ivan-Radio-StreamResolver").apply { isDaemon = true }
    }
    private val handler = Handler(Looper.getMainLooper())
    private val metadataReader: IcyStreamMetadataReader by lazy {
        IcyStreamMetadataReader { metadata, runId ->
            handler.post {
                // Do not let an ICY block queued before a station switch overwrite the new station's track.
                if (metadataReader.isCurrent(runId) && metadata.stationName == stationName && !userPaused) {
                    RadioPlaybackState.publishTrack(metadata.artist, metadata.title, metadata.downloadUrl, metadata.source)
                }
            }
        }
    }
    private val jsonMetadataReader: JsonStreamMetadataReader by lazy {
        JsonStreamMetadataReader { metadata, runId ->
            handler.post {
                // A completed poll may already be queued when stop()/restart() runs.
                // Check the reader generation on the main thread before publishing a file URL.
                if (jsonMetadataReader.isCurrent(runId) && metadata.stationName == stationName && !userPaused) {
                    RadioPlaybackState.publishTrack(metadata.artist, metadata.title, metadata.downloadUrl, metadata.source)
                }
            }
        }
    }
    private val audioManager by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private var timeoutAttemptId = 0L
    private val timeout = Runnable {
        if (timeoutAttemptId == playbackAttemptId && !userPaused) {
            Log.e(TAG, "PLAYBACK_TIMEOUT station=$stationName attempt=$timeoutAttemptId timeoutMs=$PREPARE_TIMEOUT_MS")
            failOrRetry("PLAYBACK_TIMEOUT: сервер не подготовил аудиопоток за ${PREPARE_TIMEOUT_MS / 1000} сек. Плеер сброшен; автоматический повтор отключён. Нажмите «Воспроизвести» для новой попытки.")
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
                    runCatching { player?.play() }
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
                val selectedStation = RadioStationStore(this).all().firstOrNull { it.streamUrl == stationUrl }
                metadataUrl = selectedStation?.metadataUrl ?: RadioMetadataDefaults.metadataUrl(stationUrl)
                metadataSource = selectedStation?.metadataSource ?: MetadataSource.ICECAST_JSON
                if (stationName.isBlank() || !RadioStation.isValidPlaybackUrl(stationName, stationUrl)) {
                    publish(STATUS_ERROR, "Некорректная станция: требуется название и корректный HTTP или HTTPS URL")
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
        metadataReader.stop()
        jsonMetadataReader.stop()
        RadioPlaybackState.clearTrack()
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
            val resolved = runCatching { RadioStreamResolver.resolve(requestedUrl, stationName) }
            handler.post {
                if (attempt != playbackAttemptId || userPaused) return@post
                resolved.onSuccess { source ->
                    Log.i(
                        TAG,
                        "STREAM_RESOLVED station=$stationName redirects=${source.redirectCount} " +
                            "playlists=${source.playlistDepth} http=${source.responseCode} contentType=${source.contentType} " +
                            "host=${runCatching { java.net.URL(source.url).host }.getOrDefault("?")}"
                    )
                    prepareResolvedStream(source, attempt)
                }.onFailure { error ->
                    Log.e(TAG, "STREAM_RESOLVE_FAILED station=$stationName", error)
                    failOrRetry("STREAM_RESOLVE_FAILED [${error.javaClass.simpleName}]: ${error.localizedMessage ?: "нет подробностей"}\nИсходный URL: $requestedUrl\nФинальный URL: не получен\nHTTP: не получен\nContent-Type: не получен")
                }
            }
        }
    }

    private fun prepareResolvedStream(source: RadioStreamResolver.Resolved, attempt: Long) {
        if (attempt != playbackAttemptId || userPaused) return
        val resolvedUrl = source.url
        val streamDiagnostic = "Исходный URL: ${source.originalUrl}\nФинальный URL: $resolvedUrl\nHTTP: ${source.responseCode}\nContent-Type: ${source.contentType}"
        try {
            val httpFactory = DefaultHttpDataSource.Factory()
                .setUserAgent("IvanAI-Radio/1.3")
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(source.requestHeaders)
            val dataSourceFactory = DefaultDataSource.Factory(this, httpFactory)
            val next = ExoPlayer.Builder(this)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
                .build()
            player = next
            val audioAttributes = Media3AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()
            next.setAudioAttributes(audioAttributes, false)
            next.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (next !== player || attempt != playbackAttemptId || userPaused) return
                    when (playbackState) {
                        Player.STATE_BUFFERING -> publish(STATUS_BUFFERING, "Буферизация аудиопотока: $stationName")
                        Player.STATE_READY -> {
                            prepared = true
                            handler.removeCallbacks(timeout)
                            if (next.playWhenReady) {
                                retryCount = 0
                                publish(STATUS_PLAYING, "В эфире: $stationName")
                                Log.i(TAG, "PLAYING station=$stationName host=${runCatching { java.net.URL(resolvedUrl).host }.getOrDefault("?")}")
                            } else {
                                publish(STATUS_BUFFERING, "Поток подготовлен: $stationName")
                            }
                        }
                        Player.STATE_ENDED -> failOrRetry("Поток завершился со стороны сервера\n$streamDiagnostic")
                    }
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    if (next !== player || attempt != playbackAttemptId) return
                    val reason = "Ошибка ExoPlayer: ${error.errorCodeName} — ${error.localizedMessage ?: "неизвестная ошибка"}\n$streamDiagnostic"
                    Log.e(TAG, "ExoPlayer error code=${error.errorCode} station=$stationName", error)
                    failOrRetry(reason)
                }
            })
            val itemBuilder = MediaItem.Builder().setUri(resolvedUrl)
            if (source.contentType.contains("mpegurl", ignoreCase = true) ||
                resolvedUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
            ) {
                itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            } else if (RadioStreamResolver.isDashManifest(source.contentType, resolvedUrl)) {
                itemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
            }
            next.setMediaItem(itemBuilder.build())
            if (metadataUrl != null) {
                metadataReader.stop()
                jsonMetadataReader.start(metadataUrl!!, stationName, metadataSource)
            } else {
                jsonMetadataReader.stop()
                metadataReader.start(resolvedUrl, stationName, source.requestHeaders)
            }
            publish(STATUS_BUFFERING, "Адрес разрешён; ожидание аудиоданных: $stationName")
            timeoutAttemptId = attempt
            handler.removeCallbacks(timeout)
            next.playWhenReady = true
            next.prepare()
            handler.postDelayed(timeout, PREPARE_TIMEOUT_MS)
            Log.i(TAG, "ExoPlayer prepare started station=$stationName timeoutMs=$PREPARE_TIMEOUT_MS attemptId=$attempt")
        } catch (e: Exception) {
            Log.e(TAG, "ExoPlayer setup exception", e)
            failOrRetry("EXOPLAYER_SETUP_FAILED [${e.javaClass.simpleName}]: ${e.localizedMessage ?: "нет подробностей"}\n$streamDiagnostic")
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
        runCatching { player?.stop() }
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
        resolverExecutor.shutdownNow()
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
