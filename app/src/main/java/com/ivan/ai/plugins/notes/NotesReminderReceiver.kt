package com.ivan.ai.plugins.notes

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.ivan.ai.plugins.ui.NotesAlarmActivity
import com.ivan.ai.plugins.ui.NotesActivity

class NotesReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED -> restoreAfterBoot(context)
            ACTION_NOTE_REMINDER -> intent.getStringExtra(EXTRA_NOTE_ID)?.let { startReminder(context, it) }
            ACTION_STOP_REMINDER -> intent.getStringExtra(EXTRA_NOTE_ID)?.let { stopReminder(context, it) }
        }
    }

    private fun restoreAfterBoot(context: Context) {
        runCatching {
            NotesStore(context).loadForUi().forEach { note ->
                val at = note.reminderAt
                if (at != null && at > System.currentTimeMillis()) {
                    NotesReminderScheduler.schedule(context, note)
                }
            }
        }
    }

    private fun startReminder(context: Context, noteId: String) {
        val note = runCatching { NotesStore(context).loadForUi().firstOrNull { it.id == noteId } }.getOrNull() ?: return
        val dueAt = note.reminderAt ?: return
        if (dueAt > System.currentTimeMillis()) {
            runCatching { NotesReminderScheduler.schedule(context, note) }
            return
        }
        try {
            NotesAlarmService.start(context, note.id)
        } catch (error: Throwable) {
            // Some Android/Huawei builds restrict background FGS starts for inexact alarms.
            // Keep a user-visible reminder as a safe fallback; no timer service is involved.
            showFallbackNotification(context, note.id, note.title, note.text)
        }
    }

    private fun stopReminder(context: Context, noteId: String) {
        runCatching { NotesStore(context).clearReminder(noteId) }
        NotesReminderScheduler.cancel(context, noteId)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(NotesAlarmService.notificationIdForExternal(noteId))
    }

    private fun showFallbackNotification(context: Context, noteId: String, title: String, text: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            manager.getNotificationChannel(NotesAlarmService.CHANNEL_ID) == null
        ) {
            manager.createNotificationChannel(
                NotificationChannel(NotesAlarmService.CHANNEL_ID, NotesAlarmService.CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val open = PendingIntent.getActivity(
            context, noteId.hashCode(),
            Intent(context, NotesActivity::class.java).putExtra(NotesActivity.EXTRA_NOTE_ID, noteId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getBroadcast(
            context, noteId.hashCode() + 2,
            Intent(context, NotesReminderReceiver::class.java).setAction(ACTION_STOP_REMINDER)
                .putExtra(EXTRA_NOTE_ID, noteId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, NotesAlarmService.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(text.take(140))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_media_pause, "Выключить", stop)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setAutoCancel(false)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NotesAlarmService.notificationIdForExternal(noteId), notification) }
    }

    companion object {
        const val ACTION_NOTE_REMINDER = "com.ivan.ai.notes.ACTION_REMINDER"
        const val ACTION_STOP_REMINDER = "com.ivan.ai.notes.ACTION_STOP_REMINDER"
        const val EXTRA_NOTE_ID = "com.ivan.ai.notes.EXTRA_NOTE_ID"
        const val EXTRA_NOTE_TITLE = "com.ivan.ai.notes.EXTRA_NOTE_TITLE"
        const val EXTRA_NOTE_TEXT = "com.ivan.ai.notes.EXTRA_NOTE_TEXT"
    }
}
