package com.ivan.ai.plugins.notes

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ivan.ai.plugins.ui.NotesActivity

class NotesReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_NOTE_REMINDER -> intent?.let { showReminder(context, it) }
        }
    }

    private fun showReminder(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_NOTE_ID) ?: return
        val note = runCatching { NotesStore(context).all().firstOrNull { it.id == id } }.getOrNull() ?: return
        val dueAt = note.reminderAt ?: return
        if (dueAt > System.currentTimeMillis()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            android.util.Log.w("IvanAI.NotesReminder", "NOTIFICATION_PERMISSION_NOT_GRANTED")
            return
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            android.util.Log.w("IvanAI.NotesReminder", "NOTIFICATIONS_DISABLED_IN_SYSTEM_SETTINGS")
            return
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Уведомления о запланированных заметках"
                }
            )
        }
        val open = Intent(context, NotesActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP

        }
        val content = PendingIntent.getActivity(
            context, note.id.hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(note.title)
            .setContentText(note.text.take(120))
            .setStyle(NotificationCompat.BigTextStyle().bigText(note.text))
            .setContentIntent(content)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(note.id.hashCode(), notification) }
            .onFailure { error -> android.util.Log.e("IvanAI.NotesReminder", "NOTIFICATION_POST_FAILED:${note.id}", error) }
    }

    companion object {
        const val ACTION_NOTE_REMINDER = "com.ivan.ai.notes.ACTION_REMINDER"
        const val EXTRA_NOTE_ID = "com.ivan.ai.notes.EXTRA_NOTE_ID"
        const val EXTRA_NOTE_TITLE = "com.ivan.ai.notes.EXTRA_NOTE_TITLE"
        const val EXTRA_NOTE_TEXT = "com.ivan.ai.notes.EXTRA_NOTE_TEXT"
        const val CHANNEL_ID = "ivan_notes_reminders"
        const val CHANNEL_NAME = "Напоминания о заметках"
    }
}

/** Rebuild app-private reminder alarms after Android clears them during reboot. */
class NotesReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val pendingResult = goAsync()
        val task = Runnable {
            try {
                runCatching {
                    NotesStore(context.applicationContext).all()
                        .filter { it.reminderAt != null && it.reminderAt > System.currentTimeMillis() }
                        .forEach { note ->
                            runCatching { NotesReminderScheduler.schedule(context.applicationContext, note) }
                                .onFailure { error ->
                                    android.util.Log.e("IvanAI.NotesReminder", "BOOT_RESCHEDULE_FAILED:${note.id}", error)
                                }
                        }
                }.onFailure { error ->
                    android.util.Log.e("IvanAI.NotesReminder", "BOOT_RESCHEDULE_FAILED", error)
                }
            } finally {
                runCatching { pendingResult.finish() }
                    .onFailure { error ->
                        android.util.Log.e("IvanAI.NotesReminder", "BOOT_RECEIVER_FINISH_FAILED", error)
                    }
            }
        }
        try {
            Thread(task, "IvanNotesBootReschedule").start()
        } catch (error: Throwable) {
            android.util.Log.e("IvanAI.NotesReminder", "BOOT_RESCHEDULE_THREAD_START_FAILED", error)
            runCatching { pendingResult.finish() }
                .onFailure { finishError ->
                    android.util.Log.e("IvanAI.NotesReminder", "BOOT_RECEIVER_FINISH_FAILED", finishError)
                }
        }
    }
}
