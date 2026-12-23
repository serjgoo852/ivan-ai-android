package com.ivan.ai.plugins.notes

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build

/** Dedicated reminder alarms. This deliberately does not use the timer engine/service. */
object NotesReminderScheduler {
    enum class Mode { EXACT, INEXACT }

    fun schedule(context: Context, note: NoteRecord): Mode? {
        val at = note.reminderAt ?: return null
        if (at <= System.currentTimeMillis()) return null
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = pendingIntent(context, note.id, note.title, note.text)
        val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        if (exactAllowed) {
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                return Mode.EXACT
            } catch (_: SecurityException) {
                // Continue below using the inexact API on restricted Huawei/Android builds.
            }
        }
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        return Mode.INEXACT
    }

    fun cancel(context: Context, noteId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = pendingIntent(context, noteId, "", "")
        alarmManager.cancel(pending)
        pending.cancel()
        NotesAlarmService.stop(context, noteId)
    }

    private fun pendingIntent(context: Context, noteId: String, title: String, text: String): PendingIntent {
        val intent = Intent(context, NotesReminderReceiver::class.java).apply {
            action = NotesReminderReceiver.ACTION_NOTE_REMINDER
            data = Uri.parse("ivan-notes://reminder/$noteId")
            putExtra(NotesReminderReceiver.EXTRA_NOTE_ID, noteId)
            putExtra(NotesReminderReceiver.EXTRA_NOTE_TITLE, title)
            putExtra(NotesReminderReceiver.EXTRA_NOTE_TEXT, text.take(180))
        }
        return PendingIntent.getBroadcast(
            context, noteId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
