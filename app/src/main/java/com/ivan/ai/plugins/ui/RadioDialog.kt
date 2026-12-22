package com.ivan.ai.plugins.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.ivan.ai.plugins.radio.RadioPlaybackService
import com.ivan.ai.plugins.radio.RadioStation
import com.ivan.ai.plugins.radio.RadioStationCatalog
import com.ivan.ai.plugins.radio.RadioStationStore
import java.util.concurrent.Executors

class RadioDialog(private val activity: Activity) {
    private val store = RadioStationStore(activity)
    private val io = Executors.newSingleThreadExecutor()
    private var selectedIndex = store.currentIndex()
    private lateinit var stationsList: LinearLayout
    private lateinit var status: TextView
    private lateinit var dialog: AlertDialog
    private var receiverRegistered = false

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != RadioPlaybackService.ACTION_STATUS || !::status.isInitialized) return
            val state = intent.getStringExtra(RadioPlaybackService.EXTRA_STATUS).orEmpty()
            val detail = intent.getStringExtra(RadioPlaybackService.EXTRA_DETAIL).orEmpty()
            status.text = "$state — $detail"
            status.setTextColor(when (state) {
                RadioPlaybackService.STATUS_PLAYING -> 0xFF167A56.toInt()
                RadioPlaybackService.STATUS_ERROR -> 0xFFB42318.toInt()
                else -> 0xFF315A85.toInt()
            })
        }
    }

    fun show() {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(8))
        }
        status = TextView(activity).apply {
            text = "Stopped — выбери станцию или выполни поиск"
            textSize = 13f
            setPadding(0, 0, 0, dp(10))
        }
        root.addView(status)
        val search = EditText(activity).apply { hint = "Поиск по названию или жанру (jazz, rock, chill)" }
        root.addView(search)
        root.addView(Button(activity).apply {
            text = "Найти станции в каталоге"; isAllCaps = false
            setOnClickListener { searchCatalog(search.text.toString()) }
        })
        stationsList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(stationsList)
        root.addView(Button(activity).apply {
            text = "＋ Добавить свою HTTPS-ссылку"; isAllCaps = false
            setOnClickListener { addStation() }
        })
        val controls = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        fun control(label: String, action: String) = Button(activity).apply {
            text = label; isAllCaps = false
            setOnClickListener { send(action) }
        }
        controls.addView(control("Prev", RadioPlaybackService.ACTION_PREVIOUS), LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(control("Pause", RadioPlaybackService.ACTION_PAUSE), LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(control("Stop", RadioPlaybackService.ACTION_STOP), LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(control("Next", RadioPlaybackService.ACTION_NEXT), LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(controls)
        val scroll = ScrollView(activity).apply { addView(root, ViewGroup.LayoutParams(-1, -2)) }
        dialog = AlertDialog.Builder(activity).setTitle("Интернет-радио").setView(scroll)
            .setPositiveButton("Закрыть", null).create()
        dialog.setOnDismissListener {
            if (receiverRegistered) {
                runCatching { activity.unregisterReceiver(statusReceiver) }
                receiverRegistered = false
            }
            io.shutdownNow()
        }
        dialog.show()
        ContextCompat.registerReceiver(activity, statusReceiver, IntentFilter(RadioPlaybackService.ACTION_STATUS),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
        val prefs = activity.getSharedPreferences(RadioPlaybackService.STATUS_PREFS, Activity.MODE_PRIVATE)
        val savedState = prefs.getString(RadioPlaybackService.KEY_STATE, RadioPlaybackService.STATUS_STOPPED).orEmpty()
        val savedDetail = prefs.getString(RadioPlaybackService.KEY_DETAIL, "Радио не запущено").orEmpty()
        status.text = "$savedState — $savedDetail"
        status.setTextColor(if (savedState == RadioPlaybackService.STATUS_ERROR) 0xFFB42318.toInt() else if (savedState == RadioPlaybackService.STATUS_PLAYING) 0xFF167A56.toInt() else 0xFF315A85.toInt())
        renderStations()
    }

    private fun renderStations() {
        stationsList.removeAllViews()
        store.all().forEachIndexed { index, station ->
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setBackgroundColor(if (index == selectedIndex) 0xFFE2ECF8.toInt() else 0xFFF0F4F8.toInt())
            }
            card.addView(TextView(activity).apply {
                text = station.name; textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            })
            card.addView(TextView(activity).apply { text = station.genre; textSize = 12f })
            card.addView(Button(activity).apply {
                text = "▶ Play"; isAllCaps = false
                setOnClickListener { selectedIndex = index; store.setCurrentIndex(index); play(station); renderStations() }
            })
            stationsList.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
    }

    private fun searchCatalog(query: String) {
        if (query.isBlank()) { status.text = "Укажи название станции или жанр"; return }
        status.text = "Connecting — поиск станций и проверка доступности потоков…"
        io.execute {
            val result = runCatching { RadioStationCatalog.search(query) }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed || !::status.isInitialized) return@runOnUiThread
                result.onSuccess { found ->
                    if (found.isEmpty()) status.text = "Error — доступных HTTPS-потоков по запросу не найдено"
                    else {
                        found.forEach { runCatching { store.add(it.name, it.streamUrl) } }
                        selectedIndex = store.all().lastIndex
                        renderStations()
                        status.text = "Found — добавлено проверенных станций: ${found.size}"
                        Toast.makeText(activity, "Найдено станций: ${found.size}", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure { status.text = "Error — каталог: ${it.localizedMessage ?: "нет соединения"}" }
            }
        }
    }

    private fun addStation() {
        val name = EditText(activity).apply { hint = "Название станции" }
        val url = EditText(activity).apply { hint = "HTTPS URL аудиопотока" }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), 0)
            addView(name); addView(url)
        }
        AlertDialog.Builder(activity).setTitle("Добавить радиостанцию").setView(box)
            .setNegativeButton("Отмена", null).setPositiveButton("Проверить и добавить") { _, _ ->
                val stationName = name.text.toString().trim()
                val stream = url.text.toString().trim()
                if (stationName.isBlank() || !RadioStation.isValidStreamUrl(stream)) {
                    status.text = "Error — требуется название и корректная HTTPS-ссылка"
                    return@setPositiveButton
                }
                status.text = "Connecting — проверка доступности потока…"
                io.execute {
                    val reachable = RadioStationCatalog.isStreamReachable(stream)
                    activity.runOnUiThread {
                        if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                        if (!reachable) {
                            status.text = "Error — поток недоступен или сервер не ответил"
                            return@runOnUiThread
                        }
                        runCatching { store.add(stationName, stream) }
                            .onSuccess {
                                selectedIndex = store.all().lastIndex
                                renderStations()
                                status.text = "Found — станция проверена и добавлена"
                            }.onFailure { status.text = "Error — ${it.localizedMessage}" }
                    }
                }
            }.show()
    }

    private fun play(station: RadioStation) {
        store.setCurrentIndex(selectedIndex)
        val intent = Intent(activity, RadioPlaybackService::class.java).setAction(RadioPlaybackService.ACTION_PLAY)
            .putExtra(RadioPlaybackService.EXTRA_NAME, station.name)
            .putExtra(RadioPlaybackService.EXTRA_URL, station.streamUrl)
        try {
            ContextCompat.startForegroundService(activity, intent)
            status.text = "Connecting — ${station.name}"
        } catch (e: Exception) {
            status.text = "Error — запуск сервиса: ${e.localizedMessage ?: e.javaClass.simpleName}"
        }
    }

    private fun send(action: String) {
        val intent = Intent(activity, RadioPlaybackService::class.java).setAction(action)
            .putExtra(RadioPlaybackService.EXTRA_INDEX, selectedIndex)
        try {
            if (action == RadioPlaybackService.ACTION_STOP || action == RadioPlaybackService.ACTION_PAUSE) activity.startService(intent)
            else ContextCompat.startForegroundService(activity, intent)
        } catch (e: Exception) {
            status.text = "Error — команда сервиса: ${e.localizedMessage ?: e.javaClass.simpleName}"
        }
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}
