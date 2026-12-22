package com.ivan.ai.plugins.timers

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject

object TimerEngine {
    private const val PREFS = "ivan_timer_engine_v2"
    private const val MAX_TIMERS = 5
    private val handler = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private val timers = linkedMapOf<Long, TimerSnapshot>()
    private var nextId = 1L
    private val tick = object : Runnable {
        override fun run() {
            val context = app ?: return
            val now = System.currentTimeMillis()
            val finished = timers.values.filter { !it.isPaused && it.endAtEpochMillis > 0L && it.endAtEpochMillis <= now }
            if (finished.isNotEmpty()) {
                finished.forEach { timers.remove(it.id) }
                persist(); publish()
                val names = finished.joinToString(", ") { "#${it.id} «${it.label}»" }
                val intent = Intent(context, TimerAlarmService::class.java).apply {
                    action = TimerAlarmService.ACTION_START
                    putExtra(TimerAlarmService.EXTRA_TITLE, if (finished.size == 1) "Таймер завершён" else "Завершено таймеров: ${finished.size}")
                    putExtra(TimerAlarmService.EXTRA_TEXT, "$names — время вышло.")
                }
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
            }
            if (timers.values.any { !it.isPaused }) {
                publish()
                handler.postDelayed(this, 1000L)
            }
        }
    }

    @Synchronized fun initialize(context: Context) {
        app = context.applicationContext
        timers.clear()
        val prefs = app!!.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        nextId = prefs.getLong("next_id", 1L).coerceAtLeast(1L)
        runCatching {
            val array = JSONArray(prefs.getString("timers", "[]"))
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val snapshot = TimerSnapshot(
                    o.getLong("id"), o.optString("label", "Таймер"),
                    o.optLong("remaining", 0L).coerceAtLeast(0L),
                    o.optBoolean("paused", false), o.optLong("endAt", 0L)
                )
                if (snapshot.isPaused && snapshot.remainingMillis > 0L ||
                    !snapshot.isPaused && snapshot.endAtEpochMillis > System.currentTimeMillis()) timers[snapshot.id] = snapshot
            }
        }
        persist(); publish(); schedule()
    }

    @Synchronized fun execute(command: TimerCommand): String {
        if (app == null) return "Сервис таймеров ещё не инициализирован. Открой приложение и повтори команду."
        return when (command) {
            is TimerCommand.Start -> {
                if (command.durationMillis !in 1000L..86400000L) return "Длительность должна быть от 1 секунды до 24 часов."
                if (timers.size >= MAX_TIMERS) return "Уже запущено 5 таймеров. Останови один из них: " +
                    timers.values.joinToString(", ") { "#${it.id} «${it.label}»" } + "."
                val id = nextId++
                val item = TimerSnapshot(id, command.label.ifBlank { "Таймер" }, command.durationMillis, false,
                    System.currentTimeMillis() + command.durationMillis)
                timers[id] = item; persist(); publish(); schedule()
                "Запущен таймер #$id «${item.label}» на ${formatRemaining(item.remainingMillis)}. Всего таймеров: ${timers.size} из $MAX_TIMERS."
            }
            is TimerCommand.ShowPresets -> if (command.titles.isEmpty()) "В пакете таймеров нет пресетов. Укажи длительность." else
                "Доступные пресеты таймера: " + command.titles.joinToString(", ") { "«$it»" } + "."
            is TimerCommand.Pause -> mutate(command.id, "поставлен на паузу") { item ->
                if (item.isPaused) null else item.copy(remainingMillis = (item.endAtEpochMillis - System.currentTimeMillis()).coerceAtLeast(0L), isPaused = true, endAtEpochMillis = 0L)
            }
            is TimerCommand.Resume -> mutate(command.id, "продолжен") { item ->
                if (!item.isPaused || item.remainingMillis <= 0L) null else item.copy(isPaused = false, endAtEpochMillis = System.currentTimeMillis() + item.remainingMillis)
            }
            is TimerCommand.Stop -> {
                val target = resolve(command.id) ?: return missingOrAmbiguous(command.id)
                timers.remove(target.id); persist(); publish(); schedule()
                "Таймер #${target.id} «${target.label}» остановлен. Осталось таймеров: ${timers.size}."
            }
            TimerCommand.Status -> status()
        }
    }

    private fun mutate(id: Long?, action: String, transform: (TimerSnapshot) -> TimerSnapshot?): String {
        val target = resolve(id) ?: return missingOrAmbiguous(id)
        val changed = transform(target) ?: return "Таймер #${target.id} «${target.label}» уже в этом состоянии."
        timers[target.id] = changed; persist(); publish(); schedule()
        val left = if (changed.isPaused) changed.remainingMillis else changed.endAtEpochMillis - System.currentTimeMillis()
        return "Таймер #${target.id} «${target.label}» $action. Осталось ${formatRemaining(left)}."
    }

    private fun resolve(id: Long?): TimerSnapshot? {
        if (id != null) return timers[id]
        return if (timers.size == 1) timers.values.first() else null
    }
    private fun missingOrAmbiguous(id: Long?): String = if (id != null) "Таймер #$id не найден." else if (timers.isEmpty())
        "Активных таймеров нет." else "Уточни ID таймера. Сейчас запущены: " + timers.values.joinToString(", ") { "#${it.id} «${it.label}»" } + "."
    private fun status(): String = if (timers.isEmpty()) "Активных таймеров нет." else
        "Таймеры (${timers.size}/$MAX_TIMERS): " + timers.values.joinToString("; ") { item ->
            val left = if (item.isPaused) item.remainingMillis else (item.endAtEpochMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            "#${item.id} «${item.label}» — ${formatRemaining(left)}" + if (item.isPaused) " (пауза)" else ""
        } + "."

    @Synchronized fun pause(id: Long? = null) { execute(TimerCommand.Pause(id)) }
    @Synchronized fun resume(id: Long? = null) { execute(TimerCommand.Resume(id)) }
    @Synchronized fun stop(id: Long? = null) { execute(TimerCommand.Stop(id)) }

    @Synchronized fun stopAll() {
        timers.clear(); persist(); publish(); handler.removeCallbacks(tick)
        app?.let { it.stopService(Intent(it, TimerAlarmService::class.java)) }
    }

    private fun schedule() {
        handler.removeCallbacks(tick)
        if (timers.values.any { !it.isPaused }) handler.postDelayed(tick, 1000L)
    }
    private fun publish() {
        val now = System.currentTimeMillis()
        val all = timers.values.map { it.copy(remainingMillis = if (it.isPaused) it.remainingMillis else (it.endAtEpochMillis - now).coerceAtLeast(0L)) }
        TimerStateFlow.publish(all)
    }
    private fun persist() {
        val array = JSONArray()
        timers.values.forEach { item -> array.put(JSONObject().put("id", item.id).put("label", item.label)
            .put("remaining", item.remainingMillis).put("paused", item.isPaused).put("endAt", item.endAtEpochMillis)) }
        app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()
            ?.putString("timers", array.toString())?.putLong("next_id", nextId)?.apply()
    }
    private fun formatRemaining(milliseconds: Long): String {
        val total = (milliseconds.coerceAtLeast(0L) + 999L) / 1000L
        val minutes = total / 60L
        val seconds = total % 60L
        return if (minutes > 0L) "$minutes мин $seconds сек" else "$seconds сек"
    }
}
