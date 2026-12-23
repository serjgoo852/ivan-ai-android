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
import android.widget.HorizontalScrollView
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

class RadioDialog(
    private val activity: Activity,
    private val onImportStationPack: (((Result<Int>) -> Unit) -> Unit) = {}
) {
    private val store = RadioStationStore(activity)
    private val io = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var selectedIndex = store.currentIndex()
    private lateinit var stationsList: LinearLayout
    private lateinit var alphabetRow: LinearLayout
    private lateinit var allStationsFilterButton: TextView
    private lateinit var favoritesFilterButton: TextView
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
    private var filterQuery = ""
    private var letterFilter: String? = null
    private var favoritesOnly = false
    private var searchRequestId = 0
    private var disposed = false
    private lateinit var importButton: Button
    private lateinit var searchButton: Button
    private lateinit var urlImportButton: Button
    private var urlImportRequestId = 0

    fun show(fullscreen: Boolean = false, onFullscreenDismiss: (() -> Unit)? = null) {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(14), dp(12), dp(14), dp(18))
            setOnApplyWindowInsetsListener { view, insets ->
                val left: Int
                val top: Int
                val right: Int
                val bottom: Int
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    val safe = insets.getInsets(android.view.WindowInsets.Type.displayCutout())
                    val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                    left = maxOf(safe.left, bars.left); top = maxOf(safe.top, bars.top)
                    right = maxOf(safe.right, bars.right); bottom = maxOf(safe.bottom, bars.bottom)
                } else {
                    val cutout = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) insets.displayCutout else null
                    left = maxOf(cutout?.safeInsetLeft ?: 0, insets.systemWindowInsetLeft)
                    top = maxOf(cutout?.safeInsetTop ?: 0, insets.systemWindowInsetTop)
                    right = maxOf(cutout?.safeInsetRight ?: 0, insets.systemWindowInsetRight)
                    bottom = maxOf(cutout?.safeInsetBottom ?: 0, insets.systemWindowInsetBottom)
                }
                view.setPadding(dp(14) + left, dp(12) + top,
                    dp(14) + right, dp(18) + bottom)
                insets
            }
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
            text = "Поиск и импорт JSON/ZIP  ▾"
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
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFFB8D7E3.toInt())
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
        searchButton = toolAction("Найти") { searchCatalog(searchInput.text.toString()) }
        searchActions.addView(searchButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        importButton = toolAction("Импорт JSON/ZIP") {
            importButton.isEnabled = false
            showStatus(RadioPluginBridge.STATUS_CONNECTING, "Ожидаю выбор JSON-файла…")
            runCatching {
                onImportStationPack { result ->
                    activity.runOnUiThread {
                        if (disposed || !::dialog.isInitialized || !dialog.isShowing) return@runOnUiThread
                        importButton.isEnabled = true
                        result.onSuccess { count ->
                            selectedIndex = store.currentIndex()
                            filterQuery = ""
                            searchInput.text?.clear()
                            renderStations()
                            showStatus(RadioPluginBridge.STATUS_STOPPED, "Импортировано станций: $count")
                        }.onFailure { error ->
                            val cancelled = error is java.util.concurrent.CancellationException
                            showStatus(if (cancelled) RadioPluginBridge.STATUS_STOPPED else RadioPluginBridge.STATUS_ERROR,
                                if (cancelled) "Импорт отменён." else error.localizedMessage ?: "Не удалось импортировать JSON.")
                        }
                    }
                }
            }.onFailure { error ->
                importButton.isEnabled = true
                showStatus(RadioPluginBridge.STATUS_ERROR, error.localizedMessage ?: "Не удалось открыть выбор файла.")
            }
        }
        searchActions.addView(importButton, LinearLayout.LayoutParams(0, dp(48), 1f))
        toolActions.addView(searchActions)
        toolActions.addView(toolAction("＋ Станция") { addStation() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        urlImportButton = toolAction("Импорт пакета по URL") { promptImportUrl() }
        toolActions.addView(urlImportButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        toolsPanel.addView(toolActions)
        root.addView(toolsPanel)
        toolsToggle.setDebouncedClickListener {
            val expanded = toolsPanel.visibility != View.VISIBLE
            toolsPanel.visibility = if (expanded) View.VISIBLE else View.GONE
            toolsToggle.text = if (expanded) "Поиск и импорт JSON/ZIP  ▴" else "Поиск и импорт JSON/ZIP  ▾"
        }

        stationsList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(TextView(activity).apply {
            text = "Станции"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF8FD9D0.toInt())
            setPadding(0, dp(7), 0, dp(4))
        })
        val stationFilters = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(5))
        }
        fun filterButton(symbol: String, description: String, selected: Boolean, action: () -> Unit) =
            TextView(activity).apply {
                text = symbol
                contentDescription = description
                gravity = Gravity.CENTER
                textSize = 17f
                setTextColor(0xFFFFFFFF.toInt())
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(if (selected) 0xFF168B83.toInt() else 0xFF31566D.toInt())
                    setStroke(dp(1), if (selected) 0xFF8FE3D0.toInt() else 0x665F9BB0)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
        allStationsFilterButton = filterButton("☷", "Все радиостанции", !favoritesOnly) {
            favoritesOnly = false
            renderStations()
        }
        favoritesFilterButton = filterButton("⚑", "Избранные радиостанции", favoritesOnly) {
            favoritesOnly = true
            renderStations()
        }
        stationFilters.addView(allStationsFilterButton, LinearLayout.LayoutParams(dp(48), dp(40)).apply { rightMargin = dp(8) })
        stationFilters.addView(favoritesFilterButton, LinearLayout.LayoutParams(dp(48), dp(40)))
        root.addView(stationFilters)
        alphabetRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val alphabetScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(alphabetRow, ViewGroup.LayoutParams(-2, dp(42)))
        }
        root.addView(alphabetScroll, LinearLayout.LayoutParams(-1, dp(44)))
        lateinit var scroll: ScrollView
        val stationListFrame = android.widget.FrameLayout(activity).apply {
            addView(stationsList, android.widget.FrameLayout.LayoutParams(-1, -2))
            val scrollButtons = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(3), dp(3), dp(3), dp(3))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(22).toFloat()
                    setColor(0xCC102D43.toInt())
                    setStroke(dp(1), 0x668FD9D0)
                }
                fun arrowButton(symbol: String, description: String, direction: Int) = TextView(activity).apply {
                    text = symbol
                    contentDescription = description
                    gravity = Gravity.CENTER
                    textSize = 25f
                    setTextColor(0xFFFFFFFF.toInt())
                    isClickable = true
                    isFocusable = true
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0xFF17617A.toInt())
                    }
                    setOnClickListener {
                        val distance = (scroll.height * 0.8f).toInt().coerceAtLeast(dp(220))
                        scroll.smoothScrollBy(0, direction * distance)
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                        if (direction < 0) bottomMargin = dp(6)
                    }
                }
                addView(arrowButton("↑", "Прокрутить список вверх", -1))
                addView(arrowButton("↓", "Прокрутить список вниз", 1))
            }
            addView(scrollButtons, android.widget.FrameLayout.LayoutParams(-2, -2,
                Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(8) })
        }
        root.addView(stationListFrame, LinearLayout.LayoutParams(-1, -2))

        scroll = ScrollView(activity).apply {
            isFillViewport = true
            clipChildren = false
            clipToPadding = false
            setPadding(0, dp(2), 0, dp(8))
            addView(root, ViewGroup.LayoutParams(-1, if (fullscreen) -1 else -2))
        }
        dialog = AlertDialog.Builder(activity).setView(scroll).create()
        dialog.setOnDismissListener {
            disposed = true
            searchRequestId++
            urlImportRequestId++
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
                val windowParams = attributes
                windowParams.width = ViewGroup.LayoutParams.MATCH_PARENT
                windowParams.height = ViewGroup.LayoutParams.MATCH_PARENT
                windowParams.gravity = Gravity.TOP or Gravity.START
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    windowParams.layoutInDisplayCutoutMode =
                        android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                attributes = windowParams
                addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
                clearFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
                setDimAmount(0f)
                statusBarColor = android.graphics.Color.TRANSPARENT
                navigationBarColor = android.graphics.Color.TRANSPARENT
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    setDecorFitsSystemWindows(false)
                }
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
                decor.post { decor.requestApplyInsets() }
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
        val safeDetail = sanitizeRadioMessage(detail)
        val label = when (state) {
            RadioPluginBridge.STATUS_PLAYING -> "Играет"
            RadioPluginBridge.STATUS_CONNECTING, RadioPluginBridge.STATUS_BUFFERING -> "Подключаюсь"
            RadioPluginBridge.STATUS_PAUSED -> "Пауза"
            RadioPluginBridge.STATUS_ERROR -> "Ошибка"
            else -> "Готово"
        }
        status.text = if (state == RadioPluginBridge.STATUS_ERROR) {
            "Ошибка: ${safeDetail.ifBlank { "Причина не указана" }}"
        } else if (safeDetail.isBlank() || state == RadioPluginBridge.STATUS_STOPPED) label else "$label\n$safeDetail"
        status.maxLines = if (state == RadioPluginBridge.STATUS_ERROR) 100 else 3
        status.isSingleLine = false
        status.setHorizontallyScrolling(false)
        status.setPadding(dp(10), dp(8), dp(18), dp(8))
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
            append("Причина/сообщение: ").append(safeDetail.ifBlank { "нет подробностей" }).append('\n')
        }
    }

    private fun renderStations() {
        stationsList.removeAllViews()
        val allStations = store.all()
        if (::allStationsFilterButton.isInitialized && ::favoritesFilterButton.isInitialized) {
            allStationsFilterButton.background = filterChipBackground(!favoritesOnly)
            favoritesFilterButton.background = filterChipBackground(favoritesOnly)
        }
        selectedIndex = if (allStations.isEmpty()) 0 else selectedIndex.coerceIn(0, allStations.lastIndex)
        currentStation.text = allStations.getOrNull(selectedIndex)?.name ?: "Станция не выбрана"

        val russianLetters = ('А'..'Я').map { it.toString() }
        val latinLetters = ('A'..'Z').map { it.toString() }
        val alphabet = listOf("Все", "#") + russianLetters + latinLetters
        val sourceStations = if (favoritesOnly) store.favorites() else allStations
        val sortedStations = sourceStations.sortedWith { first, second ->
            val collator = java.text.Collator.getInstance(Locale("ru")).apply {
                strength = java.text.Collator.PRIMARY
            }
            val byName = collator.compare(first.name.trim(), second.name.trim())
            if (byName != 0) byName else first.name.compareTo(second.name, ignoreCase = true)
        }
        if (::alphabetRow.isInitialized) {
            alphabetRow.removeAllViews()
            alphabet.forEach { letter ->
                val key = if (letter == "Все") null else letter
                val hasStations = key == null || sortedStations.any { station ->
                    val first = station.name.trim().firstOrNull()?.uppercaseChar()
                    if (key == "#") first == null || !first.isLetter()
                    else first?.toString() == key
                }
                val button = Button(activity).apply {
                    text = letter
                    isAllCaps = false
                    textSize = 12f
                    minWidth = dp(38)
                    minimumWidth = dp(38)
                    minHeight = dp(38)
                    setPadding(dp(5), 0, dp(5), 0)
                    isEnabled = hasStations
                    setTextColor(if (letterFilter == key) 0xFFFFFFFF.toInt() else 0xFFB8D7E3.toInt())
                    background = GradientDrawable().apply {
                        setColor(if (letterFilter == key) 0xFF168B83.toInt() else 0xFF31566D.toInt())
                        cornerRadius = dp(9).toFloat()
                    }
                    setDebouncedClickListener {
                        letterFilter = key
                        renderStations()
                    }
                }
                alphabetRow.addView(button, LinearLayout.LayoutParams(dp(if (letter == "Все") 52 else 38), dp(36)).apply {
                    rightMargin = dp(4)
                })
            }
        }
        val query = filterQuery.trim()
        val visibleStations = sortedStations.filter { station ->
            val nameMatch = query.isBlank() ||
                station.name.contains(query, ignoreCase = true) ||
                station.genre.contains(query, ignoreCase = true)
            val first = station.name.trim().firstOrNull()?.uppercaseChar()
            val letterMatch = when (val key = letterFilter) {
                null -> true
                "#" -> first == null || !first.isLetter()
                else -> first?.toString() == key
            }
            nameMatch && letterMatch
        }
        visibleStations.forEach { station ->
            val index = allStations.indexOfFirst { it.id == station.id && it.streamUrl == station.streamUrl }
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
            val stationTitleRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            stationTitleRow.addView(TextView(activity).apply {
                text = station.name
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFFFFFFFF.toInt())
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            val favorite = store.isFavorite(station)
            stationTitleRow.addView(TextView(activity).apply {
                text = if (favorite) "⚑" else "⚐"
                contentDescription = if (favorite) "Убрать из избранного" else "Добавить в избранное"
                textSize = 23f
                gravity = Gravity.CENTER
                setTextColor(if (favorite) 0xFFFFD166.toInt() else 0xFFB8D7E3.toInt())
                isClickable = true
                isFocusable = true
                setPadding(dp(10), 0, dp(4), 0)
                setOnClickListener {
                    store.toggleFavorite(station)
                    renderStations()
                }
            }, LinearLayout.LayoutParams(dp(46), dp(42)))
            row.addView(stationTitleRow)
            row.addView(TextView(activity).apply {
                text = station.genre.ifBlank { "Жанр не указан" }
                textSize = 12f
                setTextColor(0xFFB8D7E3.toInt())
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val checkResult = TextView(activity).apply {
                text = "Проверка потока ещё не выполнялась"
                textSize = 11f
                setTextColor(0xFFB8D7E3.toInt())
                setPadding(0, dp(5), 0, dp(2))
            }
            row.addView(checkResult)
            val stationActions = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }
            val checkButton = Button(activity).apply {
                text = "Проверить"
                isAllCaps = false
                textSize = 11f
                minHeight = dp(44)
                minimumHeight = dp(44)
                setPadding(dp(8), dp(7), dp(8), dp(7))
                styleButton(this)
                setDebouncedClickListener {
                    isEnabled = false
                    text = "Проверяю…"
                    checkResult.text = "Проверяю HTTPS, перенаправления и формат потока…"
                    showStatus(RadioPluginBridge.STATUS_CONNECTING, "Проверка станции: ${station.name}")
                    io.execute {
                        val failure = RadioStationCatalog.checkStream(station.streamUrl)
                        activity.runOnUiThread {
                            if (disposed || activity.isFinishing || activity.isDestroyed ||
                                !::dialog.isInitialized || !dialog.isShowing
                            ) return@runOnUiThread
                            isEnabled = true
                            text = "Проверить"
                            if (failure == null) {
                                checkResult.text = "Сервер отвечает; фактический звук проверяется при запуске"
                                checkResult.setTextColor(0xFF8FE3C0.toInt())
                                showStatus(RadioPluginBridge.STATUS_STOPPED,
                                    "Сервер станции «${station.name}» отвечает и отдаёт поддерживаемый тип потока. Запусти станцию для проверки звука.")
                            } else {
                                checkResult.text = "Не прошла проверку: ${sanitizeRadioMessage(failure)}"
                                checkResult.setTextColor(0xFFFFC078.toInt())
                                showStatus(RadioPluginBridge.STATUS_ERROR,
                                    "Станция «${station.name}»: ${sanitizeRadioMessage(failure)}")
                            }
                        }
                    }
                }
            }
            stationActions.addView(checkButton, LinearLayout.LayoutParams(0, dp(44), 1f))
            stationActions.addView(Button(activity).apply {
                text = "Удалить"
                isAllCaps = false
                textSize = 11f
                minHeight = dp(44)
                minimumHeight = dp(44)
                setPadding(dp(10), dp(7), dp(10), dp(7))
                styleButton(this)
                setDebouncedClickListener { confirmRemoveStation(station) }
            }, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                leftMargin = dp(6)
            })
            row.addView(stationActions, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            })
            stationsList.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        }
        if (visibleStations.isEmpty()) {
            stationsList.addView(TextView(activity).apply {
                text = when {
                    favoritesOnly -> "Пока нет избранных радиостанций. Отметь станцию флажком ⚑."
                    query.isNotBlank() -> "По запросу «$query» в сохранённом списке ничего нет."
                    else -> "Список пуст. Открой «Поиск и импорт JSON»."
                }
                textSize = 13f
                setTextColor(0xFFB8D7E3.toInt())
                setPadding(0, dp(4), 0, dp(8))
            })
        }
    }

    private fun filterChipBackground(selected: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(12).toFloat()
        setColor(if (selected) 0xFF168B83.toInt() else 0xFF31566D.toInt())
        setStroke(dp(1), if (selected) 0xFF8FE3D0.toInt() else 0x665F9BB0)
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
        val normalized = query.trim()
        if (normalized.startsWith("https://", ignoreCase = true)) {
            importStationPackFromUrl(normalized)
            return
        }
        val requestId = ++searchRequestId
        if (normalized.isBlank()) {
            filterQuery = ""
            renderStations()
            searchButton.isEnabled = true
            showStatus(RadioPluginBridge.STATUS_STOPPED, "Показаны все сохранённые станции.")
            return
        }
        filterQuery = normalized
        renderStations()
        val localMatches = store.all().count { station ->
            station.name.contains(normalized, ignoreCase = true) || station.genre.contains(normalized, ignoreCase = true)
        }
        if (localMatches > 0) {
            searchButton.isEnabled = true
            showStatus(RadioPluginBridge.STATUS_STOPPED, "Найдено в списке: $localMatches")
            return
        }
        searchButton.isEnabled = false
        showStatus(RadioPluginBridge.STATUS_CONNECTING, "Поиск по названию и жанру/тегу…")
        io.execute {
            val result = runCatching { RadioStationCatalog.search(normalized) }
            activity.runOnUiThread {
                if (disposed || requestId != searchRequestId || activity.isFinishing || activity.isDestroyed ||
                    !::status.isInitialized || !::dialog.isInitialized || !dialog.isShowing
                ) return@runOnUiThread
                searchButton.isEnabled = true
                result.onSuccess { found ->
                    if (found.isEmpty()) {
                        showStatus(RadioPluginBridge.STATUS_ERROR, "По запросу «$normalized» не найдено доступных аудиопотоков.")
                    } else {
                        found.forEach { station -> runCatching { store.add(station.name, station.streamUrl, station.genre) } }
                        selectedIndex = store.currentIndex().coerceIn(0, (store.all().size - 1).coerceAtLeast(0))
                        filterQuery = normalized
                        renderStations()
                        val shown = store.all().count { station ->
                            station.name.contains(normalized, true) || station.genre.contains(normalized, true)
                        }
                        showStatus(RadioPluginBridge.STATUS_STOPPED,
                            if (shown > 0) "Добавлено станций: ${found.size}. Совпадений в списке: $shown."
                            else "Найдено станций: ${found.size}. Сбрось фильтр для просмотра списка.")
                        if (shown == 0) {
                            filterQuery = ""
                            renderStations()
                        }
                    }
                }.onFailure { error ->
                    showStatus(RadioPluginBridge.STATUS_ERROR, "Каталог: ${sanitizeRadioMessage(error.localizedMessage ?: "нет соединения")}")
                }
            }
        }
    }

    private fun promptImportUrl() {
        val urlInput = EditText(activity).apply {
            hint = "https://…/stations.json"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            setHintTextColor(0xFFB8D7E3.toInt())
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(0xFF204A62.toInt())
                setStroke(dp(1), 0xFF48C9B0.toInt())
                cornerRadius = dp(8).toFloat()
            }
            setTextColor(0xFFFFFFFF.toInt())
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                textCursorDrawable = GradientDrawable().apply {
                    setColor(0xFFFFFFFF.toInt())
                    setSize(dp(2), dp(22))
                }
            }
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), 0)
            addView(urlInput, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)
            ))
            addView(TextView(activity).apply {
                text = "Вставь HTTPS-ссылку на JSON/ZIP-пакет или список станций Radio Browser. Можно также вставить ссылку прямо в строку поиска и нажать «Найти»."
                textSize = 12f
                setTextColor(0xFFB8D7E3.toInt())
                setPadding(0, dp(8), 0, 0)
            })
        }
        AlertDialog.Builder(activity)
            .setTitle("Импорт списка станций по URL")
            .setView(content)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Найти и загрузить") { _, _ ->
                importStationPackFromUrl(urlInput.text.toString())
            }
            .show()
    }

    private fun importStationPackFromUrl(sourceText: String) {
        val source = sourceText.trim()
        val parsed = runCatching { java.net.URI(source).normalize() }
        val uri = parsed.getOrNull()
        if (uri == null || uri.scheme?.equals("https", ignoreCase = true) != true ||
            uri.host.isNullOrBlank() || !uri.rawUserInfo.isNullOrBlank()
        ) {
            showStatus(RadioPluginBridge.STATUS_ERROR, "Нужна корректная HTTPS-ссылка без логина и пароля.")
            return
        }
        val requestId = ++urlImportRequestId
        urlImportButton.isEnabled = false
        searchButton.isEnabled = false
        showStatus(RadioPluginBridge.STATUS_CONNECTING, "Загружаю список станций по HTTPS…")
        io.execute {
            val result = runCatching { fetchAndImportStationPack(uri.toASCIIString()) }
            activity.runOnUiThread {
                if (disposed || requestId != urlImportRequestId || activity.isFinishing ||
                    activity.isDestroyed || !::dialog.isInitialized || !dialog.isShowing
                ) return@runOnUiThread
                urlImportButton.isEnabled = true
                searchButton.isEnabled = true
                result.onSuccess { count ->
                    selectedIndex = store.currentIndex()
                    filterQuery = ""
                    searchInput.text?.clear()
                    renderStations()
                    showStatus(RadioPluginBridge.STATUS_STOPPED, "Импортировано станций: $count")
                }.onFailure { error ->
                    showStatus(RadioPluginBridge.STATUS_ERROR,
                        error.localizedMessage ?: "Не удалось загрузить список станций.")
                }
            }
        }
    }

    private fun fetchAndImportStationPack(source: String): Int {
        var current = java.net.URL(source)
        var redirects = 0
        while (true) {
            require(current.protocol.equals("https", ignoreCase = true)) {
                "Перенаправление на незащищённый HTTP запрещено."
            }
            val connection = current.openConnection() as? java.net.HttpURLConnection
                ?: error("Не удалось открыть HTTPS-соединение.")
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("Accept", "application/json, application/zip, application/octet-stream")
                connection.setRequestProperty("User-Agent", "IvanAI-Radio/1.0")
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: error("Сервер вернул перенаправление без адреса.")
                    require(redirects < 5) { "Слишком много перенаправлений." }
                    val next = java.net.URL(current, location)
                    require(next.protocol.equals("https", ignoreCase = true) && next.toURI().rawUserInfo.isNullOrBlank()) {
                        "Перенаправление на незащищённый HTTP или URL с логином запрещено."
                    }
                    current = next
                    redirects++
                    continue
                }
                require(code in 200..299) { "Сервер вернул HTTP $code." }
                val bytes = connection.inputStream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 2 * 1024 * 1024) {
                            "Загружаемый пакет превышает лимит 2 МиБ."
                        }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                val host = current.host.orEmpty().lowercase(Locale.ROOT)
                val path = current.path.orEmpty()
                if (host.endsWith("api.radio-browser.info") && path.startsWith("/json/stations/")) {
                    return store.importRadioBrowserJson(String(bytes, Charsets.UTF_8))
                }
                val json = RadioStationStore.decodeImportPayload(bytes)
                return store.importJson(json)
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun addStation() {
        fun stationInput(hintText: String, uri: Boolean = false) = EditText(activity).apply {
            hint = hintText
            if (uri) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFFB8D7E3.toInt())
            backgroundTintList = ColorStateList.valueOf(0xFF48C9B0.toInt())
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val name = stationInput("Название станции")
        val url = stationInput("HTTPS URL аудиопотока", uri = true)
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

    private fun sanitizeRadioMessage(value: String): String =
        value.replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
            .replace(Regex("""https?://\S+"""), "ссылка на поток")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(320)

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}


private fun View.setDebouncedClickListener(intervalMs: Long = 100L, action: () -> Unit) {
    var lastClickAt = 0L
    setOnClickListener {
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastClickAt == 0L || now - lastClickAt >= intervalMs) {
            lastClickAt = now
            action()
        }
    }
}
