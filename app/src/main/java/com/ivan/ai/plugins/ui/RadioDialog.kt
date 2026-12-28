package com.ivan.ai.plugins.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import com.ivan.ai.R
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
    private val onImportStationPack: (((Result<Int>) -> Unit) -> Unit) = {},
    private val onDownloadTrack: (String, String) -> Unit = { _, _ -> }
) {
    // MainActivity already applies the selected locale in attachBaseContext(). Keep the
    // actual Activity context here so AlertDialog receives its live application window token.
    private val uiContext: Context get() = activity
    private fun s(resId: Int, vararg args: Any): String = uiContext.getString(resId, *args)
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
    private lateinit var currentTrack: TextView
    private lateinit var findTrackButton: Button
    private lateinit var downloadTrackButton: Button
    private lateinit var playPauseButton: Button
    private lateinit var toolsPanel: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var dialog: AlertDialog
    private val stateScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateSubscription: Job? = null
    private var currentState = RadioPluginBridge.STATUS_STOPPED
    private var lastDiagnostic = s(R.string.radio_diag_not_started)
    private var filterQuery = ""
    private var catalogResultUrls: Set<String> = emptySet()
    private var recentlyFoundStationUrls: Set<String> = emptySet()
    private var letterFilter: String? = null
    private var favoritesOnly = false
    private var searchRequestId = 0
    private var disposed = false
    private lateinit var importButton: Button
    private lateinit var searchButton: Button
    private lateinit var urlImportButton: Button
    private var urlImportRequestId = 0

    fun show(fullscreen: Boolean = false, onFullscreenDismiss: (() -> Unit)? = null) {
        val root = LinearLayout(uiContext).apply {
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

        val header = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(uiContext).apply {
            text = s(R.string.radio_card_title)
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        header.addView(Button(uiContext).apply {
            text = s(R.string.plugins_close)
            minHeight = dp(40)
            styleButton(this, primary = true)
            setDebouncedClickListener { if (::dialog.isInitialized) dialog.dismiss() }
        }, LinearLayout.LayoutParams(dp(96), dp(42)))
        root.addView(header)

        root.addView(TextView(uiContext).apply {
            text = s(R.string.radio_now_playing)
            textSize = 13f
            setTextColor(0xFFB8D7E3.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        currentStation = TextView(uiContext).apply {
            text = s(R.string.radio_station_not_selected)
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = cardBackground(0xFF204A62.toInt())
        }
        root.addView(currentStation, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6); bottomMargin = dp(4) })

        currentTrack = TextView(uiContext).apply {
            text = "Тег недоступен"
            textSize = 15f
            setTextColor(0xFFB8D7E3.toInt())
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                setColor(0xFF173B55.toInt())
                setStroke(dp(1), 0x5548C9B0)
                cornerRadius = dp(12).toFloat()
            }
        }
        root.addView(currentTrack, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(4) })
        val trackActions = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            showDividers = LinearLayout.SHOW_DIVIDER_NONE
        }
        findTrackButton = Button(uiContext).apply {
            text = "Найти трек"; isAllCaps = false; minHeight = dp(42); styleButton(this); isEnabled = false
            setDebouncedClickListener {
                val snapshot = RadioPlaybackState.current()
                if (snapshot.hasTrack) openTrackSearch(snapshot.searchQuery)
            }
        }
        downloadTrackButton = Button(uiContext).apply {
            text = "Скачать трек"; isAllCaps = false; minHeight = dp(42); styleButton(this, primary = true); isEnabled = false
            setDebouncedClickListener {
                val snapshot = RadioPlaybackState.current()
                val url = snapshot.downloadUrl
                if (!snapshot.hasTrack) return@setDebouncedClickListener
                if (url.isNullOrBlank()) {
                    AlertDialog.Builder(uiContext)
                        .setMessage("Радиостанция не предоставила прямую ссылку на аудиофайл. Открыть поиск этой композиции в браузере?")
                        .setNegativeButton("Отмена", null)
                        .setPositiveButton("Найти") { _, _ ->
                            openTrackSearch(snapshot.searchQuery)
                        }
                        .show()
                } else {
                    onDownloadTrack(url, snapshot.searchQuery.ifBlank { "ivan-radio-track" })
                }
            }
        }
        trackActions.addView(findTrackButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            rightMargin = dp(6)
        })
        trackActions.addView(downloadTrackButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            leftMargin = dp(6)
        })
        root.addView(trackActions, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        status = TextView(uiContext).apply {
            text = s(R.string.radio_status_ready)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFB8D7E3.toInt())
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                setColor(0xFF173B55.toInt())
                setStroke(dp(1), 0x3348C9B0)
                cornerRadius = dp(12).toFloat()
            }
        }
        root.addView(status, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })

        val controls = LinearLayout(uiContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(2), 0, dp(4))
        }
        fun control(label: String, primary: Boolean = false, onClick: () -> Unit) = Button(uiContext).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            minHeight = dp(44)
            minWidth = 0
            setPadding(dp(8), dp(4), dp(8), dp(4))
            styleButton(this, primary = primary)
            setDebouncedClickListener { onClick() }
        }
        playPauseButton = control("▶ " + s(R.string.radio_start), primary = true) { togglePlayback() }
        controls.addView(playPauseButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(50)
        ).apply { bottomMargin = dp(8) })
        val stationControls = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        stationControls.addView(control("⏮ " + s(R.string.radio_previous)) { moveStation(-1) },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(5) })
        stationControls.addView(control("⏹ " + s(R.string.radio_stop)) { send(RadioPluginBridge.ACTION_STOP) },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(5); rightMargin = dp(5) })
        stationControls.addView(control("⏭ " + s(R.string.radio_next)) { moveStation(1) },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(5) })
        controls.addView(stationControls, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        root.addView(controls, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })

        val audioManager = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val volumeRow = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val volumeLabel = TextView(uiContext).apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFB8D7E3.toInt())
        }
        val volumeMax = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val volumeSeek = SeekBar(uiContext).apply {
            max = volumeMax
            progressTintList = ColorStateList.valueOf(0xFF48C9B0.toInt())
            thumbTintList = ColorStateList.valueOf(0xFFB8F2E6.toInt())
            progress = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, volumeMax)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    volumeLabel.text = s(R.string.radio_volume_percent, progress * 100 / volumeMax)
                    if (fromUser) runCatching {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        volumeLabel.text = s(R.string.radio_volume_percent, volumeSeek.progress * 100 / volumeMax)
        volumeRow.addView(volumeLabel, LinearLayout.LayoutParams(dp(100), -2))
        volumeRow.addView(volumeSeek, LinearLayout.LayoutParams(0, dp(44), 1f))
        root.addView(volumeRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })

        val diagnosticButton = Button(uiContext).apply {
            text = s(R.string.radio_diagnostic_copy)
            isAllCaps = false
            textSize = 12f
            minHeight = dp(40)
            styleButton(this)
            setDebouncedClickListener { showDiagnostic() }
        }
        root.addView(diagnosticButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })

        val toolsToggle = Button(uiContext).apply {
            text = s(R.string.radio_tools_collapsed)
            isAllCaps = false
            textSize = 12f
            minHeight = dp(40)
            styleButton(this)
        }
        root.addView(toolsToggle, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(6) })
        toolsPanel = LinearLayout(uiContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(2), 0, dp(6))
        }
        searchInput = EditText(uiContext).apply {
            hint = s(R.string.radio_search_hint)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextSize(14f)
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFFB8D7E3.toInt())
            backgroundTintList = null
            setOnEditorActionListener { view, actionId, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) {
                    searchCatalog(view.text.toString())
                    true
                } else false
            }
        }
        searchInput.setPadding(dp(12), dp(8), dp(12), dp(8))
        searchInput.background = GradientDrawable().apply {
            setColor(0xFF102B43.toInt())
            setStroke(dp(1), 0xFF48C9B0.toInt())
            cornerRadius = dp(12).toFloat()
        }
        toolsPanel.addView(searchInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52)
        ).apply {
            leftMargin = -dp(4)
            rightMargin = -dp(4)
            bottomMargin = dp(8)
        })
        val toolActions = LinearLayout(uiContext).apply { orientation = LinearLayout.VERTICAL }
        fun toolAction(label: String, action: () -> Unit) = Button(uiContext).apply {
            text = label
            isAllCaps = false
            textSize = 11f
            minHeight = dp(54)
            minimumHeight = dp(54)
            setPadding(dp(6), dp(8), dp(6), dp(8))
            styleButton(this)
            setDebouncedClickListener { action() }
        }
        val searchActions = LinearLayout(uiContext).apply { orientation = LinearLayout.HORIZONTAL }
        searchButton = toolAction(s(R.string.radio_search)) { searchCatalog(searchInput.text.toString()) }
        searchActions.addView(searchButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            rightMargin = dp(5)
        })
        importButton = toolAction(s(R.string.radio_import_json_zip)) {
            importButton.isEnabled = false
            showStatus(RadioPluginBridge.STATUS_CONNECTING, s(R.string.radio_waiting_for_file))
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
                            showStatus(RadioPluginBridge.STATUS_STOPPED, s(R.string.radio_imported_count, count))
                        }.onFailure { error ->
                            val cancelled = error is java.util.concurrent.CancellationException
                            showStatus(if (cancelled) RadioPluginBridge.STATUS_STOPPED else RadioPluginBridge.STATUS_ERROR,
                                if (cancelled) s(R.string.radio_import_cancelled) else error.localizedMessage ?: s(R.string.radio_import_failed))
                        }
                    }
                }
            }.onFailure { error ->
                importButton.isEnabled = true
                showStatus(RadioPluginBridge.STATUS_ERROR, error.localizedMessage ?: s(R.string.radio_file_picker_failed))
            }
        }
        searchActions.addView(importButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            leftMargin = dp(5)
        })
        toolActions.addView(searchActions, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(7) })
        toolActions.addView(toolAction("＋ " + s(R.string.radio_add_station_short)) { addStation() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply {
                bottomMargin = dp(7)
            })
        urlImportButton = toolAction(s(R.string.radio_import_url)) { promptImportUrl() }
        toolActions.addView(urlImportButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        toolsPanel.addView(toolActions)
        root.addView(toolsPanel, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })
        toolsToggle.setDebouncedClickListener {
            val expanded = toolsPanel.visibility != View.VISIBLE
            toolsPanel.visibility = if (expanded) View.VISIBLE else View.GONE
            toolsToggle.text = if (expanded) s(R.string.radio_tools_expanded) else s(R.string.radio_tools_collapsed)
        }

        stationsList = LinearLayout(uiContext).apply { orientation = LinearLayout.VERTICAL }
        root.addView(TextView(uiContext).apply {
            text = s(R.string.radio_stations)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF8FD9D0.toInt())
            setPadding(0, dp(7), 0, dp(4))
        })
        val stationFilters = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(5))
        }
        fun filterButton(symbol: String, description: String, selected: Boolean, action: () -> Unit) =
            TextView(uiContext).apply {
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
        allStationsFilterButton = filterButton("☷", s(R.string.radio_all_stations), !favoritesOnly) {
            favoritesOnly = false
            renderStations()
        }
        favoritesFilterButton = filterButton("⚑", s(R.string.radio_favorite_stations), favoritesOnly) {
            favoritesOnly = true
            renderStations()
        }
        stationFilters.addView(allStationsFilterButton, LinearLayout.LayoutParams(dp(48), dp(40)).apply { rightMargin = dp(8) })
        stationFilters.addView(favoritesFilterButton, LinearLayout.LayoutParams(dp(48), dp(40)).apply { rightMargin = dp(8) })
        stationFilters.addView(Button(uiContext).apply {
            text = "Очистить список"
            isAllCaps = false
            textSize = 11f
            minHeight = dp(40)
            minimumHeight = dp(40)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            styleButton(this)
            setDebouncedClickListener { confirmClearAllStations() }
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        root.addView(stationFilters)
        alphabetRow = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val alphabetScroll = HorizontalScrollView(uiContext).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(alphabetRow, ViewGroup.LayoutParams(-2, dp(42)))
        }
        root.addView(alphabetScroll, LinearLayout.LayoutParams(-1, dp(44)))
        val stationListFrame = android.widget.FrameLayout(uiContext).apply {
            addView(stationsList, android.widget.FrameLayout.LayoutParams(-1, -2))
        }
        root.addView(stationListFrame, LinearLayout.LayoutParams(-1, -2))

        val scroll = ScrollView(uiContext).apply {
            isFillViewport = true
            clipChildren = false
            clipToPadding = false
            setPadding(0, dp(2), 0, dp(72))
            addView(root, ViewGroup.LayoutParams(-1, if (fullscreen) -1 else -2))
        }
        val dialogContent = android.widget.FrameLayout(uiContext).apply {
            clipChildren = false
            clipToPadding = false
            addView(scroll, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(TextView(uiContext).apply {
                text = "↑"
                contentDescription = s(R.string.radio_scroll_up)
                gravity = Gravity.CENTER
                textSize = 22f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFFFFFFFF.toInt())
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    setColor(0xFF168B83.toInt())
                    setStroke(dp(1), 0xFF8FE3D0.toInt())
                    cornerRadius = dp(24).toFloat()
                }
                elevation = dp(8).toFloat()
                setOnClickListener { scroll.smoothScrollTo(0, 0) }
            }, android.widget.FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = dp(18)
                bottomMargin = dp(18)
            })
        }
        dialog = AlertDialog.Builder(uiContext).setView(dialogContent).create()
        fun disposeDialogResources() {
            if (disposed) return
            disposed = true
            searchRequestId++
            urlImportRequestId++
            stateSubscription?.cancel()
            stateSubscription = null
            stateScope.cancel()
            mainHandler.removeCallbacksAndMessages(null)
            io.shutdownNow()
        }
        dialog.setOnDismissListener {
            disposeDialogResources()
            if (fullscreen) onFullscreenDismiss?.invoke()
        }
        try {
            dialog.show()
        } catch (error: RuntimeException) {
            // AlertDialog.show() can throw BadTokenException when an Activity is
            // finishing or its window was detached between the caller's check and show().
            disposeDialogResources()
            throw error
        }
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
                    currentTrack.text = snapshot.trackLabel
                    findTrackButton.isEnabled = snapshot.hasTrack
                    downloadTrackButton.isEnabled = snapshot.hasTrack
                    showStatus(snapshot.state, snapshot.detail)
                }
            }
        }
        renderStations()
    }

    /** Open a real browser search URL; ACTION_WEB_SEARCH is not reliably handled on Huawei devices without GMS. */
    private fun openTrackSearch(query: String) {
        if (query.isBlank()) {
            Toast.makeText(uiContext, "Название композиции пока не получено от станции", Toast.LENGTH_SHORT).show()
            return
        }
        val urls = listOf(
            "https://yandex.ru/search/?text=${Uri.encode(query)}",
            "https://www.google.com/search?q=${Uri.encode(query)}"
        )
        for (url in urls) {
            val opened = runCatching {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }.isSuccess
            if (opened) return
        }
        Toast.makeText(uiContext, "Не удалось открыть браузер для поиска", Toast.LENGTH_LONG).show()
    }

    private fun showStatus(state: String, detail: String) {
        if (!::status.isInitialized) return
        currentState = state
        val safeDetail = sanitizeRadioMessage(detail)
        val label = when (state) {
            RadioPluginBridge.STATUS_PLAYING -> s(R.string.radio_status_playing)
            RadioPluginBridge.STATUS_CONNECTING, RadioPluginBridge.STATUS_BUFFERING -> s(R.string.radio_status_connecting)
            RadioPluginBridge.STATUS_PAUSED -> s(R.string.radio_status_paused)
            RadioPluginBridge.STATUS_ERROR -> s(R.string.radio_status_error)
            else -> s(R.string.radio_status_ready)
        }
        status.text = if (state == RadioPluginBridge.STATUS_ERROR) {
            s(R.string.radio_error_detail, safeDetail.ifBlank { s(R.string.radio_reason_unspecified) })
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
        playPauseButton.text = if (state == RadioPluginBridge.STATUS_PLAYING) "⏸ " + s(R.string.radio_pause) else "▶ " + s(R.string.radio_start)
        lastDiagnostic = buildString {
            append(s(R.string.radio_diagnostic_title) + "\n")
            append(s(R.string.radio_diagnostic_time)).append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())).append('\n')
            append(s(R.string.radio_diagnostic_station)).append(store.all().getOrNull(selectedIndex)?.name ?: currentStation.text).append('\n')
            append(s(R.string.radio_diagnostic_state)).append(label).append('\n')
            append(s(R.string.radio_diagnostic_detail)).append(safeDetail.ifBlank { s(R.string.radio_no_details) }).append('\n')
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
        currentStation.text = allStations.getOrNull(selectedIndex)?.name ?: s(R.string.radio_station_not_selected)

        val russianLetters = ('А'..'Я').map { it.toString() }
        val latinLetters = ('A'..'Z').map { it.toString() }
        val alphabet = listOf(s(R.string.radio_filter_all), "#") + russianLetters + latinLetters
        val sourceStations = if (favoritesOnly) store.favorites() else allStations
        val sortedStations = sourceStations.sortedWith { first, second ->
            // Put stations returned by the latest online catalogue search before
            // the saved catalogue, while keeping the existing alphabetical order
            // within both groups.
            val firstIsCatalogResult = RadioStationStore.normalizeUrl(first.streamUrl) in catalogResultUrls
            val secondIsCatalogResult = RadioStationStore.normalizeUrl(second.streamUrl) in catalogResultUrls
            if (firstIsCatalogResult != secondIsCatalogResult) {
                if (firstIsCatalogResult) -1 else 1
            } else {
                val collator = java.text.Collator.getInstance(Locale("ru")).apply {
                    strength = java.text.Collator.PRIMARY
                }
                val byName = collator.compare(first.name.trim(), second.name.trim())
                if (byName != 0) byName else first.name.compareTo(second.name, ignoreCase = true)
            }
        }
        if (::alphabetRow.isInitialized) {
            alphabetRow.removeAllViews()
            alphabet.forEach { letter ->
                val key = if (letter == s(R.string.radio_filter_all)) null else letter
                val hasStations = key == null || sortedStations.any { station ->
                    val first = station.name.trim().firstOrNull()?.uppercaseChar()
                    if (key == "#") first == null || !first.isLetter()
                    else first?.toString() == key
                }
                val button = Button(uiContext).apply {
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
                alphabetRow.addView(button, LinearLayout.LayoutParams(dp(if (letter == s(R.string.radio_filter_all)) 52 else 38), dp(36)).apply {
                    rightMargin = dp(4)
                })
            }
        }
        val query = filterQuery.trim()
        val visibleStations = sortedStations.filter { station ->
            val nameMatch = query.isBlank() ||
                if (isFrequencyQuery(query)) stationMatchesFrequency(station, query)
                else station.name.contains(query, ignoreCase = true) ||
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
            val isCatalogResult = RadioStationStore.normalizeUrl(station.streamUrl) in catalogResultUrls
            val isRecentlyFound = RadioStationStore.normalizeUrl(station.streamUrl) in recentlyFoundStationUrls
            val row = LinearLayout(uiContext).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                isClickable = true
                isFocusable = true
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = GradientDrawable().apply {
                    setColor(when {
                        index == selectedIndex -> 0xFF28566B.toInt()
                        isRecentlyFound -> 0xFF205B63.toInt()
                        else -> 0xFF1A3B53.toInt()
                    })
                    if (isRecentlyFound) setStroke(dp(2), 0xFF72E0C8.toInt())
                    cornerRadius = dp(14).toFloat()
                }
                setDebouncedClickListener {
                    selectedIndex = index
                    store.setCurrentIndex(index)
                    play(station)
                    renderStations()
                }
            }
            val stationTitleRow = LinearLayout(uiContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            stationTitleRow.addView(TextView(uiContext).apply {
                text = station.name
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFFFFFFFF.toInt())
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (isRecentlyFound) {
                stationTitleRow.addView(TextView(uiContext).apply {
                    text = "НАЙДЕНО"
                    textSize = 9f
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setTextColor(0xFFFFFFFF.toInt())
                    setPadding(dp(7), dp(3), dp(7), dp(3))
                    background = GradientDrawable().apply {
                        setColor(0xFF168B83.toInt())
                        cornerRadius = dp(7).toFloat()
                    }
                }, LinearLayout.LayoutParams(-2, dp(26)).apply { rightMargin = dp(5) })
            }
            val favorite = store.isFavorite(station)
            stationTitleRow.addView(TextView(uiContext).apply {
                text = if (favorite) "⚑" else "⚐"
                contentDescription = if (favorite) s(R.string.radio_remove_favorite) else s(R.string.radio_add_favorite)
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
            row.addView(TextView(uiContext).apply {
                text = station.genre.ifBlank { s(R.string.radio_genre_unspecified) }
                textSize = 12f
                setTextColor(0xFFB8D7E3.toInt())
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val checkResult = TextView(uiContext).apply {
                text = s(R.string.radio_stream_not_checked)
                textSize = 11f
                setTextColor(0xFFB8D7E3.toInt())
                setPadding(0, dp(5), 0, dp(2))
            }
            row.addView(checkResult)
            val stationActions = LinearLayout(uiContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }
            val checkButton = Button(uiContext).apply {
                text = s(R.string.radio_check)
                isAllCaps = false
                textSize = 11f
                minHeight = dp(44)
                minimumHeight = dp(44)
                setPadding(dp(8), dp(7), dp(8), dp(7))
                styleButton(this)
                setDebouncedClickListener {
                    isEnabled = false
                    text = s(R.string.radio_checking)
                    checkResult.text = s(R.string.radio_checking_details)
                    showStatus(RadioPluginBridge.STATUS_CONNECTING, s(R.string.radio_checking_station, station.name))
                    io.execute {
                        val failure = RadioStationCatalog.checkStream(station.streamUrl)
                        activity.runOnUiThread {
                            if (disposed || activity.isFinishing || activity.isDestroyed ||
                                !::dialog.isInitialized || !dialog.isShowing
                            ) return@runOnUiThread
                            isEnabled = true
                            text = s(R.string.radio_check)
                            if (failure == null) {
                                checkResult.text = s(R.string.radio_server_responds)
                                checkResult.setTextColor(0xFF8FE3C0.toInt())
                                showStatus(RadioPluginBridge.STATUS_STOPPED,
                                    s(R.string.radio_server_stream_ok, station.name))
                            } else {
                                checkResult.text = s(R.string.radio_check_failed, sanitizeRadioMessage(failure))
                                checkResult.setTextColor(0xFFFFC078.toInt())
                                showStatus(RadioPluginBridge.STATUS_ERROR,
                                    s(R.string.radio_station_error, station.name, sanitizeRadioMessage(failure)))
                            }
                        }
                    }
                }
            }
            stationActions.addView(checkButton, LinearLayout.LayoutParams(0, dp(44), 1f))
            stationActions.addView(Button(uiContext).apply {
                text = s(R.string.radio_delete)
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
            stationsList.addView(TextView(uiContext).apply {
                text = when {
                    favoritesOnly -> s(R.string.radio_no_favorites)
                    query.isNotBlank() -> s(R.string.radio_no_saved_matches, query)
                    else -> s(R.string.radio_empty_open_search)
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

    private fun confirmClearAllStations() {
        val count = store.all().size
        if (count == 0) {
            Toast.makeText(uiContext, "Список радиостанций уже пуст", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(uiContext)
            .setTitle("Очистить все радиостанции?")
            .setMessage("Будут удалены все $count сохранённых станций, включая импортированные и добавленные вручную, а также список избранного. Это действие нельзя отменить.")
            .setNegativeButton(s(R.string.plugins_cancel), null)
            .setPositiveButton("Очистить") { _, _ ->
                val snapshot = RadioPlaybackState.current()
                if (snapshot.state != RadioPluginBridge.STATUS_STOPPED) {
                    runCatching { RadioPluginBridge.send(activity, RadioPluginBridge.ACTION_STOP) }
                }
                val removed = store.clearAll()
                selectedIndex = 0
                catalogResultUrls = emptySet()
                recentlyFoundStationUrls = emptySet()
                filterQuery = ""
                letterFilter = null
                favoritesOnly = false
                if (::searchInput.isInitialized) searchInput.text?.clear()
                renderStations()
                showStatus(
                    RadioPluginBridge.STATUS_STOPPED,
                    "Список очищен: удалено станций — $removed"
                )
            }
            .show()
    }

    private fun confirmRemoveStation(station: RadioStation) {
        AlertDialog.Builder(uiContext)
            .setTitle(s(R.string.radio_delete_title))
            .setMessage(s(R.string.radio_delete_message, station.name))
            .setNegativeButton(s(R.string.plugins_cancel), null)
            .setPositiveButton(s(R.string.radio_delete)) { _, _ ->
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
                    if (removed) s(R.string.radio_station_removed, station.name) else s(R.string.radio_station_already_removed)
                )
            }
            .show()
    }

    private fun showDiagnostic() {
        AlertDialog.Builder(uiContext)
            .setTitle(s(R.string.radio_diagnostic))
            .setMessage(lastDiagnostic)
            .setNegativeButton(s(R.string.plugins_close), null)
            .setPositiveButton(s(R.string.radio_copy)) { _, _ ->
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText(s(R.string.radio_diagnostic_clip_label), lastDiagnostic))
                Toast.makeText(uiContext, s(R.string.radio_diagnostic_copied), Toast.LENGTH_SHORT).show()
            }.show()
    }

    private fun togglePlayback() {
        when (currentState) {
            RadioPluginBridge.STATUS_PLAYING -> send(RadioPluginBridge.ACTION_PAUSE)
            RadioPluginBridge.STATUS_PAUSED -> send(RadioPluginBridge.ACTION_RESUME)
            else -> store.all().getOrNull(selectedIndex)?.let { play(it) }
                ?: showStatus(RadioPluginBridge.STATUS_ERROR, s(R.string.radio_select_station_first))
        }
    }

    private fun moveStation(delta: Int) {
        val all = store.all()
        if (all.isEmpty()) {
            showStatus(RadioPluginBridge.STATUS_ERROR, s(R.string.radio_station_list_empty))
            return
        }
        selectedIndex = (selectedIndex + delta + all.size) % all.size
        store.setCurrentIndex(selectedIndex)
        renderStations()
        play(all[selectedIndex])
    }

    private fun isFrequencyQuery(value: String): Boolean {
        val compact = value.trim().replace(",", ".").replace(Regex("\\s+"), "")
        return Regex("""^\d{2,3}(?:\.\d{1,2})?(?:fm|мгц|mhz)?$""", RegexOption.IGNORE_CASE)
            .matches(compact)
    }

    private fun stationMatchesFrequency(station: RadioStation, query: String): Boolean {
        val requested = query.trim().replace(",", ".")
            .replace(Regex("""(?:fm|мгц|mhz)$""", RegexOption.IGNORE_CASE), "")
            .toDoubleOrNull() ?: return false
        val frequencyPattern = Regex("""(?<!\d)(\d{2,3})[.,](\d{1,2})(?!\d)""")
        return frequencyPattern.findAll("${station.name} ${station.genre}").any { match ->
            val frequency = "${match.groupValues[1]}.${match.groupValues[2]}".toDoubleOrNull()
            frequency != null && kotlin.math.abs(frequency - requested) < 0.001
        }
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
            catalogResultUrls = emptySet()
            recentlyFoundStationUrls = emptySet()
            renderStations()
            searchButton.isEnabled = true
            showStatus(RadioPluginBridge.STATUS_STOPPED, s(R.string.radio_showing_saved_stations))
            return
        }
        filterQuery = normalized
        catalogResultUrls = emptySet()
        recentlyFoundStationUrls = emptySet()
        renderStations()

        // FM-frequency queries are a local filter: the online directory searches
        // station names/tags, not terrestrial FM frequencies. Do not send a frequency
        // to that API and report a misleading catalogue error.
        if (isFrequencyQuery(normalized)) {
            searchButton.isEnabled = true
            val matches = store.all().count { station ->
                stationMatchesFrequency(station, normalized)
            }
            showStatus(
                RadioPluginBridge.STATUS_STOPPED,
                "Поиск по частоте $normalized: найдено станций — $matches"
            )
            return
        }

        // Search the online catalogue even when local matches exist; the visible list
        // remains filtered locally while new catalogue results are merged into the store.
        searchButton.isEnabled = false
        showStatus(RadioPluginBridge.STATUS_CONNECTING, s(R.string.radio_searching_catalog))
        io.execute {
            val result = runCatching { RadioStationCatalog.search(normalized) }
            activity.runOnUiThread {
                if (disposed || requestId != searchRequestId || activity.isFinishing || activity.isDestroyed ||
                    !::status.isInitialized || !::dialog.isInitialized || !dialog.isShowing
                ) return@runOnUiThread
                searchButton.isEnabled = true
                result.onSuccess { found ->
                    if (found.isEmpty()) {
                        showStatus(RadioPluginBridge.STATUS_ERROR, s(R.string.radio_no_streams_found, normalized))
                    } else {
                        val storedResults = found.mapNotNull { station ->
                            runCatching { store.add(station.name, station.streamUrl, station.genre) }.getOrNull()
                        }
                        catalogResultUrls = storedResults.map {
                            RadioStationStore.normalizeUrl(it.streamUrl)
                        }.toSet()
                        recentlyFoundStationUrls = catalogResultUrls
                        renderStations()
                        // Highlight new results briefly so the user can identify them;
                        // keep them at the top after the highlight fades.
                        mainHandler.postDelayed({
                            if (!disposed && recentlyFoundStationUrls == catalogResultUrls) {
                                recentlyFoundStationUrls = emptySet()
                                if (::dialog.isInitialized && dialog.isShowing) renderStations()
                            }
                        }, 10_000L)
                        selectedIndex = store.currentIndex().coerceIn(0, (store.all().size - 1).coerceAtLeast(0))
                        filterQuery = normalized
                        renderStations()
                        val shown = store.all().count { station ->
                            station.name.contains(normalized, true) || station.genre.contains(normalized, true)
                        }
                        showStatus(RadioPluginBridge.STATUS_STOPPED,
                            if (shown > 0) s(R.string.radio_added_matches, found.size, shown)
                            else s(R.string.radio_found_clear_filter, found.size))
                        if (shown == 0) {
                            filterQuery = ""
                            renderStations()
                        }
                    }
                }.onFailure { error ->
                    showStatus(RadioPluginBridge.STATUS_ERROR, s(R.string.radio_catalog_error, sanitizeRadioMessage(error.localizedMessage ?: s(R.string.radio_no_connection))))
                }
            }
        }
    }

    private fun promptImportUrl() {
        val urlInput = EditText(uiContext).apply {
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
        val content = LinearLayout(uiContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), 0)
            addView(urlInput, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)
            ))
            addView(TextView(uiContext).apply {
                text = s(R.string.radio_url_import_help)
                textSize = 12f
                setTextColor(0xFFB8D7E3.toInt())
                setPadding(0, dp(8), 0, 0)
            })
        }
        AlertDialog.Builder(uiContext)
            .setTitle(s(R.string.radio_url_import_title))
            .setView(content)
            .setNegativeButton(s(R.string.plugins_cancel), null)
            .setPositiveButton(s(R.string.radio_find_and_load)) { _, _ ->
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
            showStatus(RadioPluginBridge.STATUS_ERROR, s(R.string.radio_invalid_https_url))
            return
        }
        val requestId = ++urlImportRequestId
        urlImportButton.isEnabled = false
        searchButton.isEnabled = false
        showStatus(RadioPluginBridge.STATUS_CONNECTING, s(R.string.radio_downloading_stations))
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
                    showStatus(RadioPluginBridge.STATUS_STOPPED, s(R.string.radio_imported_count, count))
                }.onFailure { error ->
                    showStatus(RadioPluginBridge.STATUS_ERROR,
                        error.localizedMessage ?: s(R.string.radio_download_failed))
                }
            }
        }
    }

    private fun fetchAndImportStationPack(source: String): Int {
        var current = java.net.URL(source)
        var redirects = 0
        while (true) {
            require(current.protocol.equals("https", ignoreCase = true)) {
                s(R.string.radio_redirect_http_forbidden)
            }
            val connection = current.openConnection() as? java.net.HttpURLConnection
                ?: error(s(R.string.radio_https_open_failed))
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("Accept", "application/json, application/zip, application/octet-stream")
                connection.setRequestProperty("User-Agent", "IvanAI-Radio/1.0")
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: error(s(R.string.radio_redirect_missing_location))
                    require(redirects < 5) { s(R.string.radio_too_many_redirects) }
                    val next = java.net.URL(current, location)
                    require(next.protocol.equals("https", ignoreCase = true) && next.toURI().rawUserInfo.isNullOrBlank()) {
                        s(R.string.radio_unsafe_redirect_forbidden)
                    }
                    current = next
                    redirects++
                    continue
                }
                require(code in 200..299) { s(R.string.radio_http_error, code) }
                val bytes = connection.inputStream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 2 * 1024 * 1024) {
                            s(R.string.radio_package_too_large)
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
        fun stationInput(hintText: String, uri: Boolean = false) = EditText(uiContext).apply {
            hint = hintText
            if (uri) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFFB8D7E3.toInt())
            backgroundTintList = ColorStateList.valueOf(0xFF48C9B0.toInt())
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val name = stationInput(s(R.string.radio_station_name_hint))
        val url = stationInput(s(R.string.radio_stream_url_hint), uri = true)
        val box = LinearLayout(uiContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), 0)
            addView(name)
            addView(url)
        }
        AlertDialog.Builder(uiContext).setTitle(s(R.string.radio_add_station_title)).setView(box)
            .setNegativeButton(s(R.string.plugins_cancel), null).setPositiveButton(s(R.string.radio_check_and_add)) { _, _ ->
                val stationName = name.text.toString().trim()
                val stream = url.text.toString().trim()
                if (stationName.isBlank() || !RadioStation.isValidStreamUrl(stream)) {
                    showStatus(RadioPluginBridge.STATUS_ERROR, s(R.string.radio_name_and_url_required))
                    return@setPositiveButton
                }
                showStatus(RadioPluginBridge.STATUS_CONNECTING, s(R.string.radio_checking_stream))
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
                                showStatus(RadioPluginBridge.STATUS_STOPPED, s(R.string.radio_station_added))
                            }
                            .onFailure { showStatus(RadioPluginBridge.STATUS_ERROR, it.localizedMessage ?: s(R.string.radio_save_station_failed)) }
                    }
                }
            }.show()
    }

    private fun play(station: RadioStation) {
        store.setCurrentIndex(selectedIndex)
        currentStation.text = station.name
        try {
            RadioPluginBridge.send(activity, RadioPluginBridge.ACTION_PLAY, station.name, station.streamUrl)
            showStatus(RadioPluginBridge.STATUS_CONNECTING, s(R.string.radio_connecting_station, station.name))
        } catch (e: Exception) {
            showStatus(RadioPluginBridge.STATUS_ERROR, e.localizedMessage ?: s(R.string.radio_plugin_not_installed))
        }
    }

    private fun send(action: String) {
        try {
            val station = store.all().getOrNull(selectedIndex)
            RadioPluginBridge.send(activity, action, station?.name, station?.streamUrl)
        } catch (e: Exception) {
            showStatus(RadioPluginBridge.STATUS_ERROR, s(R.string.radio_plugin_command_error, e.localizedMessage ?: e.javaClass.simpleName))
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
            .replace(Regex("""https?://\S+"""), s(R.string.radio_stream_link))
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
