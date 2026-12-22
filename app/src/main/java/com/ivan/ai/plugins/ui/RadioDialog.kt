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
import com.ivan.ai.plugins.radio.RadioPluginBridge
import com.ivan.ai.plugins.radio.RadioStation
import com.ivan.ai.plugins.radio.RadioStationCatalog
import com.ivan.ai.plugins.radio.RadioStationStore
import java.util.concurrent.Executors

class RadioDialog(private val activity: Activity, private val onImportStationPack: (() -> Unit) -> Unit = {}) {
    private val store = RadioStationStore(activity)
    private val io = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var selectedIndex = store.currentIndex()
    private lateinit var stationsList: LinearLayout
    private lateinit var status: TextView
    private lateinit var currentStation: TextView
    private lateinit var dialog: AlertDialog
    private var receiverRegistered = false

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != RadioPluginBridge.ACTION_STATUS || !::status.isInitialized) return
            showStatus(
                intent.getStringExtra(RadioPluginBridge.EXTRA_STATUS).orEmpty(),
                intent.getStringExtra(RadioPluginBridge.EXTRA_DETAIL).orEmpty()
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
        currentStation = TextView(activity).apply {
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(currentStation)

        val search = EditText(activity)
        search.hint = "Название или жанр: jazz, rock, chill"
        search.isSingleLine = true
        search.imeOptions = EditorInfo.IME_ACTION_SEARCH
        search.setOnEditorActionListener { view, actionId, event ->
            val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) {
                searchCatalog(view.text.toString())
                true
            } else false
        }
        root.addView(search)
        root.addView(Button(activity).apply {
            text = "Импортировать список станций (JSON)"
            isAllCaps = false
            setOnClickListener { onImportStationPack { selectedIndex = store.currentIndex(); renderStations() } }
        })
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
        controls.addView(control("Play", RadioPluginBridge.ACTION_PLAY), LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(control("Pause", RadioPluginBridge.ACTION_PAUSE), LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(control("Stop", RadioPluginBridge.ACTION_STOP), LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(control("Next", RadioPluginBridge.ACTION_NEXT), LinearLayout.LayoutParams(0, dp(48), 1f))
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
        ContextCompat.registerReceiver(activity, statusReceiver, IntentFilter(RadioPluginBridge.ACTION_STATUS), RadioPluginBridge.CONTROL_PERMISSION, null,
            ContextCompat.RECEIVER_EXPORTED)
        receiverRegistered = true

        showStatus(RadioPluginBridge.STATUS_STOPPED, "Радио не запущено")
        runCatching { RadioPluginBridge.send(activity, RadioPluginBridge.ACTION_STATUS_QUERY) }
            .onFailure { showStatus(RadioPluginBridge.STATUS_ERROR, it.localizedMessage ?: "Плагин радио не установлен") }
        renderStations()
    }

    private fun showStatus(state: String, detail: String) {
        if (!::status.isInitialized) return
        status.text = if (detail.isBlank()) state else "$state — $detail"
        status.setTextColor(when (state) {
            RadioPluginBridge.STATUS_PLAYING -> 0xFF167A56.toInt()
            RadioPluginBridge.STATUS_ERROR -> 0xFFB42318.toInt()
            RadioPluginBridge.STATUS_PAUSED, RadioPluginBridge.STATUS_STOPPED -> 0xFF666666.toInt()
            else -> 0xFF315A85.toInt()
        })
    }

    private fun renderStations() {
        stationsList.removeAllViews()
        val allStations = store.all()
        selectedIndex = if (allStations.isEmpty()) 0 else selectedIndex.coerceIn(0, allStations.lastIndex)
        currentStation.text = allStations.getOrNull(selectedIndex)?.let { "Текущая станция: ${it.name}" }
            ?: "Текущая станция: не выбрана"
        allStations.forEachIndexed { index, station ->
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
            showStatus(RadioPluginBridge.STATUS_ERROR, "Укажи название станции или жанр для поиска")
            return
        }
        showStatus(RadioPluginBridge.STATUS_CONNECTING, "Каталог ищет станции и проверяет доступность потоков…")
        io.execute {
            val result = runCatching { RadioStationCatalog.search(query) }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed || !::status.isInitialized) return@runOnUiThread
                result.onSuccess { found ->
                    if (found.isEmpty()) {
                        showStatus(RadioPluginBridge.STATUS_ERROR, "По запросу «$query» не найдено доступных аудиопотоков")
                    } else {
                        found.forEach { station -> runCatching { store.add(station.name, station.streamUrl, station.genre) } }
                        selectedIndex = store.all().lastIndex
                        renderStations()
                        showStatus("Found", "Добавлено проверенных станций: ${found.size}")
                        Toast.makeText(activity, "Найдено станций: ${found.size}", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure {
                    showStatus(RadioPluginBridge.STATUS_ERROR, "Каталог: ${it.localizedMessage ?: "нет соединения"}")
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
                    showStatus(RadioPluginBridge.STATUS_ERROR, "Требуется название и корректная HTTPS-ссылка")
                    return@setPositiveButton
                }
                showStatus(RadioPluginBridge.STATUS_CONNECTING, "Проверка доступности потока…")
                io.execute {
                    val failure = RadioStationCatalog.checkStream(stream)
                    activity.runOnUiThread {
                        if (activity.isFinishing || activity.isDestroyed || !::status.isInitialized) return@runOnUiThread
                        if (failure != null) {
                            showStatus(RadioPluginBridge.STATUS_ERROR, failure)
                            return@runOnUiThread
                        }
                        runCatching { store.add(stationName, stream) }
                            .onSuccess {
                                selectedIndex = store.all().lastIndex
                                renderStations()
                                showStatus("Found", "Станция проверена и добавлена")
                            }
                            .onFailure { showStatus(RadioPluginBridge.STATUS_ERROR, it.localizedMessage ?: "Не удалось сохранить станцию") }
                    }
                }
            }.show()
    }

    private fun play(station: RadioStation) {
        store.setCurrentIndex(selectedIndex)
        try {
            RadioPluginBridge.send(activity, RadioPluginBridge.ACTION_PLAY, station.name, station.streamUrl)
            showStatus(RadioPluginBridge.STATUS_CONNECTING, "Подключение к ${station.name}")
        } catch (e: Exception) {
            showStatus(RadioPluginBridge.STATUS_ERROR, e.localizedMessage ?: "Плагин радио не установлен")
        }
    }

    private fun send(action: String) {
        try {
            val all = store.all()
            val station = all.getOrNull(selectedIndex)
            when (action) {
                RadioPluginBridge.ACTION_NEXT -> {
                    if (all.isNotEmpty()) {
                        val nextIndex = (selectedIndex + 1) % all.size
                        val next = all[nextIndex]
                        selectedIndex = nextIndex
                        store.setCurrentIndex(nextIndex)
                        RadioPluginBridge.send(activity, RadioPluginBridge.ACTION_PLAY, next.name, next.streamUrl)
                    }
                }
                RadioPluginBridge.ACTION_PREVIOUS -> {
                    if (all.isNotEmpty()) {
                        val previousIndex = (selectedIndex - 1 + all.size) % all.size
                        val previous = all[previousIndex]
                        selectedIndex = previousIndex
                        store.setCurrentIndex(previousIndex)
                        RadioPluginBridge.send(activity, RadioPluginBridge.ACTION_PLAY, previous.name, previous.streamUrl)
                    }
                }
                else -> RadioPluginBridge.send(activity, action, station?.name, station?.streamUrl)
            }
        } catch (e: Exception) {
            showStatus(RadioPluginBridge.STATUS_ERROR, "Команда плагина: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

    companion object {
        private const val SERVICE_START_RETRIES = 2
        private const val SERVICE_RETRY_DELAY_MS = 650L
    }
}
