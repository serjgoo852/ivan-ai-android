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
            NotificationChannel(CHANNEL_ID, "Интернет-радио", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val command = intent?.action
        when (command) {
            ACTION_PLAY -> {
                stationName = intent.getStringExtra(EXTRA_NAME).orEmpty()
                stationUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
                if (stationName.isBlank() || !RadioStation.isValidStreamUrl(stationUrl)) { stopSelf(); return START_NOT_STICKY }
                val stationIndex = RadioStationStore(this).all().indexOfFirst { it.streamUrl == stationUrl }
                if (stationIndex >= 0) RadioStationStore(this).setCurrentIndex(stationIndex)
                startForeground(NOTIFICATION_ID, notification("Подключение: $stationName", false))
                startPlayback()
            }
            ACTION_PAUSE -> { player?.pause(); notifyStatus("Пауза: $stationName", false) }
            ACTION_RESUME -> if (player != null) { player?.start(); notifyStatus("В эфире: $stationName", true) } else startPlayback()
            ACTION_STOP -> { releasePlayer(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
            ACTION_NEXT, ACTION_PREVIOUS -> {
                val index = intent?.getIntExtra(EXTRA_INDEX, 0) ?: 0
                val stations = RadioStationStore(this).all()
                val next = if (command == ACTION_NEXT) (index + 1) % stations.size else (index - 1 + stations.size) % stations.size
                val station = stations[next]
                RadioStationStore(this).setCurrentIndex(next)
                startForeground(NOTIFICATION_ID, notification("Подключение: ${station.name}", false))
                stationName = station.name; stationUrl = station.streamUrl; startPlayback()
            }
        }
        return START_NOT_STICKY
    }

    private fun startPlayback() {
        releasePlayer()
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener { change ->
                    when (change) {
                        AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> player?.pause()
                        AudioManager.AUDIOFOCUS_GAIN -> if (player != null && player?.isPlaying == false) player?.start()
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player?.setVolume(0.25f, 0.25f)
                    }
                }.build()
            focusRequest = request
            if (audioManager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                notifyStatus("Не удалось получить аудиофокус", false); return
            }
        } else {
            @Suppress("DEPRECATION")
            if (audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                notifyStatus("Не удалось получить аудиофокус", false); return
            }
        }
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(attributes)
                setWakeMode(this@RadioPlaybackService, android.os.PowerManager.PARTIAL_WAKE_LOCK)
                setOnPreparedListener { it.start(); notifyStatus("В эфире: $stationName", true) }
                setOnErrorListener { _, what, extra ->
                    Log.e(TAG, "Stream error $what/$extra")
                    notifyStatus("Ошибка потока ($what/$extra)", false)
                    releasePlayer()
                    true
                }
                setDataSource(stationUrl)
                prepareAsync()
            }
        } catch (error: Exception) {
            Log.e(TAG, "Stream start failed", error)
            releasePlayer()
            notifyStatus("Ошибка подключения: ${error.localizedMessage ?: "поток недоступен"}", false)
        }
    }

    private fun releasePlayer() {
        runCatching { player?.setOnPreparedListener(null); player?.stop() }
        runCatching { player?.release() }
        player = null
    }
    private fun notifyStatus(status: String, playing: Boolean) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(status, playing))
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATUS, status))
    }
    private fun notification(status: String, playing: Boolean): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID).setSmallIcon(R.drawable.ic_notification_ivan)
            .setContentTitle("Ivan AI · Радио").setContentText(status).setContentIntent(open)
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(0, if (playing) "Пауза" else "Продолжить", serviceAction(if (playing) ACTION_PAUSE else ACTION_RESUME, 1))
            .addAction(0, "Остановить", serviceAction(ACTION_STOP, 2)).build()
    }
    private fun serviceAction(action: String, request: Int) = PendingIntent.getService(this, request,
        Intent(this, RadioPlaybackService::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    override fun onDestroy() { releasePlayer(); if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) focusRequest?.let(audioManager::abandonAudioFocusRequest); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "IvanRadio"
        private const val CHANNEL_ID = "ivan_radio_playback"
        private const val NOTIFICATION_ID = 8214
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
    }
}
