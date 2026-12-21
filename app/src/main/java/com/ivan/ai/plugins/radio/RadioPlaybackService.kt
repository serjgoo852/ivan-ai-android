package com.ivan.ai.plugins.radio

import android.app.*
import android.content.Intent
import android.media.*
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.ivan.ai.MainActivity
import com.ivan.ai.R

class RadioPlaybackService : Service() {
    private var player: MediaPlayer? = null
    private var stationName = ""
    private var stationUrl = ""
    private var focusRequest: AudioFocusRequest? = null
    private val audioManager by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Интернет-радио", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                stationName = intent.getStringExtra(EXTRA_NAME).orEmpty()
                stationUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
                if (stationName.isBlank() || !stationUrl.startsWith("https://")) { stopSelf(); return START_NOT_STICKY }
                startForeground(NOTIFICATION_ID, notification("Подключение: $stationName", false))
                startPlayback()
            }
            ACTION_PAUSE -> { player?.pause(); updateNotification(false) }
            ACTION_RESUME -> { if (player != null) player?.start() else startPlayback(); updateNotification(true) }
            ACTION_STOP -> { stopPlayback(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
        }
        return START_NOT_STICKY
    }

    private fun startPlayback() {
        stopPlayerOnly()
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setOnAudioFocusChangeListener { change ->
                    when (change) {
                        AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> player?.pause()
                        AudioManager.AUDIOFOCUS_GAIN -> if (player != null && player?.isPlaying == false) player?.start()
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player?.setVolume(.25f, .25f)
                    }
                }.build()
            focusRequest = req
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        if (!granted) { updateNotification(false, "Не удалось получить аудиофокус."); return }
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                setWakeMode(this@RadioPlaybackService, android.os.PowerManager.PARTIAL_WAKE_LOCK)
                setOnPreparedListener {
                    it.start()
                    updateNotification(true)
                }
                setOnErrorListener { _, what, extra ->
                    Log.e("IvanRadio", "Stream error $what/$extra")
                    updateNotification(false, "Не удалось воспроизвести поток ($what/$extra). Выберите другой канал.")
                    stopPlayerOnly()
                    true
                }
                setOnInfoListener { _, what, extra ->
                    Log.d("IvanRadio", "Stream info $what/$extra")
                    false
                }
                setDataSource(stationUrl)
                prepareAsync()
            }
        } catch (error: Exception) {
            Log.e("IvanRadio", "Could not prepare stream: $stationUrl", error)
            stopPlayerOnly()
            updateNotification(false, "Ошибка подключения: ${error.localizedMessage ?: "поток недоступен"}")
        }
    }

    private fun stopPlayerOnly() {
        runCatching { player?.setOnPreparedListener(null); player?.stop() }
        runCatching { player?.release() }
        player = null
    }
    private fun stopPlayback() {
        stopPlayerOnly()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) focusRequest?.let(audioManager::abandonAudioFocusRequest)
        else { @Suppress("DEPRECATION") audioManager.abandonAudioFocus(null) }
    }
    private fun updateNotification(playing: Boolean, status: String? = null) {
        val message = status ?: "$stationName · ${if (playing) "В эфире" else "Пауза"}"
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID,
            notification(message, playing))
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATUS, message))
    }
    private fun serviceAction(action: String, request: Int) = PendingIntent.getService(this, request,
        Intent(this, RadioPlaybackService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun notification(status: String, playing: Boolean): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID).setSmallIcon(R.drawable.ic_notification_ivan)
            .setContentTitle("Ivan AI · Радио").setContentText(status).setContentIntent(open)
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(0, if (playing) "Пауза" else "Продолжить", serviceAction(if (playing) ACTION_PAUSE else ACTION_RESUME, 1))
            .addAction(0, "Остановить", serviceAction(ACTION_STOP, 2)).build()
    }
    override fun onDestroy() { stopPlayback(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_PLAY = "com.ivan.ai.radio.PLAY"
        const val ACTION_PAUSE = "com.ivan.ai.radio.PAUSE"
        const val ACTION_RESUME = "com.ivan.ai.radio.RESUME"
        const val ACTION_STOP = "com.ivan.ai.radio.STOP"
        const val ACTION_STATUS = "com.ivan.ai.radio.STATUS"
        const val EXTRA_STATUS = "radio_status"
        const val EXTRA_NAME = "station_name"
        const val EXTRA_URL = "station_url"
        private const val CHANNEL_ID = "ivan_radio_playback"
        private const val NOTIFICATION_ID = 2107
    }
}