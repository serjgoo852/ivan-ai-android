package com.ivan.ai.plugins.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.AudioManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.animation.ValueAnimator
import android.view.animation.DecelerateInterpolator
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.ivan.ai.plugins.radio.RadioPluginBridge
import com.ivan.ai.plugins.radio.RadioPlaybackState
import com.ivan.ai.plugins.radio.RadioStation
import com.ivan.ai.plugins.radio.RadioStationCatalog
import com.ivan.ai.plugins.radio.RadioStationStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class RadioDialog(private val activity: Activity, private val onImportStationPack: (() -> Unit) -> Unit = {}) {
    private val store = RadioStationStore(activity)
    private val io = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var selectedIndex = store.currentIndex()
    private lateinit var stationsList: LinearLayout
    private lateinit var status: TextView
    private lateinit var currentStation: TextView
    private lateinit var playPauseButton: Button
    private lateinit var toolsPanel: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var dialog: AlertDialog
    private val stateScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateSubscription: Job? = null
    private var currentState = RadioPluginBridge.STATUS_STOPPED
    private var lastDiagnostic = "Радио ещё не запускалось."

    fun show(fullscreen: Boolean = false, onFullscreenDismiss: (() -> Unit)? = null) {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(14), dp(12), dp(14), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF10263F.toInt(), 0xFF173B55.toInt(), 0xFF102B43.toInt())
            ).apply { cornerRadius = if (fullscreen) 0f else dp(18).toFloat() }
        }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(activity).apply {
            text = "ИНТЕРНЕТ-РАДИО"
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        header.addView(Button(activity).apply {
            text = "Закрыть"
            minHeight = dp(40)
            styleButton(this, primary = true)
            setDebouncedClickListener { if (::dialog.isInitialized) dialog.dismiss() }
        }, LinearLayout.LayoutParams(dp(96), dp(42)))
        root.addView(header)

        root.addView(TextView(activity).apply {
            text = "Сейчас играет"
            textSize = 13f
            setTextColor(0xFFB8D7E3.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        currentStation = TextView(activity).apply {
            text = "Станция не выбрана"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = cardBackground(0xFF204A62.toInt())
        }
        root.addView(currentStation)

        status = TextView(activity).apply {
            text = "Готово"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFB8D7E3.toInt())
            setPadding(dp(10), dp(4), dp(10), dp(8))
        }
        root.addView(status)

        val controls = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        fun control(label: String, onClick: () -> Unit) = Button(activity).apply {
            text = label
            isAllCaps = false
            textSize = 11f
            minHeight = dp(44)
            minWidth = 0
            setPadding(dp(2), 0, dp(2), 0)
            styleButton(this, primary = label.contains("Старт") || label.contains("Пауза"))
            setDebouncedClickListener { onClick() }
        }
        controls.addView(control("⏮ Пред") { moveStation(-1) },
            LinearLayout.LayoutParams(0, dp(46), 1f))
        playPauseButton = control("▶ Старт") { togglePlayback() }
        controls.addView(playPauseButton, LinearLayout.LayoutParams(0, dp(46), 1.15f))
        controls.addView(control("⏹ Стоп") { send(RadioPluginBridge.ACTION_STOP) },
            LinearLayout.LayoutParams(0, dp(46), 1f))
        controls.addView(control("⏭ След") { moveStation(1) },
            LinearLayout.LayoutParams(0, dp(46), 1f))
        root.addView(controls)

        val audioManager = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val volumeRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val volumeLabel = TextView(activity).apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFB8D7E3.toInt())
        }
        val volumeMax = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val volumeSeek = SeekBar(activity).apply {
            max = volumeMax
            progressTintList = ColorStateList.valueOf(0xFF48C9B0.toInt())
            thumbTintList = ColorStateList.valueOf(0xFFB8F2E6.toInt())
            progress = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, volumeMax)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    volumeLabel.text = "Громкость: ${progress * 100 / volumeMax}%"
                    if (fromUser) runCatching {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        volumeLabel.text = "Громкость: ${volumeSeek.progress * 100 / volumeMax}%"
        volumeRow.addView(volumeLabel, LinearLayout.LayoutParams(dp(100), -2))
        volumeRow.addView(volumeSeek, LinearLayout.LayoutParams(0, dp(44), 1f))
        root.addView(volumeRow)

        val diagnosticButton = Button(activity).apply {
            text = "Лог / Копировать ошибку"
            isAllCaps = false
            textSize = 12f
            minHeight = dp(40)
            styleButton(this)
            setDebouncedClickListener { showDiagnostic() }
        }
        root.addView(diagnosticButton)

        val toolsToggle = Button(activity).apply {
            text = "Поиск и импорт JSON  ▾"
            isAllCaps = false
            textSize = 12f
            minHeight = dp(40)
            styleButton(this)
        }
        root.addView(toolsToggle)
        toolsPanel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(2), 0, dp(6))
        }
        searchInput = EditText(activity).apply {
            hint = "Название станции или жанр"
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextSize(14f)
            setTextColor(0xFF173B55.toInt())
            setHintTextColor(0xFF7895A5.toInt())
            backgroundTintList = ColorStateList.valueOf(0xFF48C9B0.toInt())
            setOnEditorActionListener { view, actionId, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) {
                    searchCatalog(view.text.toString())
                    true
                } else false
            }
        }
        toolsPanel.addView(searchInput)
        val toolActions = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        fun toolAction(label: String, action: () -> Unit) = Button(activity).apply {
            text = label
            isAllCaps = false
            textSize = 11f
            minHeight = dp(54)
            minimumHeight = dp(54)
            setPadding(dp(6), dp(8), dp(6), dp(8))
            styleButton(this)
            setDebouncedClickListener { action() }
        }
        val searchActions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        searchActions.addView(toolAction("Найти") { searchCatalog(searchInput.text.toString()) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchActions.addView(toolAction("Импорт JSON") {
            onImportStationPack { selectedIndex = store.currentIndex(); renderStations() }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        toolActions.addView(searchActions)
        toolActions.addView(toolAction("＋ Станция") { addStation() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        toolsPanel.addView(toolActions)
        root.addView(toolsPanel)
        toolsToggle.setDebouncedClickListener {
            val expanded = toolsPanel.visibility != View.VISIBLE
            toolsPanel.visibility = if (expanded) View.VISIBLE else View.GONE
            toolsToggle.text = if (expanded) "Поиск и импорт JSON  ▴" else "Поиск и импорт JSON  ▾"
        }

        stationsList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(TextView(activity).apply {
            text = "Станции"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF8FD9D0.toInt())
            setPadding(0, dp(7), 0, dp(4))
        })
        root.addView(stationsList)

        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            clipChildren = false
            clipToPadding = false
            setPadding(0, dp(2), 0, dp(8))
            addView(root, ViewGroup.LayoutParams(-1, -2))
        }
        dialog = AlertDialog.Builder(activity).setView(scroll).create()
        dialog.setOnDismissListener {
            stateSubscription?.cancel()
            stateSubscription = null
            stateScope.cancel()
            mainHandler.removeCallbacksAndMessages(null)
            io.shutdownNow()
            if (fullscreen) onFullscreenDismiss?.invoke()
        }
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            if (fullscreen) {
                val decor = decorView
                val metrics = android.util.DisplayMetrics()
                @Suppress("DEPRECATION")
                activity.windowManager.defaultDisplay.getRealMetrics(metrics)
                val startWidth = (metrics.widthPixels - dp(28)).coerceAtLeast(dp(280))
                val startHeight = decor.height.takeIf { it > dp(120) } ?: (metrics.heightPixels * 0.62f).toInt()
                setLayout(startWidth, startHeight)
                setGravity(Gravity.TOP or Gravity.START)
                addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    setDecorFitsSystemWindows(false)
                }
                // Lay out behind the system bars during the resize; hide them only
                // after the window reaches its final dimensions to avoid a height jump.
                decor.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                val animator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 240L
                    interpolator = DecelerateInterpolator()
                    addUpdateListener { frame ->
                        val fraction = frame.animatedValue as Float
                        val width = (startWidth + (metrics.widthPixels - startWidth) * fraction).toInt()
                        val height = (startHeight + (metrics.heightPixels - startHeight) * fraction).toInt()
                        runCatching {
                            setLayout(width, height)
                            if (fraction >= 1f) {
                                addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
                                val attrs = attributes
                                attrs.width = metrics.widthPixels
                                attrs.height = metrics.heightPixels
                                attrs.layoutInDisplayCutoutMode =
                                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                                attributes = attrs
                                decor.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                                    insetsController?.let { controller ->
                                        controller.systemBarsBehavior =
                                            android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                                        controller.hide(android.view.WindowInsets.Type.statusBars() or
                                            android.view.WindowInsets.Type.navigationBars())
                                    }
                                }
                            }
                        }
                    }
                }
                decor.post { animator.start() }
            } else {
                setLayout((activity.resources.displayMetrics.widthPixels - dp(28)).coerceAtLeast(dp(280)), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }
        stateSubscription?.cancel()
        stateSubscription = stateScope.launch {
            RadioPlaybackState.state.collect { snapshot ->
                if (!activity.isFinishing && !activity.isDestroyed && ::status.isInitialized) {
                    if (snapshot.stationName.isNotBlank()) currentStation.text = snapshot.stationName
                    showStatus(snapshot.state, snapshot.detail)
                }
            }
        }
        renderStations()
    }

    private fun showStatus(state: String, detail: String) {
        if (!::status.isInitialized) return
        currentState = state
        val label = when (state) {
            RadioPluginBridge.STATUS_PLAYING -> "Играет"
            RadioPluginBridge.STATUS_CONNECTING, RadioPluginBridge.STATUS_BUFFERING -> "Подключаюсь"
            RadioPluginBridge.STATUS_PAUSED -> "Пауза"
            RadioPluginBridge.STATUS_ERROR -> "Ошибка"
            else -> "Готово"
        }
        status.text = if (state == RadioPluginBridge.STATUS_ERROR) {
            "Ошибка: ${detail.ifBlank { "Причина не указана" }}"
        } else if (detail.isBlank() || state == RadioPluginBridge.STATUS_STOPPED) label else "$label\n$detail"
        status.setTextColor(when (state) {
            RadioPluginBridge.STATUS_PLAYING -> 0xFF8FE3C0.toInt()
            RadioPluginBridge.STATUS_ERROR -> 0xFFFFC078.toInt()
            RadioPluginBridge.STATUS_PAUSED, RadioPluginBridge.STATUS_STOPPED -> 0xFFB8D7E3.toInt()
            else -> 0xFF8FD9D0.toInt()
        })
        playPauseButton.text = if (state == RadioPluginBridge.STATUS_PLAYING) "⏸ Пауза" else "▶ Старт"
        lastDiagnostic = buildString {
            append("Ivan AI — диагностика радио\n")
            append("Время: ").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())).append('\n')
            append("Станция: ").append(store.all().getOrNull(selectedIndex)?.name ?: currentStation.text).append('\n')
            append("Состояние: ").append(label).append('\n')
            append("Причина/сообщение: ").append(detail.ifBlank { "нет подробностей" }).append('\n')
        }
    }

    private fun renderStations() {
        stationsList.removeAllViews()
        val allStations = store.all()
        selectedIndex = if (allStations.isEmpty()) 0 else selectedIndex.coerceIn(0, allStations.lastIndex)
        currentStation.text = allStations.getOrNull(selectedIndex)?.name ?: "Станция не выбрана"
        allStations.forEachIndexed { index, station ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                isClickable = true
                isFocusable = true
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = cardBackground(if (index == selectedIndex) 0xFF28566B.toInt() else 0xFF1A3B53.toInt())
                setDebouncedClickListener {
                    selectedIndex = index
                    store.setCurrentIndex(index)
                    play(station)
                    renderStations()
                }
            }
            row.addView(TextView(activity).apply {
                text = station.name
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFFFFFFFF.toInt())
            })
            row.addView(TextView(activity).apply {
                text = station.genre.ifBlank { "Жанр не указан" }
                textSize = 12f
                setTextColor(0xFFB8D7E3.toInt())
            })
            row.addView(Button(activity).apply {
                text = "Удалить"
                isAllCaps = false
                textSize = 11f
                minHeight = dp(44)
                minimumHeight = dp(44)
                setPadding(dp(10), dp(7), dp(10), dp(7))
                styleButton(this)
                setDebouncedClickListener { confirmRemoveStation(station) }
            }, LinearLayout.LayoutParams(-2, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
                gravity = Gravity.END
            })
            stationsList.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        }
        if (allStations.isEmpty()) {
            stationsList.addView(TextView(activity).apply {
                text = "Список пуст. Открой «Поиск и импорт JSON»."
                textSize = 13f
                setTextColor(0xFFB8D7E3.toInt())
                setPadding(0, dp(4), 0, dp(8))
            })
        }
    }

    private fun confirmRemoveStation(station: RadioStation) {
        AlertDialog.Builder(activity)
            .setTitle("Удалить станцию?")
            .setMessage("«${station.name}» будет удалена из списка и больше не появится после перезапуска окна радио.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Удалить") { _, _ ->
                val snapshot = RadioPlaybackState.current()
                if (snapshot.stationName.equals(station.name, ignoreCase = true) &&
                    snapshot.state != RadioPluginBridge.STATUS_STOPPED
                ) {
                    runCatching { RadioPluginBridge.send(activity, RadioPluginBridge.ACTION_STOP) }
                }
                val removed = store.remove(station)
                val count = store.all().size
                selectedIndex = if (count == 0) 0 else selectedIndex.coerceIn(0, count - 1)
                store.setCurrentIndex(selectedIndex)
                renderStations()
                showStatus(
                    RadioPluginBridge.STATUS_STOPPED,
                    if (removed) "Станция «${station.name}» удалена." else "Станция уже отсутствует в списке."
                )
            }
            .show()
    }

    private fun showDiagnostic() {
        AlertDialog.Builder(activity)
            .setTitle("Лог радио")
            .setMessage(lastDiagnostic)
            .setNegativeButton("Закрыть", null)
            .setPositiveButton("Копировать") { _, _ ->
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Ivan AI radio diagnostic", lastDiagnostic))
                Toast.makeText(activity, "Диагностика скопирована", Toast.LENGTH_SHORT).show()
            }.show()
    }

    private fun togglePlayback() {
        when (currentState) {
            RadioPluginBridge.STATUS_PLAYING -> send(RadioPluginBridge.ACTION_PAUSE)
            RadioPluginBridge.STATUS_PAUSED -> send(RadioPluginBridge.ACTION_RESUME)
            else -> store.all().getOrNull(selectedIndex)?.let { play(it) }
                ?: showStatus(RadioPluginBridge.STATUS_ERROR, "Сначала выбери станцию в списке или найди её.")
        }
    }

    private fun moveStation(delta: Int) {
        val all = store.all()
        if (all.isEmpty()) {
            showStatus(RadioPluginBridge.STATUS_ERROR, "Список станций пуст.")
            return
        }
        selectedIndex = (selectedIndex + delta + all.size) % all.size
        store.setCurrentIndex(selectedIndex)
        renderStations()
        play(all[selectedIndex])
    }

    private fun searchCatalog(query: String) {
        if (query.isBlank()) {
            showStatus(RadioPluginBridge.STATUS_ERROR, "Укажи название станции или жанр для поиска.")
            return
        }
        showStatus(RadioPluginBridge.STATUS_CONNECTING, "Поиск станций и проверка потоков…")
        io.execute {
            val result = runCatching { RadioStationCatalog.search(query) }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed || !::status.isInitialized) return@runOnUiThread
                result.onSuccess { found ->
                    if (found.isEmpty()) {
                        showStatus(RadioPluginBridge.STATUS_ERROR, "По запросу «$query» не найдено доступных аудиопотоков.")
                    } else {
                        found.forEach { station -> runCatching { store.add(station.name, station.streamUrl, station.genre) } }
                        selectedIndex = store.all().lastIndex
                        renderStations()
                        showStatus(RadioPluginBridge.STATUS_STOPPED, "Добавлено станций: ${found.size}")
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
                    showStatus(RadioPluginBridge.STATUS_ERROR, "Требуется название и корректная HTTPS-ссылка.")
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
                                showStatus(RadioPluginBridge.STATUS_STOPPED, "Станция проверена и добавлена.")
                            }
                            .onFailure { showStatus(RadioPluginBridge.STATUS_ERROR, it.localizedMessage ?: "Не удалось сохранить станцию.") }
                    }
                }
            }.show()
    }

    private fun play(station: RadioStation) {
        store.setCurrentIndex(selectedIndex)
        currentStation.text = station.name
        try {
            RadioPluginBridge.send(activity, RadioPluginBridge.ACTION_PLAY, station.name, station.streamUrl)
            showStatus(RadioPluginBridge.STATUS_CONNECTING, "Подключение к ${station.name}")
        } catch (e: Exception) {
            showStatus(RadioPluginBridge.STATUS_ERROR, e.localizedMessage ?: "Плагин радио не установлен")
        }
    }

    private fun send(action: String) {
        try {
            val station = store.all().getOrNull(selectedIndex)
            RadioPluginBridge.send(activity, action, station?.name, station?.streamUrl)
        } catch (e: Exception) {
            showStatus(RadioPluginBridge.STATUS_ERROR, "Команда плагина: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    private fun styleButton(button: Button, primary: Boolean = false) {
        button.isAllCaps = false
        button.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        button.setTextColor(0xFFFFFFFF.toInt())
        button.backgroundTintList = null
        button.background = GradientDrawable().apply {
            setColor(if (primary) 0xFF168B83.toInt() else 0xFF31566D.toInt())
            cornerRadius = dp(12).toFloat()
        }
    }

    private fun cardBackground(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(14).toFloat()
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}


private fun View.setDebouncedClickListener(intervalMs: Long = 220L, action: () -> Unit) {
    var lastClickAt = 0L
    setOnClickListener {
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastClickAt == 0L || now - lastClickAt >= intervalMs) {
            lastClickAt = now
            action()
        }
    }
}
