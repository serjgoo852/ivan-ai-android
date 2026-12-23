package com.ivan.ai.plugins.notes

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
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import com.ivan.ai.plugins.ui.NotesActivity
import com.ivan.ai.plugins.ui.NotesAlarmActivity

/**
 * Independent alarm playback for Notes reminders.
 * Deliberately isolated from TimerAlarmService and the timer alarm channel.
 */
class NotesAlarmService : Service() {
    private var ringtone: Ringtone? = null
    private var activeNoteId: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val noteId = intent?.getStringExtra(EXTRA_NOTE_ID)
        if (noteId.isNullOrBlank()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val note = runCatching { NotesStore(this).loadForUi().firstOrNull { it.id == noteId } }.getOrNull()
        val dueAt = note?.reminderAt
        if (note == null || !NotesReminderRules.isDue(dueAt, System.currentTimeMillis())) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        activeNoteId = note.id
        val notification = buildNotification(note.id, note.title, note.text)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    notificationId(note.id),
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(notificationId(note.id), notification)
            }
            startAlarmTone(note)
        } catch (error: Throwable) {
            stopTone()
            NotesReminderReceiver.showFallbackNotification(this, note.id, note.title, note.text)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun startAlarmTone(note: NoteRecord) {
        stopTone()
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        if (uri == null) {
            NotesReminderReceiver.showFallbackNotification(this, note.id, note.title, note.text)
            return
        }
        val tone = runCatching { RingtoneManager.getRingtone(this, uri) }.getOrNull()
        if (tone == null) {
            NotesReminderReceiver.showFallbackNotification(this, activeNoteId.orEmpty(), "Напоминание", "")
            return
        }
        ringtone = tone
        tone.audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) tone.isLooping = true
        runCatching { tone.play() }.onFailure {
            NotesReminderReceiver.showFallbackNotification(this, activeNoteId.orEmpty(), "Напоминание", "")
        }
    }

    private fun stopTone() {
        runCatching { ringtone?.stop() }
        ringtone = null
    }

    private fun buildNotification(noteId: String, title: String, text: String): Notification {
        ensureChannel()
        val openAlarm = PendingIntent.getActivity(
            this,
            noteId.hashCode(),
            Intent(this, NotesAlarmActivity::class.java).putExtra(EXTRA_NOTE_ID, noteId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openNote = PendingIntent.getActivity(
            this,
            noteId.hashCode() + 1,
            Intent(this, NotesActivity::class.java).putExtra(NotesActivity.EXTRA_NOTE_ID, noteId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getBroadcast(
            this,
            noteId.hashCode() + 2,
            Intent(this, NotesReminderReceiver::class.java)
                .setAction(NotesReminderReceiver.ACTION_STOP_REMINDER)
                .putExtra(NotesReminderReceiver.EXTRA_NOTE_ID, noteId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val fullScreenAllowed = Build.VERSION.SDK_INT < 34 ||
            runCatching { getSystemService(NotificationManager::class.java).canUseFullScreenIntent() }
                .getOrDefault(false)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(text.take(140))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAlarm)
            .apply { if (fullScreenAllowed) setFullScreenIntent(openAlarm, true) }
            .addAction(android.R.drawable.ic_menu_view, "Открыть заметку", openNote)
            .addAction(android.R.drawable.ic_media_pause, "Выключить", stop)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "Звуковые напоминания плагина «Заметки»"
                        setSound(null, null)
                        enableVibration(false)
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        stopTone()
        activeNoteId?.let { runCatching { getSystemService(NotificationManager::class.java).cancel(notificationId(it)) } }
        activeNoteId = null
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "ivan_notes_alarm"
        const val CHANNEL_NAME = "Будильник заметок"
        const val EXTRA_NOTE_ID = "com.ivan.ai.notes.ALARM_NOTE_ID"
        private const val NOTIFICATION_BASE_ID = 18420
        private const val FALLBACK_NOTIFICATION_BASE_ID = 28420

        private fun notificationId(noteId: String): Int = NOTIFICATION_BASE_ID + (noteId.hashCode() and 0x7fff)

        fun notificationIdForExternal(noteId: String): Int = notificationId(noteId)
        fun fallbackNotificationIdForExternal(noteId: String): Int =
            FALLBACK_NOTIFICATION_BASE_ID + (noteId.hashCode() and 0x7fff)

        fun start(context: Context, noteId: String) {
            val intent = Intent(context, NotesAlarmService::class.java).putExtra(EXTRA_NOTE_ID, noteId)
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context, noteId: String) {
            context.stopService(Intent(context, NotesAlarmService::class.java))
            runCatching {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.cancel(notificationId(noteId))
                manager.cancel(fallbackNotificationIdForExternal(noteId))
            }
        }
    }
}
