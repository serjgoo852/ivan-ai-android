package com.ivan.ai.plugins.timers

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.ivan.ai.MainActivity

object TimerEngine {
    private const val PREFS = "ivan_timer_engine_v1"
    private const val CHANNEL = "ivan_timer_complete"
    private const val NOTIFICATION_ID = 2207
    private val handler = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var endAt = 0L
    private var remaining = 0L
    private var label = "Таймер"
    private var paused = false
    private val tick = object : Runnable {
        override fun run() {
            val context = app ?: return
            if (paused || endAt <= 0L) return
            val left = (endAt - System.currentTimeMillis()).coerceAtLeast(0L)
            if (left == 0L) {
                clear()
                notifyFinished(context)
            } else {
                remaining = left
                persist()
                publish()
                handler.postDelayed(this, 1000L)
            }
        }
    }

    @Synchronized fun initialize(context: Context) {
        app = context.applicationContext
        createChannel()
        val prefs = app!!.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        label = prefs.getString("label", "Таймер") ?: "Таймер"
        paused = prefs.getBoolean("paused", false)
        remaining = prefs.getLong("remaining", 0L).coerceAtLeast(0L)
        endAt = prefs.getLong("end_at", 0L).coerceAtLeast(0L)
        if (!paused && endAt > 0L) {
            if (endAt <= System.currentTimeMillis()) {
                clear()
                notifyFinished(app!!)
            } else {
                remaining = endAt - System.currentTimeMillis()
                publish()
                schedule()
            }
        } else if (paused && remaining > 0L) publish() else clear()
    }

    @Synchronized fun execute(command: TimerCommand): String {
        if (app == null) return "Сервис таймера ещё не инициализирован. Открой приложение и повтори команду."
        return when (command) {
            is TimerCommand.Start -> {
                if (command.durationMillis !in 1000L..86400000L) {
                    return "Не удалось запустить таймер: длительность должна быть от 1 секунды до 24 часов."
                }
                val previousLabel = label
                val hadActiveTimer = (paused && remaining > 0L) || (endAt > 0L && endAt > System.currentTimeMillis())
                handler.removeCallbacks(tick)
                label = command.label.ifBlank { "Таймер" }
                remaining = command.durationMillis
                paused = false
                endAt = System.currentTimeMillis() + remaining
                persist(); publish(); schedule()
                val durationText = formatRemaining(command.durationMillis)
                if (hadActiveTimer) {
                    "Предыдущий таймер «$previousLabel» заменён. Запущен таймер «$label» — $durationText."
                } else {
                    "Запущен таймер «$label» — $durationText."
                }
            }
            is TimerCommand.ShowPresets -> {
                if (command.titles.isEmpty()) {
                    "В пакете таймеров нет пресетов. Укажи длительность, например: «Запусти таймер на 5 минут»."
                } else {
                    "Доступные пресеты таймера: " + command.titles.joinToString(", ") { "«$it»" } +
                        ". Скажи, например: «Запусти таймер чай»."
                }
            }
            TimerCommand.Pause -> {
                if (endAt <= 0L || paused) "Активного таймера нет." else {
                    remaining = (endAt - System.currentTimeMillis()).coerceAtLeast(0L)
                    paused = true; endAt = 0L; handler.removeCallbacks(tick)
                    persist(); publish(); "Таймер на паузе."
                }
            }
            TimerCommand.Resume -> {
                if (!paused || remaining <= 0L) "Нет таймера на паузе." else {
                    paused = false; endAt = System.currentTimeMillis() + remaining
                    persist(); publish(); schedule(); "Таймер продолжен."
                }
            }
            TimerCommand.Stop -> { clear(); "Таймер остановлен." }
            TimerCommand.Status -> {
                val left = when {
                    paused -> remaining
                    endAt > 0L -> (endAt - System.currentTimeMillis()).coerceAtLeast(0L)
                    else -> 0L
                }
                if (left <= 0L) "Активного таймера нет."
                else "Текущий таймер «$label»: осталось ${formatRemaining(left)}${if (paused) " (пауза)" else ""}."
            }
        }
    }

    @Synchronized fun pause() { execute(TimerCommand.Pause) }
    @Synchronized fun resume() { execute(TimerCommand.Resume) }
    @Synchronized fun stop() { clear() }

    private fun formatRemaining(milliseconds: Long): String {
        val totalSeconds = (milliseconds + 999L) / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return when {
            minutes > 0L && seconds > 0L -> "$minutes мин $seconds сек"
            minutes > 0L -> "$minutes мин"
            else -> "$seconds сек"
        }
    }

    private fun schedule() { handler.removeCallbacks(tick); handler.postDelayed(tick, 1000L) }
    private fun publish() {
        val left = if (paused) remaining else (endAt - System.currentTimeMillis()).coerceAtLeast(0L)
        TimerStateFlow.publish(TimerSnapshot(label, left, paused, endAt))
    }
    private fun persist() {
        app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()
            ?.putString("label", label)?.putBoolean("paused", paused)
            ?.putLong("remaining", remaining)?.putLong("end_at", endAt)?.apply()
    }
    private fun clear() {
        handler.removeCallbacks(tick)
        endAt = 0L; remaining = 0L; paused = false
        app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.clear()?.apply()
        TimerStateFlow.publish(null)
    }
    private fun createChannel() {
        val context = app ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Таймеры", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }
    private fun notifyFinished(context: Context) {
        val open = PendingIntent.getActivity(context, 2207, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL).setSmallIcon(com.ivan.ai.R.drawable.ic_notification_ivan)
                .setContentTitle("Таймер завершён").setContentText("$label: время вышло.")
                .setAutoCancel(true).setContentIntent(open).build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context).setSmallIcon(com.ivan.ai.R.drawable.ic_notification_ivan)
                .setContentTitle("Таймер завершён").setContentText("$label: время вышло.")
                .setAutoCancel(true).setContentIntent(open).build()
        }
        context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }
}
