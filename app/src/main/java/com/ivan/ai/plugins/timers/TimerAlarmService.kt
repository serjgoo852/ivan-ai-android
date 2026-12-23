package com.ivan.ai.plugins.timers

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import com.ivan.ai.MainActivity
import com.ivan.ai.R

class TimerAlarmService : Service() {
    private var ringtone: Ringtone? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Сигнал таймера", NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(null, null); enableVibration(true)
                }
            )
        }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopAlarm(); return START_NOT_STICKY }
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Таймер завершён"
        val body = intent?.getStringExtra(EXTRA_TEXT) ?: "Время вышло."
        val open = PendingIntent.getActivity(this, 2208, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 2209, Intent(this, TimerAlarmService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        startForeground(NOTIFICATION_ID, notification.setSmallIcon(R.drawable.ic_notification_ivan)
            .setContentTitle(title).setContentText(body).setContentIntent(open).setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Остановить сигнал", stop).build())
        if (ringtone == null) {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ringtone = RingtoneManager.getRingtone(applicationContext, uri)?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                if (Build.VERSION.SDK_INT >= 28) isLooping = true
                play()
            }
        }
        return START_STICKY
    }
    private fun stopAlarm() {
        ringtone?.stop(); ringtone = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() { ringtone?.stop(); ringtone = null; super.onDestroy() }
    companion object {
        const val ACTION_START = "com.ivan.ai.timer.ALARM_START"
        const val ACTION_STOP = "com.ivan.ai.timer.ALARM_STOP"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
        private const val CHANNEL = "ivan_timer_alarm"
        private const val NOTIFICATION_ID = 2208
    }
}
