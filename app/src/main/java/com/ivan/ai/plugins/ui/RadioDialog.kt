package com.ivan.ai.plugins.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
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
    private val mainHandler = Handler(Looper.getMainLooper())
    private var selectedIndex = store.currentIndex()
    private lateinit var stationsList: LinearLayout
    private lateinit var status: TextView
    private lateinit var dialog: AlertDialog
    private var receiverRegistered = false

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != RadioPlaybackService.ACTION_STATUS || !::status.isInitialized) return
            showStatus(
                intent.getStringExtra(RadioPlaybackService.EXTRA_STATUS).orEmpty(),
                intent.getStringExtra(RadioPlaybackService.EXTRA_DETAIL).orEmpty()
            )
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

        val search = EditText(activity).apply {
            hint = "Название или жанр: jazz, rock, chill"
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, actionId, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) {
                    searchCatalog(text.toString())
                    true
                } else false
            }
        }
        root.addView(search)
        root.addView(Button(activity).apply {
            text = "Найти станции в каталоге"
            isAllCaps = false
            setOnClickListener { searchCatalog(search.text.toString()) }
        })
        stationsList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(stationsList)
        root.addView(Button(activity).apply {
            text = "＋ Добавить свою HTTPS-ссылку"
            isAllCaps = false
            setOnClickListener { addStation() }
        })

        val controls = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        fun control(label: String, action: String) = Button(activity).apply {
            text = label
            isAllCaps = false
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
            mainHandler.removeCallbacksAndMessages(null)
            io.shutdownNow()
        }
        dialog.show()
        ContextCompat.registerReceiver(activity, statusReceiver, IntentFilter(RadioPlaybackService.ACTION_STATUS),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true

        val prefs = activity.getSharedPreferences(RadioPlaybackService.STATUS_PREFS, Activity.MODE_PRIVATE)
        val savedState = prefs.getString(RadioPlaybackService.KEY_STATE, RadioPlaybackService.STATUS_STOPPED).orEmpty()
        val savedDetail = prefs.getString(RadioPlaybackService.KEY_DETAIL, "Радио не запущено").orEmpty()
        showStatus(savedState, savedDetail)
        renderStations()
    }

    private fun showStatus(state: String, detail: String) {
        if (!::status.isInitialized) return
        status.text = if (detail.isBlank()) state else "$state — $detail"
        status.setTextColor(when (state) {
            RadioPlaybackService.STATUS_PLAYING -> 0xFF167A56.toInt()
            RadioPlaybackService.STATUS_ERROR -> 0xFFB42318.toInt()
            RadioPlaybackService.STATUS_PAUSED, RadioPlaybackService.STATUS_STOPPED -> 0xFF666666.toInt()
            else -> 0xFF315A85.toInt()
        })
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
                text = station.name
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
            })
            card.addView(TextView(activity).apply { text = station.genre; textSize = 12f })
            card.addView(Button(activity).apply {
                text = "▶ Play"
                isAllCaps = false
                setOnClickListener {
                    selectedIndex = index
                    store.setCurrentIndex(index)
                    play(station)
                    renderStations()
                }
            })
            stationsList.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
    }

    private fun searchCatalog(query: String) {
        if (query.isBlank()) {
            showStatus(RadioPlaybackService.STATUS_ERROR, "Укажи название станции или жанр для поиска")
            return
        }
        showStatus(RadioPlaybackService.STATUS_CONNECTING, "Каталог ищет станции и проверяет доступность потоков…")
        io.execute {
            val result = runCatching { RadioStationCatalog.search(query) }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed || !::status.isInitialized) return@runOnUiThread
                result.onSuccess { found ->
                    if (found.isEmpty()) {
                        showStatus(RadioPlaybackService.STATUS_ERROR, "По запросу «$query» не найдено доступных аудиопотоков")
                    } else {
                        found.forEach { station -> runCatching { store.add(station.name, station.streamUrl) } }
                        selectedIndex = store.all().lastIndex
                        renderStations()
                        showStatus("Found", "Добавлено проверенных станций: ${found.size}")
                        Toast.makeText(activity, "Найдено станций: ${found.size}", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure {
                    showStatus(RadioPlaybackService.STATUS_ERROR, "Каталог: ${it.localizedMessage ?: "нет соединения"}")
                }
            }
        }
    }

    private fun addStation() {
        val name = EditText(activity).apply { hint = "Название станции" }
        val url = EditText(activity).apply {
            hint = "HTTPS URL аудиопотока"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), 0)
            addView(name)
            addView(url)
        }
        AlertDialog.Builder(activity).setTitle("Добавить радиостанцию").setView(box)
            .setNegativeButton("Отмена", null).setPositiveButton("Проверить и добавить") { _, _ ->
                val stationName = name.text.toString().trim()
                val stream = url.text.toString().trim()
                if (stationName.isBlank() || !RadioStation.isValidStreamUrl(stream)) {
                    showStatus(RadioPlaybackService.STATUS_ERROR, "Требуется название и корректная HTTPS-ссылка")
                    return@setPositiveButton
                }
                showStatus(RadioPlaybackService.STATUS_CONNECTING, "Проверка доступности потока…")
                io.execute {
                    val failure = RadioStationCatalog.checkStream(stream)
                    activity.runOnUiThread {
                        if (activity.isFinishing || activity.isDestroyed || !::status.isInitialized) return@runOnUiThread
                        if (failure != null) {
                            showStatus(RadioPlaybackService.STATUS_ERROR, failure)
                            return@runOnUiThread
                        }
                        runCatching { store.add(stationName, stream) }
                            .onSuccess {
                                selectedIndex = store.all().lastIndex
                                renderStations()
                                showStatus("Found", "Станция проверена и добавлена")
                            }
                            .onFailure { showStatus(RadioPlaybackService.STATUS_ERROR, it.localizedMessage ?: "Не удалось сохранить станцию") }
                    }
                }
            }.show()
    }

    private fun play(station: RadioStation) {
        store.setCurrentIndex(selectedIndex)
        val intent = Intent(activity, RadioPlaybackService::class.java).setAction(RadioPlaybackService.ACTION_PLAY)
            .putExtra(RadioPlaybackService.EXTRA_NAME, station.name)
            .putExtra(RadioPlaybackService.EXTRA_URL, station.streamUrl)
        startPlaybackService(intent, 0, station.name)
    }

    private fun startPlaybackService(intent: Intent, attempt: Int, station: String) {
        try {
            ContextCompat.startForegroundService(activity, intent)
            showStatus(RadioPlaybackService.STATUS_CONNECTING, "Запуск службы: $station")
        } catch (e: Exception) {
            val reason = e.localizedMessage ?: e.javaClass.simpleName
            if (attempt < SERVICE_START_RETRIES && !activity.isFinishing && !activity.isDestroyed) {
                showStatus(RadioPlaybackService.STATUS_BUFFERING, "Сбой запуска службы ($reason). Повтор ${attempt + 1}/$SERVICE_START_RETRIES…")
                mainHandler.postDelayed({ startPlaybackService(intent, attempt + 1, station) }, SERVICE_RETRY_DELAY_MS * (attempt + 1))
            } else {
                showStatus(RadioPlaybackService.STATUS_ERROR, "Не удалось запустить RadioPlaybackService: $reason")
            }
        }
    }

    private fun send(action: String) {
        val intent = Intent(activity, RadioPlaybackService::class.java).setAction(action)
            .putExtra(RadioPlaybackService.EXTRA_INDEX, selectedIndex)
        try {
            if (action == RadioPlaybackService.ACTION_STOP || action == RadioPlaybackService.ACTION_PAUSE) {
                activity.startService(intent)
            } else {
                ContextCompat.startForegroundService(activity, intent)
            }
        } catch (e: Exception) {
            showStatus(RadioPlaybackService.STATUS_ERROR, "Команда службы: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

    companion object {
        private const val SERVICE_START_RETRIES = 2
        private const val SERVICE_RETRY_DELAY_MS = 650L
    }
}
