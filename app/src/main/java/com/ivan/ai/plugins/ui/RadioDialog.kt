package com.ivan.ai.plugins.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.media.AudioManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.text.Editable
import android.text.TextWatcher
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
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
    private val onImportStationPack: (((Result<Int>) -> Unit) -> Unit) = {}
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
    private lateinit var importedFilterButton: TextView
    private lateinit var status: TextView
    private lateinit var currentStation: TextView
    private lateinit var currentTrack: TextView
    private lateinit var trackSearchButton: Button
    private lateinit var playPauseButton: Button
    private lateinit var toolsPanel: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var dialog: AlertDialog
    private val stateScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateSubscription: Job? = null
    private var currentState = RadioPluginBridge.STATUS_STOPPED
    private var lastDiagnostic = s(R.string.radio_diag_not_started)
    private var filterQuery = ""
    private var letterFilter: String? = null
    private var favoritesOnly = false
    private var searchRequestId = 0
    private var disposed = false
    private lateinit var importButton: Button
    private lateinit var searchButton: Button
    private lateinit var urlImportButton: Button
    private var urlImportRequestId = 0
    private var importedStationKeys: Set<String> = emptySet()
    private var importHighlightTimestamp = 0L
    private var importFilterOnly = false
    private var importExpiryTask: Runnable? = null
    private lateinit var selectionBar: LinearLayout
    private lateinit var selectionCountLabel: TextView
    private lateinit var selectionAllButton: Button
    private lateinit var selectionDeleteButton: Button
    private lateinit var themeToggleButton: Button
    private lateinit var dialogRoot: LinearLayout
    private var dialogFullscreen = false
    private var lightTheme = activity.getSharedPreferences("ivan_radio_ui", Context.MODE_PRIVATE).getBoolean("light_theme", false)
    private val theme: RadioThemeColors get() = if (lightTheme) RadioThemeColors.LIGHT else RadioThemeColors.DARK
    private val selectedStationKeys = linkedSetOf<String>()
    private var multiSelectMode = false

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
            background = windowBackground(fullscreen)
        }
        dialogRoot = root
        dialogFullscreen = fullscreen

        val header = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(uiContext).apply {
            text = s(R.string.radio_card_title)
            textSize = 12f
            maxLines = 1
            isSingleLine = true
            includeFontPadding = false
            ellipsize = android.text.TextUtils.TruncateAt.END
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(theme.textPrimary)
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        themeToggleButton = Button(uiContext).apply {
            minHeight = dp(40)
            styleButton(this)
            setDebouncedClickListener { toggleTheme() }
        }
        header.addView(themeToggleButton, LinearLayout.LayoutParams(dp(94), dp(42)).apply { marginEnd = dp(4) })
        header.addView(Button(uiContext).apply {
            text = s(R.string.plugins_close)
            minHeight = dp(40)
            styleButton(this, primary = true)
            setDebouncedClickListener { if (::dialog.isInitialized) dialog.dismiss() }
        }, LinearLayout.LayoutParams(dp(76), dp(42)))
        root.addView(header)

        root.addView(TextView(uiContext).apply {
            text = s(R.string.radio_now_playing)
            textSize = 13f
            setTextColor(theme.textSecondary)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        currentStation = TextView(uiContext).apply {
            text = s(R.string.radio_station_not_selected)
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.textPrimary)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = cardBackground(0xFF204A62.toInt())
        }
        root.addView(currentStation)

        currentTrack = TextView(uiContext).apply {
            text = s(R.string.radio_tag_unavailable)
            textSize = 15f
            setTextColor(theme.textSecondary)
            setPadding(dp(10), dp(6), dp(10), dp(8))
        }
        root.addView(currentTrack)
        val trackActions = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        trackSearchButton = Button(uiContext).apply {
            text = s(R.string.radio_find_and_download)
            isAllCaps = false
            minHeight = dp(48)
            minimumHeight = dp(48)
            styleButton(this)
            isEnabled = true
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setDebouncedClickListener { searchCurrentTrack() }
            setOnLongClickListener {
                showTrackSearchMenu()
                true
            }
        }
        trackActions.addView(trackSearchButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52)
        ))
        root.addView(trackActions)

        status = TextView(uiContext).apply {
            tag = "radio-status"
            text = s(R.string.radio_status_ready)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.textSecondary)
            setPadding(dp(10), dp(4), dp(10), dp(8))
        }
        root.addView(status)

        val controls = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        fun control(label: String, primary: Boolean = false, onClick: () -> Unit) = Button(uiContext).apply {
            text = label
            isAllCaps = false
            textSize = 11f
            minHeight = dp(48)
            minimumHeight = dp(48)
            minWidth = 0
            setPadding(dp(8), dp(8), dp(8), dp(8))
            styleButton(this, primary = primary)
            setDebouncedClickListener { onClick() }
        }
        controls.addView(control("⏮ " + s(R.string.radio_previous)) { moveStation(-1) },
            LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(5) })
        playPauseButton = control("▶ " + s(R.string.radio_start), primary = true) { togglePlayback() }
        controls.addView(playPauseButton, LinearLayout.LayoutParams(0, dp(52), 1.15f).apply { marginStart = dp(5); marginEnd = dp(5) })
        controls.addView(control("⏹ " + s(R.string.radio_stop)) { send(RadioPluginBridge.ACTION_STOP) },
            LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(5); marginEnd = dp(5) })
        controls.addView(control("⏭ " + s(R.string.radio_next)) { moveStation(1) },
            LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(5) })
        root.addView(controls)

        val audioManager = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val volumeRow = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val volumeLabel = TextView(uiContext).apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.textSecondary)
        }
        val volumeMax = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val volumeSeek = SeekBar(uiContext).apply {
            max = volumeMax
            progressTintList = ColorStateList.valueOf(theme.accent)
            thumbTintList = ColorStateList.valueOf(theme.controlThumb)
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
        root.addView(volumeRow)

        toolsPanel = LinearLayout(uiContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(2), 0, dp(6))
        }
        searchInput = EditText(uiContext).apply {
            hint = s(R.string.radio_search_hint)
            isSingleLine = true
            setHorizontallyScrolling(true)
            minWidth = 0
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextSize(14f)
            setTextColor(theme.textPrimary)
            setHintTextColor(theme.textHint)
            backgroundTintList = ColorStateList.valueOf(theme.accent)
            setOnEditorActionListener { view, actionId, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) {
                    searchCatalog(view.text.toString())
                    true
                } else false
            }
        }
        val searchRow = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        searchRow.addView(searchInput, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            width = 0
            weight = 1f
        })
        val clearSearchButton = TextView(uiContext).apply {
            text = "×"
            contentDescription = s(R.string.radio_clear_search)
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(theme.textPrimary)
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener { clearSearchAndShowAll() }
        }
        searchRow.addView(clearSearchButton, LinearLayout.LayoutParams(dp(44), dp(48)))
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                clearSearchButton.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        toolsPanel.addView(searchRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        val toolActions = LinearLayout(uiContext).apply { orientation = LinearLayout.VERTICAL }
        fun toolAction(label: String, action: () -> Unit) = Button(uiContext).apply {
            text = label
            isAllCaps = false
            textSize = 11f
            minHeight = dp(52)
            minimumHeight = dp(52)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            styleButton(this)
            setDebouncedClickListener { action() }
        }
        searchButton = toolAction(s(R.string.radio_search)) { searchCatalog(searchInput.text.toString()) }
        searchButton.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(56)
        )
        toolActions.addView(searchButton)
        importButton = toolAction(s(R.string.radio_import_json_zip)) {
            val stationsBeforeImport = stationSnapshot()
            importButton.isEnabled = false
            showStatus(RadioPluginBridge.STATUS_CONNECTING, s(R.string.radio_waiting_for_file))
            runCatching {
                onImportStationPack { result ->
                    activity.runOnUiThread {
                        if (disposed || !::dialog.isInitialized || !dialog.isShowing) return@runOnUiThread
                        importButton.isEnabled = true
                        result.onSuccess { count ->
                            recordImportedStations(stationsBeforeImport)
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
        val toolEntryRow = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val searchOpenButton = toolAction(s(R.string.radio_search_toggle)) {
            val keyboard = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            if (toolsPanel.visibility == View.VISIBLE) {
                keyboard.hideSoftInputFromWindow(searchInput.windowToken, 0)
                searchInput.clearFocus()
                toolsPanel.visibility = View.GONE
            } else {
                toolsPanel.visibility = View.VISIBLE
                searchInput.requestFocus()
                searchInput.post { keyboard.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT) }
            }
        }
        toolEntryRow.addView(searchOpenButton, LinearLayout.LayoutParams(0, dp(56), 1f).apply {
            marginEnd = dp(6)
        })
        toolEntryRow.addView(importButton, LinearLayout.LayoutParams(0, dp(56), 1f).apply {
            marginStart = dp(6)
        })
        root.addView(toolEntryRow)
        toolActions.addView(toolAction("＋ " + s(R.string.radio_add_station_short)) { addStation() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply { topMargin = dp(8) })
        urlImportButton = toolAction(s(R.string.radio_import_url)) { promptImportUrl() }
        toolActions.addView(urlImportButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply { topMargin = dp(8) })
        toolActions.addView(toolAction(s(R.string.radio_clear_station_list)) { confirmClearStationList() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply { topMargin = dp(8) })
        toolsPanel.addView(toolActions, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        root.addView(toolsPanel, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        selectionBar = LinearLayout(uiContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(9), dp(8), dp(9), dp(8))
            background = GradientDrawable().apply {
                setColor(theme.selectionPanel)
                setStroke(dp(1), theme.accentBorder)
                cornerRadius = dp(13).toFloat()
            }
        }
        val selectionActionsRow = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        selectionCountLabel = TextView(uiContext).apply {
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.textPrimary)
        }
        selectionActionsRow.addView(selectionCountLabel, LinearLayout.LayoutParams(0, dp(46), 1f))
        selectionAllButton = toolAction(s(R.string.radio_select_all)) {
            val allKeys = store.all().map(::stationSelectionKey).toSet()
            if (allKeys.isNotEmpty() && selectedStationKeys.containsAll(allKeys)) {
                selectedStationKeys.clear()
            } else {
                selectedStationKeys.clear()
                selectedStationKeys.addAll(allKeys)
            }
            updateSelectionBar()
            renderStations()
        }
        selectionActionsRow.addView(selectionAllButton,
            LinearLayout.LayoutParams(0, dp(46), 1.15f).apply { marginStart = dp(4) })
        selectionActionsRow.addView(toolAction(s(R.string.radio_cancel_selection)) {
            selectedStationKeys.clear()
            multiSelectMode = false
            renderStations()
        }, LinearLayout.LayoutParams(0, dp(46), 0.85f).apply { marginStart = dp(4) })
        selectionBar.addView(selectionActionsRow)
        selectionDeleteButton = toolAction(s(R.string.radio_delete_selected_count, 0)) { confirmBulkRemoveStations() }
        selectionBar.addView(selectionDeleteButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(5) })
        root.addView(selectionBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(5); bottomMargin = dp(4) })

        stationsList = LinearLayout(uiContext).apply { orientation = LinearLayout.VERTICAL }
        root.addView(TextView(uiContext).apply {
            text = s(R.string.radio_stations)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.sectionAccent)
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
                setTextColor(theme.textPrimary)
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(if (selected) theme.chipSelected else theme.chipSurface)
                    setStroke(dp(1), if (selected) theme.accentBorder else theme.border)
                }
                minWidth = dp(48)
                minimumWidth = dp(48)
                minHeight = dp(48)
                minimumHeight = dp(48)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
        allStationsFilterButton = filterButton("≡", s(R.string.radio_all_stations), !favoritesOnly) {
            favoritesOnly = false
            clearSearchAndShowAll()
        }
        favoritesFilterButton = filterButton("★", s(R.string.radio_favorite_stations), favoritesOnly) {
            favoritesOnly = true
            importFilterOnly = false
            renderStations()
        }
        importedFilterButton = TextView(uiContext).apply {
            text = s(R.string.radio_imported_filter_count, 0)
            gravity = Gravity.CENTER
            textSize = 12f
            setTextColor(theme.textPrimary)
            setPadding(dp(10), 0, dp(10), 0)
            minHeight = dp(48)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (importedStationKeys.isNotEmpty()) {
                    favoritesOnly = false
                    importFilterOnly = true
                    filterQuery = ""
                    letterFilter = null
                    if (::searchInput.isInitialized) searchInput.text?.clear()
                    renderStations()
                }
            }
        }
        stationFilters.addView(allStationsFilterButton, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(8) })
        stationFilters.addView(favoritesFilterButton, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(8) })
        stationFilters.addView(importedFilterButton, LinearLayout.LayoutParams(-2, dp(48)))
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
        lateinit var scroll: ScrollView
        val stationListFrame = android.widget.FrameLayout(uiContext).apply {
            addView(stationsList, android.widget.FrameLayout.LayoutParams(-1, -2))
        }
        root.addView(stationListFrame, LinearLayout.LayoutParams(-1, -2))

        val dialogContent = LinearLayout(uiContext).apply {
            orientation = LinearLayout.VERTICAL
            // The radio dialog is layered over the Plugins dialog. Paint the entire
            // bottom area opaquely so parent controls cannot show through around
            // the fixed scroll-arrow bar.
            background = windowBackground(fullscreen)
            setPadding(0, 0, 0, dp(12))
            clipToPadding = false
        }
        scroll = ScrollView(uiContext).apply {
            isFillViewport = true
            clipChildren = false
            clipToPadding = false
            // Keep the final station action buttons clear of the fixed arrow bar below.
            setPadding(0, dp(2), 0, dp(96))
            addView(root, ViewGroup.LayoutParams(-1, if (fullscreen) -1 else -2))
        }
        dialogContent.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        lateinit var scrollUpButton: TextView
        lateinit var scrollDownButton: TextView
        val scrollButtonsRow = LinearLayout(uiContext).apply {
            tag = "radio-arrow-panel"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(40)
            setPadding(dp(3), dp(2), dp(3), dp(2))
            background = GradientDrawable().apply {
                setColor(theme.arrowPanel)
                setStroke(dp(1), theme.arrowBorder)
                cornerRadius = dp(14).toFloat()
            }
        }
        fun arrowButton(symbol: String, description: String, direction: Int) = TextView(uiContext).apply {
            text = symbol
            contentDescription = description
            gravity = Gravity.CENTER
            textSize = 19f
            setTextColor(theme.textPrimary)
            isClickable = true
            isFocusable = true
            background = null
            setOnClickListener {
                if (direction < 0) {
                    scroll.smoothScrollTo(0, 0)
                } else {
                    scroll.smoothScrollTo(0, root.height)
                }
            }
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                if (direction < 0) marginEnd = dp(4) else marginStart = dp(4)
            }
        }
        scrollUpButton = arrowButton("↑", s(R.string.radio_scroll_up), -1)
        scrollDownButton = arrowButton("↓", s(R.string.radio_scroll_down), 1)
        scrollButtonsRow.addView(scrollUpButton)
        scrollButtonsRow.addView(scrollDownButton)
        dialogContent.addView(
            scrollButtonsRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(44)
            ).apply {
                gravity = Gravity.BOTTOM
                topMargin = dp(4)
                bottomMargin = dp(4)
            }
        )

        fun updateScrollButtons() {
            val needsControls = scroll.height > 0 &&
                (scroll.canScrollVertically(-1) || scroll.canScrollVertically(1))
            scrollButtonsRow.visibility = if (needsControls) View.VISIBLE else View.GONE
            scrollUpButton.visibility = if (scroll.canScrollVertically(-1)) View.VISIBLE else View.INVISIBLE
            scrollDownButton.visibility = if (scroll.canScrollVertically(1)) View.VISIBLE else View.INVISIBLE
        }
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> updateScrollButtons() }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            scroll.post { updateScrollButtons() }
        }
        stationsList.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            scroll.post { updateScrollButtons() }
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
            scroll.post { updateScrollButtons() }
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
                    trackSearchButton.isEnabled = true
                    showStatus(snapshot.state, snapshot.detail)
                }
            }
        }
        updateThemeButtonLabel()
        renderStations()
    }

    private fun buildTrackSearchQuery(): Pair<String, Boolean> {
        val snapshot = RadioPlaybackState.current()
        val trackQuery = snapshot.searchQuery.trim()
        if (trackQuery.isNotBlank()) return trackQuery to false

        val stationName = snapshot.stationName.trim()
            .ifBlank { store.all().getOrNull(selectedIndex)?.name.orEmpty().trim() }
        return stationName to true
    }

    private fun searchCurrentTrack() {
        val (query, usedStationFallback) = buildTrackSearchQuery()
        if (query.isBlank()) {
            Toast.makeText(uiContext, s(R.string.radio_track_search_nothing_to_search), Toast.LENGTH_LONG).show()
            return
        }
        if (usedStationFallback) {
            Toast.makeText(uiContext, s(R.string.radio_track_search_station_fallback, query), Toast.LENGTH_LONG).show()
        }
        openTrackSearch(query)
    }

    private fun openTrackSearch(query: String) {
        val searchUri = Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))
        val intent = Intent(Intent.ACTION_VIEW, searchUri).addCategory(Intent.CATEGORY_BROWSABLE)
        runCatching { activity.startActivity(intent) }
            .onFailure { copyTrackSearchQuery(query) }
    }

    private fun copyTrackSearchQuery(query: String) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(s(R.string.radio_track_search_clip_label), query))
        Toast.makeText(uiContext, s(R.string.radio_track_search_copied), Toast.LENGTH_LONG).show()
    }

    private fun showTrackSearchMenu() {
        val (query, usedStationFallback) = buildTrackSearchQuery()
        if (query.isBlank()) {
            Toast.makeText(uiContext, s(R.string.radio_track_search_nothing_to_search), Toast.LENGTH_LONG).show()
            return
        }
        val actions = arrayOf(
            s(R.string.radio_track_search_menu_browser),
            s(R.string.radio_track_search_menu_copy),
            s(R.string.radio_track_search_menu_edit)
        )
        AlertDialog.Builder(uiContext)
            .setTitle(s(R.string.radio_find_and_download))
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> {
                        if (usedStationFallback) {
                            Toast.makeText(uiContext, s(R.string.radio_track_search_station_fallback, query), Toast.LENGTH_LONG).show()
                        }
                        openTrackSearch(query)
                    }
                    1 -> copyTrackSearchQuery(query)
                    2 -> editTrackSearchQuery(query)
                }
            }
            .setNegativeButton(s(R.string.plugins_close), null)
            .showRadioThemed()
    }

    private fun editTrackSearchQuery(initialQuery: String) {
        val queryInput = EditText(uiContext).apply {
            setText(initialQuery)
            setSelection(text.length)
            setSingleLine(true)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        AlertDialog.Builder(uiContext)
            .setTitle(s(R.string.radio_track_search_edit_title))
            .setView(queryInput)
            .setNegativeButton(s(R.string.plugins_close), null)
            .setPositiveButton(s(R.string.radio_track_search_menu_browser)) { _, _ ->
                val editedQuery = queryInput.text.toString().trim()
                if (editedQuery.isNotBlank()) openTrackSearch(editedQuery)
            }
            .showRadioThemed()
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
        status.setTextColor(statusColor(state))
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
        val hasActiveImportHighlight = importedStationKeys.isNotEmpty() &&
            System.currentTimeMillis() - importHighlightTimestamp < IMPORT_HIGHLIGHT_DURATION_MS
        if (::allStationsFilterButton.isInitialized && ::favoritesFilterButton.isInitialized) {
            allStationsFilterButton.background = filterChipBackground(!favoritesOnly && !importFilterOnly)
            favoritesFilterButton.background = filterChipBackground(favoritesOnly)
            if (::importedFilterButton.isInitialized) {
                importedFilterButton.text = s(R.string.radio_imported_filter_count, if (hasActiveImportHighlight) importedStationKeys.size else 0)
                importedFilterButton.visibility = if (hasActiveImportHighlight) View.VISIBLE else View.GONE
                importedFilterButton.background = filterChipBackground(importFilterOnly)
                importedFilterButton.isEnabled = hasActiveImportHighlight
            }
        }
        selectedIndex = if (allStations.isEmpty()) 0 else selectedIndex.coerceIn(0, allStations.lastIndex)
        currentStation.text = allStations.getOrNull(selectedIndex)?.name?.let(::displayStationName)
            ?: s(R.string.radio_station_not_selected)

        val alphabetLocale = uiContext.resources.configuration.locales[0]
        val alphabetLetters = if (alphabetLocale.language.equals("ru", ignoreCase = true)) {
            ('А'..'Я').map { it.toString() }
        } else {
            ('A'..'Z').map { it.toString() }
        }
        val alphabet = listOf(s(R.string.radio_filter_all), "#") + alphabetLetters
        val sourceStations = when {
            importFilterOnly -> allStations.filter { stationImportKey(it) in importedStationKeys }
            favoritesOnly -> store.favorites()
            else -> allStations
        }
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
                    setTextColor(if (letterFilter == key) theme.textPrimary else theme.textSecondary)
                    background = GradientDrawable().apply {
                        setColor(if (letterFilter == key) theme.chipSelected else theme.chipSurface)
                        cornerRadius = dp(9).toFloat()
                    }
                    setDebouncedClickListener {
                        letterFilter = key
                        if (key == null) clearSearchAndShowAll() else renderStations()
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
                RadioStationCatalog.matchesSearchQuery(
                    station.name,
                    station.genre,
                    query,
                    listOf(station.streamUrl, station.metadataUrl.orEmpty(), station.metadataSource.name, station.id, station.searchMetadata)
                )
            val first = station.name.trim().firstOrNull()?.uppercaseChar()
            val letterMatch = when (val key = letterFilter) {
                null -> true
                "#" -> first == null || !first.isLetter()
                else -> first?.toString() == key
            }
            nameMatch && letterMatch
        }
        selectedStationKeys.retainAll(allStations.map(::stationSelectionKey).toSet())
        if (selectedStationKeys.isEmpty()) multiSelectMode = false
        updateSelectionBar()
        visibleStations.forEach { station ->
            val index = allStations.indexOfFirst { it.id == station.id && it.streamUrl == station.streamUrl }
            val imported = hasActiveImportHighlight && stationImportKey(station) in importedStationKeys
            val selectionKey = stationSelectionKey(station)
            val markedForRemoval = selectionKey in selectedStationKeys
            val row = LinearLayout(uiContext).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                isClickable = true
                isFocusable = true
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = when {
                    markedForRemoval -> selectedStationBackground()
                    imported -> importedStationBackground(index == selectedIndex)
                    else -> cardBackground(if (index == selectedIndex) 0xFF28566B.toInt() else 0xFF1A3B53.toInt())
                }
                setOnLongClickListener {
                    multiSelectMode = true
                    selectedStationKeys.add(selectionKey)
                    renderStations()
                    true
                }
                setDebouncedClickListener {
                    if (multiSelectMode) {
                        toggleStationSelection(station)
                    } else {
                        selectedIndex = index
                        store.setCurrentIndex(index)
                        play(station)
                        renderStations()
                    }
                }
            }
            val stationTitleRow = LinearLayout(uiContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            stationTitleRow.addView(TextView(uiContext).apply {
                text = displayStationName(station.name)
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(theme.textPrimary)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (imported) {
                stationTitleRow.addView(TextView(uiContext).apply {
                    text = s(R.string.radio_imported_badge)
                    textSize = 10f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(theme.badgeText)
                    gravity = Gravity.CENTER
                    setPadding(dp(7), dp(4), dp(7), dp(4))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(8).toFloat()
                        setColor(theme.importBadge)
                    }
                }, LinearLayout.LayoutParams(-2, dp(28)).apply { marginStart = dp(5) })
            }
            val favorite = store.isFavorite(station)
            stationTitleRow.addView(TextView(uiContext).apply {
                text = if (favorite) "★" else "☆"
                contentDescription = if (favorite) s(R.string.radio_remove_favorite) else s(R.string.radio_add_favorite)
                textSize = 23f
                gravity = Gravity.CENTER
                setTextColor(if (favorite) theme.favorite else theme.textSecondary)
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
                setTextColor(theme.textSecondary)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val checkResult = TextView(uiContext).apply {
                text = s(R.string.radio_stream_not_checked)
                textSize = 11f
                setTextColor(theme.textSecondary)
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
                                checkResult.setTextColor(theme.success)
                                showStatus(RadioPluginBridge.STATUS_STOPPED,
                                    s(R.string.radio_server_stream_ok, station.name))
                            } else {
                                checkResult.text = s(R.string.radio_check_failed, sanitizeRadioMessage(failure))
                                checkResult.setTextColor(theme.warning)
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
            stationActions.visibility = if (multiSelectMode) View.GONE else View.VISIBLE
            row.addView(stationActions, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            })
            stationsList.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        }
        if (visibleStations.isEmpty()) {
            stationsList.addView(TextView(uiContext).apply {
                text = when {
                    query.isNotBlank() -> s(R.string.radio_no_saved_matches)
                    favoritesOnly -> s(R.string.radio_no_favorites)
                    else -> s(R.string.radio_empty_open_search)
                }
                textSize = 13f
                setTextColor(theme.textSecondary)
                setPadding(0, dp(4), 0, dp(8))
            })
        }
    }

    private fun stationImportKey(station: RadioStation): String =
        station.streamUrl.trim().lowercase(Locale.ROOT)

    private fun stationSnapshot(): Map<String, RadioStation> =
        store.all().associateBy(::stationImportKey)

    private fun recordImportedStations(before: Map<String, RadioStation>) {
        val changedKeys = store.all().filter { station ->
            before[stationImportKey(station)] != station
        }.map(::stationImportKey).toSet()
        importExpiryTask?.let { mainHandler.removeCallbacks(it) }
        importedStationKeys = changedKeys
        importHighlightTimestamp = if (changedKeys.isEmpty()) 0L else System.currentTimeMillis()
        importFilterOnly = false
        importExpiryTask = null
        if (changedKeys.isNotEmpty()) {
            val expiryTask = Runnable {
                importedStationKeys = emptySet()
                importHighlightTimestamp = 0L
                importFilterOnly = false
                importExpiryTask = null
                if (!disposed && ::stationsList.isInitialized) renderStations()
            }
            importExpiryTask = expiryTask
            mainHandler.postDelayed(expiryTask, IMPORT_HIGHLIGHT_DURATION_MS)
        }
    }

    private fun importedStationBackground(selected: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(14).toFloat()
        setColor(if (selected) theme.stationSelected else theme.stationSurface)
        setStroke(dp(2), theme.accentBorder)
    }

    private fun filterChipBackground(selected: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(12).toFloat()
        setColor(if (selected) theme.chipSelected else theme.chipSurface)
        setStroke(dp(1), if (selected) theme.accentBorder else theme.border)
    }

    private fun confirmRemoveStation(station: RadioStation) {
        AlertDialog.Builder(uiContext)
            .setTitle(s(R.string.radio_delete_title))
            .setMessage(s(R.string.radio_delete_message, station.name))
            .setNegativeButton(s(R.string.plugins_cancel), null)
            .setPositiveButton(s(R.string.radio_delete)) { _, _ ->
                val removed = removeStations(listOf(station))
                showStatus(
                    RadioPluginBridge.STATUS_STOPPED,
                    if (removed > 0) s(R.string.radio_station_removed, station.name)
                    else s(R.string.radio_station_already_removed)
                )
            }
            .showRadioThemed()
    }

    private fun confirmBulkRemoveStations() {
        val targets = store.all().filter { stationSelectionKey(it) in selectedStationKeys }
        if (targets.isEmpty()) return
        AlertDialog.Builder(uiContext)
            .setTitle(s(R.string.radio_delete_selected_title))
            .setMessage(s(R.string.radio_delete_selected_message, targets.size))
            .setNegativeButton(s(R.string.plugins_cancel), null)
            .setPositiveButton(s(R.string.radio_delete)) { _, _ ->
                val removed = removeStations(targets)
                showStatus(RadioPluginBridge.STATUS_STOPPED, s(R.string.radio_delete_selected_done, removed))
            }
            .showRadioThemed()
    }

    private fun confirmClearStationList() {
        val targets = store.all()
        if (targets.isEmpty()) {
            showStatus(RadioPluginBridge.STATUS_STOPPED, s(R.string.radio_station_list_already_empty))
            return
        }
        AlertDialog.Builder(uiContext)
            .setTitle(s(R.string.radio_clear_list_title))
            .setMessage(s(R.string.radio_clear_list_message, targets.size))
            .setNegativeButton(s(R.string.plugins_cancel), null)
            .setPositiveButton(s(R.string.radio_clear_list_action)) { _, _ ->
                val removed = removeStations(targets)
                showStatus(RadioPluginBridge.STATUS_STOPPED, s(R.string.radio_clear_list_done, removed))
            }
            .showRadioThemed()
    }

    private fun removeStations(stations: List<RadioStation>): Int {
        val targetKeys = stations.map(::stationSelectionKey).toSet()
        val currentStations = store.all()
        val targets = currentStations.filter { stationSelectionKey(it) in targetKeys }
        if (targets.isEmpty()) {
            selectedStationKeys.clear()
            multiSelectMode = false
            renderStations()
            return 0
        }
        val previouslySelected = currentStations.getOrNull(selectedIndex)
        val snapshot = RadioPlaybackState.current()
        if (targets.any { it.name.equals(snapshot.stationName, ignoreCase = true) } &&
            snapshot.state != RadioPluginBridge.STATUS_STOPPED
        ) {
            runCatching { RadioPluginBridge.send(activity, RadioPluginBridge.ACTION_STOP) }
        }
        targets.forEach { station ->
            if (store.isFavorite(station)) store.toggleFavorite(station)
            store.remove(station)
        }
        val remaining = store.all()
        val preservedIndex = previouslySelected?.let { selected ->
            remaining.indexOfFirst { RadioStationStore.sameStation(it, selected) }
        } ?: -1
        selectedIndex = if (preservedIndex >= 0) preservedIndex
            else selectedIndex.coerceIn(0, (remaining.size - 1).coerceAtLeast(0))
        store.setCurrentIndex(selectedIndex)
        selectedStationKeys.clear()
        multiSelectMode = false
        importedStationKeys = importedStationKeys - targets.map(::stationImportKey).toSet()
        if (importedStationKeys.isEmpty()) {
            importExpiryTask?.let { mainHandler.removeCallbacks(it) }
            importExpiryTask = null
            importHighlightTimestamp = 0L
            importFilterOnly = false
        }
        renderStations()
        return targets.size
    }

    private fun toggleStationSelection(station: RadioStation) {
        val key = stationSelectionKey(station)
        if (!selectedStationKeys.add(key)) selectedStationKeys.remove(key)
        if (selectedStationKeys.isEmpty()) multiSelectMode = false
        renderStations()
    }

    private fun updateSelectionBar() {
        if (!::selectionBar.isInitialized) return
        val count = selectedStationKeys.size
        selectionBar.visibility = if (multiSelectMode) View.VISIBLE else View.GONE
        selectionCountLabel.text = s(R.string.radio_selected_count, count)
        val allCount = store.all().size
        selectionAllButton.text = if (allCount > 0 && count == allCount) s(R.string.radio_deselect_all) else s(R.string.radio_select_all)
        selectionDeleteButton.text = s(R.string.radio_delete_selected_count, count)
        selectionDeleteButton.isEnabled = count > 0
    }

    private fun stationSelectionKey(station: RadioStation): String =
        RadioStationStore.normalizeUrl(station.streamUrl)

    private fun selectedStationBackground() = GradientDrawable().apply {
        cornerRadius = dp(14).toFloat()
        setColor(theme.stationSelected)
        setStroke(dp(3), theme.favorite)
    }

    private fun toggleTheme() {
        lightTheme = !lightTheme
        activity.getSharedPreferences("ivan_radio_ui", Context.MODE_PRIVATE)
            .edit().putBoolean("light_theme", lightTheme).apply()
        applyThemeToDialog()
    }

    private fun updateThemeButtonLabel() {
        if (::themeToggleButton.isInitialized) {
            themeToggleButton.text = if (lightTheme) s(R.string.radio_theme_dark) else s(R.string.radio_theme_light)
            themeToggleButton.contentDescription =
                if (lightTheme) s(R.string.radio_theme_switch_dark) else s(R.string.radio_theme_switch_light)
        }
    }

    private fun applyThemeToDialog() {
        if (!::dialogRoot.isInitialized) return
        val old = if (lightTheme) RadioThemeColors.DARK else RadioThemeColors.LIGHT
        val next = theme
        dialogRoot.background = windowBackground(dialogFullscreen)
        fun retint(view: View) {
            when (view) {
                is Button -> {
                    if (view.tag == "radio-primary-button" || view.tag == "radio-button") {
                        styleButton(view, primary = view.tag == "radio-primary-button")
                    } else {
                        val current = view.currentTextColor
                        view.setTextColor(when (current) {
                            old.textPrimary -> next.textPrimary
                            old.textSecondary -> next.textSecondary
                            else -> current
                        })
                    }
                }
                is EditText -> {
                    view.setTextColor(next.textPrimary)
                    view.setHintTextColor(next.textHint)
                    view.backgroundTintList = ColorStateList.valueOf(next.accent)
                }
                is TextView -> {
                    val current = view.currentTextColor
                    view.setTextColor(when (current) {
                        old.textPrimary -> next.textPrimary
                        old.textSecondary -> next.textSecondary
                        old.sectionAccent -> next.sectionAccent
                        old.success -> next.success
                        old.warning -> next.warning
                        old.favorite -> next.favorite
                        old.badgeText -> next.badgeText
                        else -> current
                    })
                    if (view.tag == "radio-status") view.setTextColor(statusColor(currentState))
                }
            }
            if (view is SeekBar) {
                view.progressTintList = ColorStateList.valueOf(next.accent)
                view.thumbTintList = ColorStateList.valueOf(next.controlThumb)
            }
            if (view.tag == "radio-arrow-panel") view.background = arrowPanelBackground()
            if (view is ViewGroup) for (i in 0 until view.childCount) retint(view.getChildAt(i))
        }
        retint(dialogRoot)
        if (::currentStation.isInitialized) currentStation.background = cardBackground(theme.surfaceElevated)
        if (::selectionBar.isInitialized) selectionBar.background = selectionPanelBackground()
        updateThemeButtonLabel()
        renderStations()
    }

    private fun statusColor(state: String): Int = when (state) {
        RadioPluginBridge.STATUS_PLAYING -> theme.success
        RadioPluginBridge.STATUS_ERROR -> theme.warning
        RadioPluginBridge.STATUS_PAUSED, RadioPluginBridge.STATUS_STOPPED -> theme.textSecondary
        else -> theme.sectionAccent
    }

    private fun windowBackground(fullscreen: Boolean) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(theme.windowStart, theme.windowMiddle, theme.windowEnd)
    ).apply { cornerRadius = if (fullscreen) 0f else dp(18).toFloat() }

    private fun selectionPanelBackground() = GradientDrawable().apply {
        setColor(theme.selectionPanel)
        setStroke(dp(1), theme.accentBorder)
        cornerRadius = dp(13).toFloat()
    }

    private fun arrowPanelBackground() = GradientDrawable().apply {
        setColor(theme.arrowPanel)
        setStroke(dp(1), theme.arrowBorder)
        cornerRadius = dp(14).toFloat()
    }

    private fun AlertDialog.Builder.showRadioThemed(): AlertDialog {
        val alert = create()
        alert.show()
        alert.window?.setBackgroundDrawable(GradientDrawable().apply {
            setColor(theme.dialogSurface)
            setStroke(dp(1), theme.dialogBorder)
            cornerRadius = dp(16).toFloat()
        })
        uiContext.resources.getIdentifier("alertTitle", "id", "android").takeIf { it != 0 }?.let { titleId ->
            alert.findViewById<TextView>(titleId)?.setTextColor(theme.textPrimary)
        }
        alert.findViewById<TextView>(android.R.id.message)?.setTextColor(theme.textSecondary)
        alert.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(theme.accent)
        alert.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(theme.textSecondary)
        alert.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(theme.textSecondary)
        return alert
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

    private fun clearSearchAndShowAll() {
        importFilterOnly = false
        filterQuery = ""
        searchRequestId++
        if (::searchInput.isInitialized) searchInput.text?.clear()
        if (::searchButton.isInitialized) searchButton.isEnabled = true
        renderStations()
        showStatus(RadioPluginBridge.STATUS_STOPPED, s(R.string.radio_showing_saved_stations))
    }

    private fun searchCatalog(query: String) {
        importFilterOnly = false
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
            showStatus(RadioPluginBridge.STATUS_STOPPED, s(R.string.radio_showing_saved_stations))
            return
        }
        filterQuery = normalized
        renderStations()
        val localMatches = store.all().count { station ->
            RadioStationCatalog.matchesSearchQuery(
                station.name,
                station.genre,
                normalized,
                listOf(station.streamUrl, station.metadataUrl.orEmpty(), station.metadataSource.name, station.id, station.searchMetadata)
            )
        }
        if (localMatches > 0) {
            searchButton.isEnabled = true
            showStatus(RadioPluginBridge.STATUS_STOPPED, s(R.string.radio_local_matches, localMatches))
            return
        }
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
                        found.forEach { station -> runCatching { store.add(station.name, station.streamUrl, station.genre) } }
                        selectedIndex = store.currentIndex().coerceIn(0, (store.all().size - 1).coerceAtLeast(0))
                        filterQuery = normalized
                        renderStations()
                        val shown = store.all().count { station ->
                            RadioStationCatalog.matchesSearchQuery(
                station.name,
                station.genre,
                normalized,
                listOf(station.streamUrl, station.metadataUrl.orEmpty(), station.metadataSource.name, station.id, station.searchMetadata)
            )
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
            hint = s(R.string.radio_url_example_hint)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            setHintTextColor(theme.textHint)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(theme.inputSurface)
                setStroke(dp(1), theme.accentBorder)
                cornerRadius = dp(8).toFloat()
            }
            setTextColor(theme.textPrimary)
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                textCursorDrawable = GradientDrawable().apply {
                    setColor(theme.textPrimary)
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
                setTextColor(theme.textSecondary)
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
        val stationsBeforeImport = stationSnapshot()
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
                    recordImportedStations(stationsBeforeImport)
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
            setTextColor(theme.textPrimary)
            setHintTextColor(theme.textHint)
            backgroundTintList = ColorStateList.valueOf(theme.accent)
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
        button.setTextColor(theme.buttonText)
        button.tag = if (primary) "radio-primary-button" else "radio-button"
        button.backgroundTintList = null
        button.background = GradientDrawable().apply {
            setColor(if (primary) theme.primaryButton else theme.buttonSurface)
            cornerRadius = dp(12).toFloat()
        }
    }

    private fun cardBackground(color: Int) = GradientDrawable().apply {
        setColor(when (color) {
            0xFF204A62.toInt() -> theme.surfaceElevated
            0xFF28566B.toInt() -> theme.stationSelected
            0xFF1A3B53.toInt() -> theme.stationSurface
            else -> color
        })
        cornerRadius = dp(14).toFloat()
        setStroke(dp(1), theme.cardBorder)
    }

    private fun displayStationName(value: String): String =
        value.trim()
            .replace(Regex("""^(?:[.:…·]+\s*)+"""), "")
            .replace(Regex("""(?:\s*[.:…·]+)+$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun sanitizeRadioMessage(value: String): String =
        value.replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
            .replace(Regex("""https?://\S+"""), s(R.string.radio_stream_link))
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(320)

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}



private data class RadioThemeColors(
    val windowStart: Int, val windowMiddle: Int, val windowEnd: Int,
    val surface: Int, val surfaceElevated: Int, val stationSurface: Int, val stationSelected: Int,
    val buttonSurface: Int, val primaryButton: Int, val buttonText: Int,
    val textPrimary: Int, val textSecondary: Int, val textHint: Int, val sectionAccent: Int,
    val accent: Int, val accentBorder: Int, val border: Int, val cardBorder: Int,
    val chipSurface: Int, val chipSelected: Int, val importBadge: Int, val badgeText: Int,
    val favorite: Int, val success: Int, val warning: Int, val selectionPanel: Int,
    val arrowPanel: Int, val arrowBorder: Int, val inputSurface: Int, val controlThumb: Int,
    val dialogSurface: Int, val dialogBorder: Int
) {
    companion object {
        val DARK = RadioThemeColors(
            0xFF10263F.toInt(), 0xFF173B55.toInt(), 0xFF102B43.toInt(),
            0xFF1A3B53.toInt(), 0xFF204A62.toInt(), 0xFF1A3B53.toInt(), 0xFF28566B.toInt(),
            0xFF31566D.toInt(), 0xFF168B83.toInt(), 0xFFFFFFFF.toInt(),
            0xFFFFFFFF.toInt(), 0xFFB8D7E3.toInt(), 0xFFB8D7E3.toInt(), 0xFF8FD9D0.toInt(),
            0xFF48C9B0.toInt(), 0xFF8FE3D0.toInt(), 0x665F9BB0, 0x335F9BB0,
            0xFF31566D.toInt(), 0xFF168B83.toInt(), 0xFF8FE3D0.toInt(), 0xFF082F35.toInt(),
            0xFFFFD166.toInt(), 0xFF8FE3C0.toInt(), 0xFFFFC078.toInt(), 0xEE173B55.toInt(),
            0xCC173B55.toInt(), 0x997FC9C0.toInt(), 0xFF204A62.toInt(), 0xFFB8F2E6.toInt(),
            0xFF173B55.toInt(), 0xFF5F9BB0.toInt()
        )
        val LIGHT = RadioThemeColors(
            0xFFF4F8FA.toInt(), 0xFFEAF2F5.toInt(), 0xFFF7FAFC.toInt(),
            0xFFFFFFFF.toInt(), 0xFFE8F2F5.toInt(), 0xFFFFFFFF.toInt(), 0xFFDCEFEA.toInt(),
            0xFFE4EDF2.toInt(), 0xFF168B83.toInt(), 0xFF173746.toInt(),
            0xFF183343.toInt(), 0xFF526B78.toInt(), 0xFF718894.toInt(), 0xFF16796F.toInt(),
            0xFF168B83.toInt(), 0xFF168B83.toInt(), 0xFFC2D4DC.toInt(), 0xFFD5E1E6.toInt(),
            0xFFE7EFF3.toInt(), 0xFF168B83.toInt(), 0xFFCDEFE7.toInt(), 0xFF14544D.toInt(),
            0xFFD99B18.toInt(), 0xFF21866E.toInt(), 0xFFB66A19.toInt(), 0xFFE1F0EF.toInt(),
            0xFFF3F8FA.toInt(), 0xFF9ABCBF.toInt(), 0xFFFFFFFF.toInt(), 0xFF168B83.toInt(),
            0xFFFFFFFF.toInt(), 0xFFC2D4DC.toInt()
        )
    }
}

private const val IMPORT_HIGHLIGHT_DURATION_MS = 90_000L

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
