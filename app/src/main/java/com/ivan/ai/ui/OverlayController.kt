package com.ivan.ai.ui

import android.content.Context
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.ClipboardManager
import android.net.Uri
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.TextView
import android.widget.SeekBar
import android.widget.LinearLayout
import android.widget.ImageView
import android.provider.OpenableColumns
import java.io.IOException
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.ivan.ai.AppLanguage
import com.ivan.ai.R
import com.ivan.ai.model.AvatarState
import com.ivan.ai.model.ChatMessage
import com.ivan.ai.model.ChatMessageType
import com.ivan.ai.llm.GemmaModelStore
import com.ivan.ai.llm.LocalMemoryStore
import com.ivan.ai.llm.OnlineContextProvider
import com.ivan.ai.llm.GemmaProvider
import com.ivan.ai.llm.AssistantPhase
import com.ivan.ai.llm.AssistantSiteActivity
import com.ivan.ai.llm.AssistantGigaChatActivity
import com.ivan.ai.llm.AssistantActivityEvent
import com.ivan.ai.llm.AssistantResourceActivity
import com.ivan.ai.llm.AssistantResourceStage
import com.ivan.ai.plugins.catalog.ChatPluginRouter
import com.ivan.ai.plugins.catalog.InstalledPluginStore
import com.ivan.ai.plugins.catalog.PluginPackage
import com.ivan.ai.plugins.notes.NotesPackage
import com.ivan.ai.plugins.radio.RadioPlugin
import com.ivan.ai.plugins.notes.NotesStore
import com.ivan.ai.plugins.radio.RadioPluginBridge
import com.ivan.ai.plugins.toys.ToyGameId
import com.ivan.ai.plugins.toys.ToyGameRuntime
import com.ivan.ai.plugins.toys.ToysPlugin
import com.ivan.ai.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.hypot
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

class OverlayController(private val context: Context) {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val memoryPreparationExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Ivan-Memory-IO").apply {
            priority = Thread.NORM_PRIORITY
            isDaemon = true
        }
    }
    private val requestPreparationEpoch = AtomicLong(0L)
    private var microphoneButton: Button? = null
    private var stopButton: Button? = null
    private var isGeneratingReply = false
    private var isSpeechPlaying = false
    private var assistantPhase = AssistantPhase.IDLE
    private val assistantActivityEvents = mutableListOf<AssistantActivityEvent>()
    private val stagedResourceActivities = mutableListOf<AssistantResourceActivity>()
    private var assistantActivityPanel: AssistantActivityPanel? = null
    private var microphoneButtonDefaultBackground: android.graphics.drawable.Drawable? = null
    private var microphoneUiState = VoiceUiState.IDLE
    private val voiceController = VoiceController(
        context = context,
        onRecognized = { recognizedText -> handleRecognizedVoiceText(recognizedText) },
        onVoiceStateChanged = { state ->
            microphoneUiState = state
            updateMicrophoneButtonVisual()
            when (state) {
                VoiceUiState.STARTING -> updateAvatarState(AvatarState.THINKING)
                VoiceUiState.LISTENING -> updateAvatarState(AvatarState.LISTENING)
                VoiceUiState.STOPPING, VoiceUiState.IDLE -> {
                    if (avatarState == AvatarState.LISTENING || avatarState == AvatarState.THINKING) {
                        updateAvatarState(AvatarState.IDLE)
                    }
                }
            }
        },
        onDiagnosticChanged = { _ -> },
        onSpeechStateChanged = { speaking ->
            isSpeechPlaying = speaking
            if (speaking) {
                updateAssistantPhase(AssistantPhase.SPEAKING)
                stateResetRunnable?.let(handler::removeCallbacks)
                stateResetRunnable = null
                stateResetAt = 0L
                preferences.edit().remove(KEY_STATE_RESET_AT).apply()
                updateAvatarState(AvatarState.SPEAKING)
            } else if (avatarState == AvatarState.SPEAKING) {
                updateAvatarState(AvatarState.IDLE)
                updateAssistantPhase(if (isGeneratingReply) AssistantPhase.THINKING else AssistantPhase.IDLE)
            }
            updateStopButtonVisibility()
        }
    )

    private var handleView: View? = null
    private var handleParams: WindowManager.LayoutParams? = null
    private var panelView: View? = null
    private var panelAttached = false
    private var handleAttached = false
    private var handleHiddenForFullscreen = false
    private var shouldRestoreHandleAfterFullscreen = false
    private var shouldRestorePanelAfterFullscreen = false
    private var fullscreenHandleOriginalFlags: Int? = null
    private var fullscreenHandleOriginalAlpha = 1f
    private var fullscreenHandleOriginalVisibility = View.VISIBLE
    private var fullscreenPanelOriginalFlags: Int? = null
    private var fullscreenPanelOriginalAlpha = 1f
    private var fullscreenPanelOriginalVisibility = View.VISIBLE
    private var handleIsOnLeft = preferences.getBoolean(KEY_HANDLE_LEFT, false)
    private var handleY = preferences.getInt(KEY_HANDLE_Y, 0)
    private val chatMessages = loadChatMessages()
    private val notesStore = NotesStore(context.applicationContext)
    private var avatarState = loadAvatarState()
    private var soundEnabled = true
    private var internetMode = preferences.getBoolean(KEY_ONLINE_SEARCH_ENABLED, false)
    private var pitchValue = TtsPitch.normalize(preferences.getFloat(KEY_TTS_PITCH, TtsPitch.DEFAULT))
    private var speechRateValue = TtsSpeechRate.normalize(preferences.getFloat(KEY_TTS_RATE, TtsSpeechRate.DEFAULT))
    private var selectedTtsVoiceId = preferences.getString(KEY_TTS_VOICE_ID, null)
    private var pendingReplyAt = preferences.getLong(KEY_PENDING_REPLY_AT, 0L)
    private var stateResetAt = preferences.getLong(KEY_STATE_RESET_AT, 0L)
    private var stateResetRunnable: Runnable? = null
    private var speakingLayoutExpanded = false
    private val chatDraft = ChatDraft()

    private var downRawX = 0f
    private var downRawY = 0f
    private var downWindowX = 0
    private var downWindowY = 0
    private var isDragging = false

    init {
        voiceController.setPitch(pitchValue)
        voiceController.setSpeechRate(speechRateValue)
        voiceController.setRussianVoice(selectedTtsVoiceId)
        restorePendingUiState()
    }

    private fun refreshTtsVoiceOptions(spinner: Spinner) {
        val voices = voiceController.availableRussianVoices()
        val labels = listOf(localizedContext().getString(R.string.tts_voice_system_default)) +
            voices.map { it.displayName }
        spinner.adapter = ArrayAdapter(localizedContext(), android.R.layout.simple_spinner_item, labels).also {
            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        val selectedIndex = voices.indexOfFirst { it.id == selectedTtsVoiceId }
        spinner.setSelection(if (selectedIndex >= 0) selectedIndex + 1 else 0)
    }

    private fun localizedContext(): Context = AppLanguage.wrap(context)

    fun onLanguageChanged() {
        refreshLanguage()
        // The fullscreen radio dialog belongs to MainActivity and is discarded by recreate().
        // Do not leave the overlay surfaces hidden if its dismiss callback races recreation.
        if (handleHiddenForFullscreen) restoreHandleAfterFullscreen()
    }

    fun refreshLanguage() {
        val localized = localizedContext()
        handleView?.findViewById<TextView>(R.id.handleChatLabel)?.text =
            localized.getString(R.string.handle_chat_label)

        val root = panelView ?: return
        root.findViewById<TextView>(R.id.panelTitle)?.text = localized.getString(R.string.panel_title)
        root.findViewById<TextView>(R.id.pitchLabel)?.text = localized.getString(R.string.pitch_label)
        root.findViewById<TextView>(R.id.speechRateLabel)?.text = localized.getString(R.string.speech_rate_label)
        root.findViewById<TextView>(R.id.ttsVoiceLabel)?.text = localized.getString(R.string.tts_voice_label)
        root.findViewById<TextView>(R.id.chatAccuracyWarning)?.text = localized.getString(R.string.chat_accuracy_warning)
        root.findViewById<EditText>(R.id.chatInput)?.hint = localized.getString(R.string.chat_hint)
        root.findViewById<Button>(R.id.soundButton)?.text = soundButtonLabel()
        root.findViewById<Button>(R.id.settingsButton)?.text = localized.getString(R.string.settings_short)
        root.findViewById<Button>(R.id.collapseButton)?.text = localized.getString(R.string.collapse_panel)
        root.findViewById<Button>(R.id.activationFileButton)?.text = localized.getString(R.string.activation_choose_file)
        root.findViewById<TextView>(R.id.activationStatus)?.text = activationStatusText()
        root.findViewById<Button>(R.id.pitchResetButton)?.text = localized.getString(R.string.pitch_reset)
        root.findViewById<Button>(R.id.pitchPreviewButton)?.text = localized.getString(R.string.pitch_preview)
        root.findViewById<Button>(R.id.stopOverlayButton)?.text = localized.getString(R.string.stop_overlay_completely)
        root.findViewById<Button>(R.id.microphoneButton)?.text = localized.getString(R.string.microphone)
        root.findViewById<Button>(R.id.sendButton)?.text = localized.getString(R.string.send)
        root.findViewById<Button>(R.id.addAttachmentButton)?.contentDescription = localized.getString(R.string.add_attachment_description)
        root.findViewById<Button>(R.id.stopButton)?.text = localized.getString(R.string.chat_stop_response)
        root.findViewById<CharacterAvatarView>(R.id.headerAvatar)?.contentDescription = localized.getString(R.string.avatar_description)
        root.findViewById<CharacterAvatarView>(R.id.speakingAvatar)?.contentDescription = localized.getString(R.string.avatar_description)
        root.findViewById<TextView>(R.id.avatarStateLabel)?.text = when (avatarState) {
            AvatarState.IDLE -> localized.getString(R.string.avatar_state_idle)
            AvatarState.LISTENING -> localized.getString(R.string.avatar_state_listening)
            AvatarState.THINKING -> localized.getString(R.string.avatar_state_thinking)
            AvatarState.SPEAKING -> localized.getString(R.string.avatar_state_speaking)
        }
        root.findViewById<Button>(R.id.modeButton)?.let(::updateInternetButtonVisual)
        updateMicrophoneButtonVisual()
        (root.findViewById<RecyclerView>(R.id.chatRecyclerView)?.adapter as? ChatAdapter)?.refreshLanguage()
        assistantActivityPanel?.refreshLanguage()
    }

    fun hideHandleForFullscreen() {
        if (!handleHiddenForFullscreen) {
            handleHiddenForFullscreen = true
            // Keep the chat panel attached so its RecyclerView and active game state
            // survive the fullscreen radio window. Hide both overlay surfaces without
            // changing their z-order or detaching their views.
            if (!handleAttached && !panelAttached) showHandle()
            shouldRestoreHandleAfterFullscreen = handleAttached
            shouldRestorePanelAfterFullscreen = panelAttached
            handleView?.takeIf { handleAttached }?.let { view ->
                (view.layoutParams as? WindowManager.LayoutParams)?.let { params ->
                    fullscreenHandleOriginalFlags = params.flags
                    fullscreenHandleOriginalAlpha = params.alpha
                    fullscreenHandleOriginalVisibility = view.visibility
                    params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    params.alpha = 0f
                    view.visibility = View.INVISIBLE
                    runCatching { windowManager.updateViewLayout(view, params) }
                        .onFailure { Log.w("IvanAI.Overlay", "HANDLE_FULLSCREEN_HIDE_FAILED", it) }
                }
            }
            panelView?.takeIf { panelAttached }?.let { view ->
                (view.layoutParams as? WindowManager.LayoutParams)?.let { params ->
                    fullscreenPanelOriginalFlags = params.flags
                    fullscreenPanelOriginalAlpha = params.alpha
                    fullscreenPanelOriginalVisibility = view.visibility
                    params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    params.alpha = 0f
                    view.visibility = View.INVISIBLE
                    runCatching { windowManager.updateViewLayout(view, params) }
                        .onFailure { Log.w("IvanAI.Overlay", "PANEL_FULLSCREEN_HIDE_FAILED", it) }
                }
            }
        }
    }

    fun restoreHandleAfterFullscreen() {
        if (!handleHiddenForFullscreen) {
            showHandle()
            return
        }
        if (shouldRestoreHandleAfterFullscreen) {
            handleView?.takeIf { handleAttached }?.let { view ->
                (view.layoutParams as? WindowManager.LayoutParams)?.let { params ->
                    params.flags = fullscreenHandleOriginalFlags ?: (params.flags and
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv() and
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv())
                    params.alpha = fullscreenHandleOriginalAlpha
                    view.visibility = fullscreenHandleOriginalVisibility
                    runCatching { windowManager.updateViewLayout(view, params) }
                        .onFailure { Log.w("IvanAI.Overlay", "HANDLE_FULLSCREEN_RESTORE_FAILED", it) }
                }
            }
        }
        if (shouldRestorePanelAfterFullscreen) {
            panelView?.takeIf { panelAttached }?.let { view ->
                (view.layoutParams as? WindowManager.LayoutParams)?.let { params ->
                    params.flags = fullscreenPanelOriginalFlags ?: (params.flags and
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv() and
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv())
                    params.alpha = fullscreenPanelOriginalAlpha
                    view.visibility = fullscreenPanelOriginalVisibility
                    runCatching { windowManager.updateViewLayout(view, params) }
                        .onFailure { Log.w("IvanAI.Overlay", "PANEL_FULLSCREEN_RESTORE_FAILED", it) }
                }
            }
        }
        handleHiddenForFullscreen = false
        shouldRestoreHandleAfterFullscreen = false
        shouldRestorePanelAfterFullscreen = false
        fullscreenHandleOriginalFlags = null
        fullscreenPanelOriginalFlags = null
        fullscreenHandleOriginalAlpha = 1f
        fullscreenPanelOriginalAlpha = 1f
        fullscreenHandleOriginalVisibility = View.VISIBLE
        fullscreenPanelOriginalVisibility = View.VISIBLE
    }

    fun showHandle() {
        if (handleAttached) return

        val view = LayoutInflater.from(localizedContext()).inflate(R.layout.view_overlay_handle, null)
        view.setOnClickListener { togglePanel() }

        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels
        val handleWidth = dp(HANDLE_WIDTH_DP)
        val handleHeight = dp(HANDLE_HEIGHT_DP)
        val maxY = (screenHeight - handleHeight).coerceAtLeast(0)
        handleY = handleY.coerceIn(0, maxY)

        val params = WindowManager.LayoutParams(
            handleWidth,
            handleHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = if (handleIsOnLeft) 0 else (screenWidth - handleWidth).coerceAtLeast(0)
            y = handleY
        }

        view.setOnTouchListener { touchedView, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    downWindowX = params.x
                    downWindowY = params.y
                    isDragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val deltaX = event.rawX - downRawX
                    val deltaY = event.rawY - downRawY
                    if (!isDragging && hypot(deltaX.toDouble(), deltaY.toDouble()) >= dp(DRAG_THRESHOLD_DP)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        val currentScreenWidth = context.resources.displayMetrics.widthPixels
                        val currentScreenHeight = context.resources.displayMetrics.heightPixels
                        params.x = (downWindowX + deltaX.toInt())
                            .coerceIn(0, (currentScreenWidth - handleWidth).coerceAtLeast(0))
                        params.y = (downWindowY + deltaY.toInt())
                            .coerceIn(0, (currentScreenHeight - handleHeight).coerceAtLeast(0))
                        windowManager.updateViewLayout(touchedView, params)
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDragging) {
                        snapHandleToNearestEdge(view, params)
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        touchedView.performClick()
                    }
                    isDragging = false
                    true
                }

                else -> true
            }
        }

        windowManager.addView(view, params)
        handleView = view
        handleParams = params
        handleAttached = true
        updateAvatarState(avatarState)
    }

    private fun snapHandleToNearestEdge(view: View, params: WindowManager.LayoutParams) {
        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels
        val handleWidth = params.width
        val handleHeight = params.height
        val centerX = params.x + handleWidth / 2

        handleIsOnLeft = centerX < screenWidth / 2
        params.x = if (handleIsOnLeft) 0 else (screenWidth - handleWidth).coerceAtLeast(0)
        params.y = params.y.coerceIn(0, (screenHeight - handleHeight).coerceAtLeast(0))
        handleY = params.y
        windowManager.updateViewLayout(view, params)
        preferences.edit()
            .putBoolean(KEY_HANDLE_LEFT, handleIsOnLeft)
            .putInt(KEY_HANDLE_Y, handleY)
            .apply()
    }

    private fun togglePanel() {
        if (panelAttached) {
            hidePanel()
        } else {
            showPanel()
        }
    }

    private fun showPanel() {
        if (panelAttached) return

        val view = LayoutInflater.from(localizedContext()).inflate(R.layout.view_overlay_panel, null)
        assistantActivityPanel = AssistantActivityPanel(view, ::openLink).also {
            it.update(assistantPhase, assistantActivityEvents.toList())
        }
        val recyclerView = view.findViewById<RecyclerView>(R.id.chatRecyclerView)
        view.findViewById<Button>(R.id.chatScrollUpButton).setOnClickListener {
            recyclerView.smoothScrollBy(0, -(recyclerView.height * 0.8f).toInt().coerceAtLeast(dp(240)))
        }
        view.findViewById<Button>(R.id.chatScrollDownButton).setOnClickListener {
            recyclerView.smoothScrollBy(0, (recyclerView.height * 0.8f).toInt().coerceAtLeast(dp(240)))
        }
        val input = view.findViewById<EditText>(R.id.chatInput)
        input.setText(chatDraft.currentText())
        val sendButton = view.findViewById<Button>(R.id.sendButton)
        val collapseButton = view.findViewById<Button>(R.id.collapseButton)
        val microphoneButton = view.findViewById<Button>(R.id.microphoneButton)
        this.microphoneButton = microphoneButton
        microphoneButtonDefaultBackground = microphoneButton.background.constantState
            ?.newDrawable(context.resources)?.mutate() ?: microphoneButton.background
        updateMicrophoneButtonVisual()
        val soundButton = view.findViewById<Button>(R.id.soundButton)
        val stopButton = view.findViewById<Button>(R.id.stopButton)
        this.stopButton = stopButton
        stopButton.setOnClickListener { stopCurrentResponse() }
        val modeButton = view.findViewById<Button>(R.id.modeButton)
        val settingsButton = view.findViewById<Button>(R.id.settingsButton)
        val settingsPanel = view.findViewById<View>(R.id.settingsPanel)
        val addAttachmentButton = view.findViewById<Button>(R.id.addAttachmentButton)
        val pasteClipboardButton = view.findViewById<Button>(R.id.pasteClipboardButton)
        val activationFileButton = view.findViewById<Button>(R.id.activationFileButton)
        val activationStatus = view.findViewById<TextView>(R.id.activationStatus)
        val pitchSeekBar = view.findViewById<SeekBar>(R.id.pitchSeekBar)
        val pitchValueLabel = view.findViewById<TextView>(R.id.pitchValueLabel)
        val pitchResetButton = view.findViewById<Button>(R.id.pitchResetButton)
        val pitchPreviewButton = view.findViewById<Button>(R.id.pitchPreviewButton)
        val speechRateSeekBar = view.findViewById<SeekBar>(R.id.speechRateSeekBar)
        val speechRateValueLabel = view.findViewById<TextView>(R.id.speechRateValueLabel)
        val ttsVoiceSpinner = view.findViewById<Spinner>(R.id.ttsVoiceSpinner)
        val stopOverlayButton = view.findViewById<Button>(R.id.stopOverlayButton)
        val adapter = ChatAdapter(
            chatMessages,
            ::openLink,
            { text -> replaceInputDraft(input, text) },
            ::replayAssistantSpeech,
            onRadioAction = { action -> runCatching { RadioPluginBridge.send(context, action) } },
            onOpenRadioWindow = ::openRadioWindow,
            onOpenNotes = ::openNotesWindow,
            onNotesCardRemoved = ::persistChatMessages,
            onFullscreenVisibilityChanged = { fullscreen ->
                if (fullscreen) hideHandleForFullscreen() else restoreHandleAfterFullscreen()
            }
        )
        adapter.setOnImageClickListener { imageUri -> ImageViewerDialog(context).show(imageUri) }

        recyclerView.layoutManager = LinearLayoutManager(context)
        recyclerView.adapter = adapter
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                chatDraft.replaceText(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })

        soundButton.text = soundButtonLabel()
        updateInternetButtonVisual(modeButton)
        activationStatus.text = activationStatusText()
        settingsButton.setOnClickListener {
            settingsPanel.visibility = if (settingsPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            if (settingsPanel.visibility == View.VISIBLE) refreshTtsVoiceOptions(ttsVoiceSpinner)
        }
        addAttachmentButton.setOnClickListener { showAttachmentChooser() }
        pasteClipboardButton.setOnClickListener { pasteClipboardIntoInput(input) }
        activationFileButton.setOnClickListener { launchFilePicker(isActivation = true) }
        pitchSeekBar.max = TtsPitch.MAX_PROGRESS - TtsPitch.MIN_PROGRESS
        pitchSeekBar.progress = ((pitchValue * 100f).toInt() - TtsPitch.MIN_PROGRESS).coerceIn(0, pitchSeekBar.max)
        pitchValueLabel.text = pitchLabel(pitchValue)
        pitchSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                pitchValue = TtsPitch.normalize((TtsPitch.MIN_PROGRESS + progress) / 100f)
                voiceController.setPitch(pitchValue)
                preferences.edit().putFloat(KEY_TTS_PITCH, pitchValue).apply()
                pitchValueLabel.text = pitchLabel(pitchValue)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        pitchResetButton.setOnClickListener { pitchSeekBar.progress = TtsPitch.DEFAULT.times(100f).toInt() - TtsPitch.MIN_PROGRESS }
        speechRateSeekBar.max = TtsSpeechRate.MAX_PROGRESS - TtsSpeechRate.MIN_PROGRESS
        speechRateSeekBar.progress = ((speechRateValue * 100f).toInt() - TtsSpeechRate.MIN_PROGRESS).coerceIn(0, speechRateSeekBar.max)
        speechRateValueLabel.text = String.format(java.util.Locale.US, "%.2fx", speechRateValue)
        speechRateSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                speechRateValue = TtsSpeechRate.normalize((TtsSpeechRate.MIN_PROGRESS + progress) / 100f)
                voiceController.setSpeechRate(speechRateValue)
                preferences.edit().putFloat(KEY_TTS_RATE, speechRateValue).apply()
                speechRateValueLabel.text = String.format(java.util.Locale.US, "%.2fx", speechRateValue)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        refreshTtsVoiceOptions(ttsVoiceSpinner)
        ttsVoiceSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, item: View?, position: Int, id: Long) {
                val selected = voiceController.availableRussianVoices().getOrNull(position - 1)
                selectedTtsVoiceId = selected?.id
                preferences.edit().apply {
                    if (selected == null) remove(KEY_TTS_VOICE_ID) else putString(KEY_TTS_VOICE_ID, selected.id)
                }.apply()
                voiceController.setRussianVoice(selected?.id)
            }
        }
        pitchPreviewButton.setOnClickListener { voiceController.speak(localizedContext().getString(R.string.pitch_preview_text)) }
        stopOverlayButton.setOnClickListener {
            stopCurrentResponse()
            context.stopService(Intent(context, com.ivan.ai.service.OverlayForegroundService::class.java))
        }
        soundButton.setOnClickListener {
            soundEnabled = !soundEnabled
            soundButton.text = soundButtonLabel()
            voiceController.setSpeechEnabled(soundEnabled)
        }
        modeButton.setOnClickListener {
            internetMode = !internetMode
            preferences.edit().putBoolean(KEY_ONLINE_SEARCH_ENABLED, internetMode).apply()
            updateInternetButtonVisual(modeButton)
            if (!internetMode) OnlineContextProvider.cancelActiveRequest()
            else Toast.makeText(localizedContext(), R.string.activation_test_mode_notice, Toast.LENGTH_LONG).show()
        }
        microphoneButton.setOnClickListener {
            voiceController.toggleListening()
        }

        sendButton.setOnClickListener {
            sendMessage(input)
        }
        input.setOnEditorActionListener { _, actionId, event ->
            val enterPressed = event?.let {
                it.keyCode == KeyEvent.KEYCODE_ENTER && it.action == KeyEvent.ACTION_DOWN
            } == true
            if (actionId == EditorInfo.IME_ACTION_SEND || enterPressed) {
                sendMessage(input)
                true
            } else {
                false
            }
        }
        collapseButton.setOnClickListener { hidePanel() }

        // MATCH_PARENT is re-evaluated by WindowManager after rotation.
        // Capturing display pixel dimensions here leaves a stale portrait-sized
        // chat window when the device switches to landscape (and vice versa).
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = 0
            y = 0
            // Application overlays are not reliably resized by ADJUST_RESIZE on
            // Android 11+ (API 30+). Keep their bounds stable and let the root view
            // consume the IME inset; this moves the input row above the keyboard and
            // gives the weighted chat list the remaining height without window jitter.
            softInputMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            } else {
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            }
        }

        val basePaddingBottom = view.paddingBottom
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.setOnApplyWindowInsetsListener { root, insets ->
                val imeBottom = if (insets.isVisible(WindowInsets.Type.ime())) {
                    insets.getInsets(WindowInsets.Type.ime()).bottom
                } else {
                    0
                }
                val targetBottomPadding = basePaddingBottom + imeBottom
                if (root.paddingBottom != targetBottomPadding) {
                    root.setPadding(
                        root.paddingLeft,
                        root.paddingTop,
                        root.paddingRight,
                        targetBottomPadding
                    )
                }
                insets
            }
        }

        windowManager.addView(view, params)
        panelView = view
        panelAttached = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.requestApplyInsets()
        }
        updateAvatarState(avatarState)
        updateAssistantActivityPanel()
        refreshDraftAttachments()
        if (adapter.itemCount > 0) {
            recyclerView.scrollToPosition(adapter.itemCount - 1)
        }
    }

    private fun pasteClipboardIntoInput(input: EditText) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = clipboard?.primaryClip
        if (clip == null || clip.itemCount == 0) {
            Toast.makeText(localizedContext(), R.string.clipboard_empty, Toast.LENGTH_SHORT).show()
            return
        }

        val pastedText = clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
        if (pastedText.isEmpty()) {
            Toast.makeText(localizedContext(), R.string.clipboard_empty, Toast.LENGTH_SHORT).show()
            return
        }

        input.requestFocus()
        val editable = input.text
        val selectionStart = input.selectionStart.takeIf { it >= 0 } ?: editable.length
        val selectionEnd = input.selectionEnd.takeIf { it >= 0 } ?: selectionStart
        val replaceStart = minOf(selectionStart, selectionEnd).coerceIn(0, editable.length)
        val replaceEnd = maxOf(selectionStart, selectionEnd).coerceIn(0, editable.length)
        editable.replace(replaceStart, replaceEnd, pastedText)
        input.setSelection(replaceStart + pastedText.length)
    }

    private fun showAttachmentChooser() {
        val localized = localizedContext()
        val choices = arrayOf(
            localized.getString(R.string.attachment_choice_photo),
            localized.getString(R.string.attachment_choice_file)
        )
        val dialog = android.app.AlertDialog.Builder(localized)
            .setTitle(R.string.attachment_chooser_title)
            .setItems(choices) { _, which ->
                when (which) {
                    0 -> launchCameraCapture()
                    1 -> launchFilePicker(isActivation = false)
                }
            }
            .setNegativeButton(R.string.guide_close, null)
            .create()

        // OverlayController is owned by a Service, not an Activity. A default
        // application dialog has no Activity window token and may crash with
        // BadTokenException; explicitly use the same overlay window type.
        runCatching {
            dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                ?: error("Attachment chooser dialog has no window")
            dialog.show()
        }.onFailure { error ->
            Log.e("IvanAI.Attachments", "ATTACHMENT_CHOOSER_SHOW_FAILED", error)
            Toast.makeText(
                localized,
                R.string.file_picker_unavailable,
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun launchCameraCapture() {
        // Remove the full-screen overlay before opening the camera so it cannot
        // cover the camera preview or capture controls.
        hidePanel()
        val intent = Intent(context, com.ivan.ai.MainActivity::class.java).apply {
            action = com.ivan.ai.service.OverlayImportContract.ACTION_CAPTURE_IMAGE
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        Log.i("IvanAI.Camera", "CAMERA_LAUNCH_REQUEST: opening MainActivity camera route")
        runCatching { context.startActivity(intent) }.onFailure { error ->
            Log.e("IvanAI.Camera", "CAMERA_LAUNCH_FAILED: could not open MainActivity", error)
            runCatching { showPanel() }
            Toast.makeText(localizedContext(), R.string.camera_launch_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun launchFilePicker(isActivation: Boolean) {
        val intent = Intent(context, com.ivan.ai.MainActivity::class.java).apply {
            action = if (isActivation) com.ivan.ai.service.OverlayImportContract.ACTION_PICK_ACTIVATION
                else com.ivan.ai.service.OverlayImportContract.ACTION_PICK_DOCUMENT
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        hidePanel()
        runCatching { context.startActivity(intent) }.onFailure { error ->
            Log.e("IvanAI.Attachments", "FILE_PICKER_LAUNCH_FAILED", error)
            restorePanel()
            Toast.makeText(localizedContext(), R.string.file_picker_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    fun importFile(uri: Uri, isActivation: Boolean, openChatAfterImport: Boolean = false) {
        val displayName = queryDisplayName(uri)
        if (isActivation) {
            val status = localizedContext().getString(R.string.activation_file_pending, displayName)
            preferences.edit().putString(KEY_ACTIVATION_FILE_URI, uri.toString())
                .putString(KEY_ACTIVATION_STATUS, status).apply()
            panelView?.findViewById<TextView>(R.id.activationStatus)?.text = status
            Toast.makeText(localizedContext(), R.string.activation_not_verified_notice, Toast.LENGTH_LONG).show()
            return
        }

        val mimeType = context.contentResolver.getType(uri).orEmpty()
        val extension = displayName.substringAfterLast('.', "").lowercase()
        if (mimeType.startsWith("image/", ignoreCase = true) || extension in SUPPORTED_IMAGE_EXTENSIONS) {
            stageAssistantResourceActivity(
                AssistantResourceActivity(
                    title = displayName,
                    uri = uri.toString(),
                    mimeType = mimeType.ifBlank { "image/*" },
                    stage = AssistantResourceStage.ATTACHED
                )
            )
            chatDraft.addAttachment(
                AttachmentPromptContext.image(displayName),
                ChatMessage(uri.toString(), ChatMessageType.IMAGE, true),
                displayName
            )
            if (openChatAfterImport && chatDraft.currentText().isBlank()) {
                chatDraft.replaceText(localizedContext().getString(R.string.camera_default_prompt))
            }
            Log.i("IvanAI.Camera", "CAMERA_IMAGE_STAGED: name=$displayName; uri=$uri; openChat=$openChatAfterImport")
            if (openChatAfterImport && !panelAttached) {
                showPanel()
            } else {
                refreshDraftAttachments()
                panelView?.findViewById<EditText>(R.id.chatInput)?.let { input ->
                    val draftText = chatDraft.currentText()
                    if (input.text.toString() != draftText) input.setText(draftText)
                }
            }
            Toast.makeText(localizedContext(), R.string.image_attached_notice, Toast.LENGTH_SHORT).show()
            return
        }

        val isPdf = extension == "pdf" || mimeType.equals("application/pdf", ignoreCase = true)
        val isDocx = extension == "docx" ||
            mimeType.equals("application/vnd.openxmlformats-officedocument.wordprocessingml.document", ignoreCase = true)
        val isSupportedText = extension in SUPPORTED_TEXT_EXTENSIONS || mimeType in SUPPORTED_TEXT_MIME_TYPES
        if (!isPdf && !isDocx && !isSupportedText) {
            appendImportedMessage(ChatMessage(localizedContext().getString(R.string.unsupported_document_format, displayName), isFromUser = true))
            return
        }

        stageAssistantResourceActivity(
            AssistantResourceActivity(displayName, uri.toString(), mimeType, AssistantResourceStage.READING)
        )
        memoryPreparationExecutor.execute {
            try {
                val documentExtension = when {
                    isPdf -> "pdf"
                    isDocx -> "docx"
                    else -> extension
                }
                val result = DocumentAttachmentLoader.read(localizedContext(), uri, documentExtension)
                val attachmentContext = if (result.isScannedPdf) {
                    AttachmentPromptContext.scannedPdf(displayName, result.pageCount)
                } else {
                    if (result.text.isBlank()) throw IOException(localizedContext().getString(R.string.file_empty_or_invalid))
                    AttachmentPromptContext.text(displayName, result.text)
                }
                handler.post {
                    stageAssistantResourceActivity(
                        AssistantResourceActivity(
                            displayName,
                            uri.toString(),
                            mimeType,
                            if (result.isScannedPdf) AssistantResourceStage.ATTACHED else AssistantResourceStage.READ,
                            if (result.isScannedPdf) localizedContext().getString(R.string.ui_attachment_pdf_scanned, result.pageCount) else localizedContext().getString(R.string.ui_attachment_text_extracted)
                        )
                    )
                    chatDraft.addAttachment(
                        attachmentContext,
                        ChatMessage(localizedContext().getString(R.string.file_attached_for_next_question, displayName), isFromUser = true),
                        displayName,
                        documentUri = if (isPdf) uri.toString() else null
                    )
                    refreshDraftAttachments()
                    val attachedNotice = if (result.isScannedPdf) {
                        localizedContext().getString(R.string.scanned_pdf_attached_notice, result.pageCount)
                    } else {
                        localizedContext().getString(R.string.file_attached_for_next_question, displayName)
                    }
                    Toast.makeText(localizedContext(), attachedNotice, Toast.LENGTH_LONG).show()
                }
            } catch (error: Exception) {
                Log.e("IvanDocuments", "DOCUMENT_IMPORT_FAILED: name=$displayName", error)
                handler.post {
                    stageAssistantResourceActivity(
                        AssistantResourceActivity(displayName, uri.toString(), mimeType, AssistantResourceStage.FAILED)
                    )
                    appendImportedMessage(
                        ChatMessage(
                            localizedContext().getString(
                                R.string.document_read_error,
                                displayName,
                                error.message ?: localizedContext().getString(R.string.file_read_error)
                            ),
                            isFromUser = true
                        )
                    )
                }
            }
        }
    }

    private fun refreshDraftAttachments() {
        val root = panelView ?: return
        val strip = root.findViewById<android.widget.HorizontalScrollView>(R.id.draftAttachmentsScroll)
            ?: return
        val container = root.findViewById<LinearLayout>(R.id.draftAttachmentsContainer) ?: return
        container.removeAllViews()
        val staged = chatDraft.stagedAttachments()
        strip.visibility = if (staged.isEmpty()) View.GONE else View.VISIBLE

        staged.forEachIndexed { index, attachment ->
            val chip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_input_field)
                setPadding(dp(6), dp(4), dp(4), dp(4))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(52)
                ).apply {
                    marginEnd = dp(6)
                }
            }

            if (attachment.message.type == ChatMessageType.IMAGE) {
                val thumbnail = ImageView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    contentDescription = attachment.displayName
                    runCatching { setImageURI(Uri.parse(attachment.message.content)) }
                }
                chip.addView(thumbnail)
            }

            val name = TextView(context).apply {
                text = if (attachment.message.type == ChatMessageType.IMAGE) {
                    attachment.displayName
                } else {
                    "📄 ${attachment.displayName}"
                }
                setTextColor(context.getColor(R.color.text_primary))
                textSize = 12f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                maxWidth = dp(128)
                setPadding(dp(6), 0, dp(4), 0)
            }
            chip.addView(name)

            val remove = TextView(context).apply {
                text = "×"
                setTextColor(context.getColor(R.color.text_secondary))
                textSize = 22f
                gravity = Gravity.CENTER
                setPadding(dp(8), 0, dp(8), 0)
                contentDescription = attachment.displayName
                setOnClickListener {
                    chatDraft.removeAttachment(index)
                    refreshDraftAttachments()
                }
            }
            chip.addView(remove)
            container.addView(chip)
        }
    }

    private fun queryDisplayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: (uri.lastPathSegment ?: localizedContext().getString(R.string.file_unknown))

    private fun appendImportedMessage(message: ChatMessage) {
        val recycler = panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)
        val adapter = recycler?.adapter as? ChatAdapter
        if (adapter != null) {
            adapter.addMessage(message)
            recycler.scrollToPosition(adapter.itemCount - 1)
        } else chatMessages.add(message)
        persistChatMessages()
    }

    private fun activationStatusText(): String {
        val savedUri = preferences.getString(KEY_ACTIVATION_FILE_URI, null)
        if (!savedUri.isNullOrBlank()) {
            val displayName = queryDisplayName(Uri.parse(savedUri))
            return localizedContext().getString(R.string.activation_file_pending, displayName)
        }
        return localizedContext().getString(R.string.activation_status_default)
    }

    private fun pitchLabel(value: Float): String = String.format(java.util.Locale.US, "%.2f", value)

    private fun updateMicrophoneButtonVisual() {
        val button = microphoneButton ?: return
        val defaultBackground = microphoneButtonDefaultBackground ?: return
        if (microphoneUiState == VoiceUiState.IDLE) {
            button.background = defaultBackground
            button.contentDescription = localizedContext().getString(R.string.microphone)
            return
        }

        // Preserve the original teal button and make each STT phase immediately distinguishable.
        val base = defaultBackground.constantState
            ?.newDrawable(context.resources)?.mutate() ?: defaultBackground
        val (fillColor, strokeColor, description) = when (microphoneUiState) {
            VoiceUiState.STARTING -> Triple(0x66FFC247, android.graphics.Color.rgb(255, 194, 71), localizedContext().getString(R.string.microphone_starting))
            VoiceUiState.STOPPING -> Triple(0x6699A3AD, android.graphics.Color.rgb(153, 163, 173), localizedContext().getString(R.string.microphone_stopping))
            VoiceUiState.LISTENING -> Triple(0x553BFFF1, android.graphics.Color.rgb(57, 255, 20), localizedContext().getString(R.string.microphone_listening))
            VoiceUiState.IDLE -> Triple(0x00000000, android.graphics.Color.TRANSPARENT, localizedContext().getString(R.string.microphone))
        }
        val activeOutline = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()
            setColor(fillColor)
            setStroke(dp(3), strokeColor)
        }
        button.background = LayerDrawable(arrayOf(base, activeOutline))
        button.contentDescription = description
    }

    private fun sendMessage(input: EditText) {
        if (!canStartChatSubmission(isGeneratingReply)) {
            Log.i("IvanGemma", "SEND_IGNORED: reason=reply_in_progress")
            return
        }
        chatDraft.replaceText(input.text.toString())
        val includedAttachmentNames = chatDraft.stagedAttachments().map { it.displayName }.toSet()
        val submission = chatDraft.prepareSubmission() ?: return
        stagedResourceActivities.removeAll { it.title !in includedAttachmentNames }
        input.text.clear()
        refreshDraftAttachments()
        submitDraft(submission)
    }

    private fun replaceInputDraft(input: EditText?, text: String) {
        chatDraft.replaceText(text)
        input?.let {
            it.setText(text)
            it.setSelection(it.text.length)
            it.requestFocus()
        }
    }

    private fun handleRecognizedVoiceText(recognizedText: String) {
        handler.post {
            if (shouldOpenStudyAssistant(recognizedText)) {
                launchStudyAssistant()
                return@post
            }
            val notesCommand = com.ivan.ai.plugins.notes.NotesNavigationCommandParser.parse(recognizedText)
            if (notesCommand != null) {
                val reply = com.ivan.ai.plugins.notes.NotesChatHandler.handle(context, recognizedText)
                if (reply != null) {
                    if (com.ivan.ai.plugins.core.PluginPreferences(context).isEnabled(NotesPackage.PLUGIN_ID, true)) showNotesNavigation(notesCommand)
                    Toast.makeText(context, reply, Toast.LENGTH_SHORT).show()
                    return@post
                }
            }
            val updated = chatDraft.appendRecognizedText(recognizedText)
            val input = panelView?.findViewById<EditText>(R.id.chatInput)
            input?.setText(updated)
            input?.setSelection(input.text.length)
        }
    }

    private fun submitDraft(submission: ChatDraft.Submission) {
        val activeRecycler = panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)
        val activeAdapter = activeRecycler?.adapter as? ChatAdapter
        submission.attachments.forEach { attachment ->
            if (activeAdapter != null) activeAdapter.addMessage(attachment)
            else chatMessages.add(attachment)
        }
        if (submission.message.isNotBlank()) {
            val userMessage = ChatMessage(submission.message, isFromUser = true)
            if (activeAdapter != null) {
                activeAdapter.addMessage(userMessage)
                activeRecycler?.scrollToPosition(activeAdapter.itemCount - 1)
            } else {
                chatMessages.add(userMessage)
            }
        }
        persistChatMessages()

        stateResetRunnable?.let(handler::removeCallbacks)
        stateResetRunnable = null
        stateResetAt = 0L
        preferences.edit().remove(KEY_STATE_RESET_AT).apply()

        updateAvatarState(AvatarState.THINKING)
        assistantActivityEvents.clear()
        stagedResourceActivities.forEach { assistantActivityEvents.add(AssistantActivityEvent(resource = it)) }
        stagedResourceActivities.clear()
        updateAssistantPhase(AssistantPhase.THINKING)
        scheduleDemoReply(
            submission.prompt,
            submission.imageUris,
            submission.documentUris,
            submission.attachments.any { it.type != ChatMessageType.IMAGE }
        )
    }

    private fun scheduleDemoReply(
        prompt: String,
        imageUris: List<String> = emptyList(),
        documentUris: List<String> = emptyList(),
        hasDocumentAttachments: Boolean = false
    ) {
        isGeneratingReply = true
        updateStopButtonVisibility()
        pendingReplyAt = 0L
        preferences.edit().remove(KEY_PENDING_REPLY_AT).apply()
        if (prompt.isBlank()) {
            finishAssistantReply(localizedContext().getString(R.string.model_generation_failed))
            return
        }

        // Handle explicit navigation before ChatPluginRouter: navigation commands
        // are not plugin tool calls and must not depend on pluginResult being non-null.
        if (imageUris.isEmpty() && documentUris.isEmpty() && shouldOpenStudyAssistant(prompt)) {
            handler.post { launchStudyAssistant() }
            return
        }

        val preparationEpoch = requestPreparationEpoch.incrementAndGet()
        memoryPreparationExecutor.execute {
            val preparationStartedAt = SystemClock.elapsedRealtimeNanos()
            if (imageUris.isEmpty() && documentUris.isEmpty()) {
                val pluginResult = runCatching { ChatPluginRouter(context).tryHandle(prompt) }.getOrNull()
                if (pluginResult != null) {
                    handler.post {
                        if (preparationEpoch != requestPreparationEpoch.get()) return@post
                        isGeneratingReply = false
                        val notesNavigation = com.ivan.ai.plugins.notes.NotesNavigationCommandParser.parse(prompt)
                        if (notesNavigation != null && com.ivan.ai.plugins.core.PluginPreferences(context).isEnabled(NotesPackage.PLUGIN_ID, true)) {
                            showNotesNavigation(notesNavigation)
                            finishAssistantReply(pluginResult.message)
                        } else if (pluginResult.isGameCommand) {
                            if (pluginResult.gameId == "spider_solitaire") {
                                ToyGameRuntime.close()
                            } else {
                                ToyGameRuntime.start(context, if (pluginResult.gameId == "tetris") ToyGameId.TETRIS else ToyGameId.WOLF_EGGS)
                            }
                            upsertGameCard(pluginResult.gameId)
                            updateAssistantPhase(AssistantPhase.IDLE)
                            updateAvatarState(AvatarState.IDLE)
                            updateStopButtonVisibility()
                        } else if (pluginResult.isTimerCommand) {
                            upsertTimersCard()
                            finishAssistantReply(pluginResult.message)
                        } else if (pluginResult.isRadioCommand) {
                            upsertRadioCard()
                            updateAssistantPhase(AssistantPhase.IDLE)
                            updateAvatarState(AvatarState.IDLE)
                            updateStopButtonVisibility()
                        } else {
                            finishAssistantReply(pluginResult.message)
                        }
                        pluginResult.file?.let { file ->
                            val imageMessage = ChatMessage(
                                Uri.fromFile(file).toString(),
                                ChatMessageType.IMAGE,
                                false
                            )
                            val recycler = panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)
                            val adapter = recycler?.adapter as? ChatAdapter
                            if (adapter != null) adapter.addMessage(imageMessage) else chatMessages.add(imageMessage)
                            persistChatMessages()
                            recycler?.let { if ((it.adapter?.itemCount ?: 0) > 0) it.scrollToPosition(it.adapter!!.itemCount - 1) }
                        }
                        updateStopButtonVisibility()
                    }
                    return@execute
                }
            }
            val imageBytes = try {
                val selectedImages = imageUris.map { uriString ->
                    val uri = Uri.parse(uriString)
                    val name = queryDisplayName(uri)
                    val mime = context.contentResolver.getType(uri).orEmpty().ifBlank { "image/*" }
                    handler.post {
                        addAssistantResourceActivity(
                            AssistantResourceActivity(name, uriString, mime, AssistantResourceStage.READING)
                        )
                    }
                    try {
                        ImageAttachmentLoader.loadPngBytes(context, uri).also {
                            handler.post {
                                addAssistantResourceActivity(
                                    AssistantResourceActivity(
                                        name, uriString, mime, AssistantResourceStage.READY,
                                        localizedContext().getString(R.string.ui_attachment_image_ready)
                                    )
                                )
                            }
                        }
                    } catch (error: Exception) {
                        handler.post {
                            addAssistantResourceActivity(
                                AssistantResourceActivity(name, uriString, mime, AssistantResourceStage.FAILED)
                            )
                        }
                        throw error
                    }
                }
                if (imageUris.isNotEmpty() && selectedImages.isEmpty()) {
                    throw IOException(localizedContext().getString(R.string.file_open_error))
                }
                val selectedDocumentPages = documentUris.mapNotNull { uriString ->
                    val uri = Uri.parse(uriString)
                    val name = queryDisplayName(uri)
                    val mime = context.contentResolver.getType(uri).orEmpty().ifBlank { "application/pdf" }
                    handler.post {
                        addAssistantResourceActivity(
                            AssistantResourceActivity(name, uriString, mime, AssistantResourceStage.READING)
                        )
                    }
                    try {
                        DocumentAttachmentLoader.renderRelevantPdfPageBytes(localizedContext(), uri, prompt).also { pageBytes ->
                            handler.post {
                                addAssistantResourceActivity(
                                    AssistantResourceActivity(
                                        name, uriString, mime,
                                        if (pageBytes != null) AssistantResourceStage.READY else AssistantResourceStage.READ,
                                        if (pageBytes != null) localizedContext().getString(R.string.ui_attachment_pdf_page_ready) else localizedContext().getString(R.string.ui_attachment_pdf_text_extracted)
                                    )
                                )
                            }
                        }
                    } catch (error: Exception) {
                        handler.post {
                            addAssistantResourceActivity(
                                AssistantResourceActivity(name, uriString, mime, AssistantResourceStage.FAILED)
                            )
                        }
                        throw error
                    }
                }
                val combined = selectedImages + selectedDocumentPages
                if (combined.size > MAX_MULTIMODAL_IMAGES_PER_REQUEST) {
                    throw IOException(localizedContext().getString(R.string.visual_attachments_limit))
                }
                combined
            } catch (error: Exception) {
                Log.e("IvanGemma", "ATTACHMENT_INPUT_READ_FAILED: images=${imageUris.size}; documents=${documentUris.size}", error)
                handler.post {
                    if (preparationEpoch != requestPreparationEpoch.get()) return@post
                    isGeneratingReply = false
                    finishAssistantReply(error.message ?: localizedContext().getString(R.string.file_open_error))
                    updateStopButtonVisibility()
                }
                return@execute
            }
            if (imageBytes.isNotEmpty()) {
                Log.i("IvanGemma", "IMAGE_INPUT_READY: images=${imageBytes.size}; bytes=${imageBytes.sumOf { it.size }}")
            }
            // A document remains active for follow-up turns after its draft attachment is consumed.
            // Do not let memory shortcuts intercept questions that still refer to that document.
            val hasAttachmentContextForRequest = hasDocumentAttachments || GemmaProvider.hasActiveAttachmentContext()
            // Resolve direct saved-fact lookups before generic memory commands or model generation.
            // This prevents short memory questions from being interpreted as translation/rephrasing tasks.
            val directMemoryLookupReply = if (imageUris.isEmpty() && !hasAttachmentContextForRequest) {
                LocalMemoryStore.codeWordLookupResponse(context, prompt)
                    ?: LocalMemoryStore.phoneLookupResponse(context, prompt)
            } else null
            if (directMemoryLookupReply != null) {
                Log.i("IvanPerf", "stage=direct_memory_lookup elapsed_ms=${(SystemClock.elapsedRealtimeNanos() - preparationStartedAt) / 1_000_000}")
                handler.post {
                    if (preparationEpoch != requestPreparationEpoch.get()) return@post
                    isGeneratingReply = false
                    finishAssistantReply(directMemoryLookupReply)
                    updateStopButtonVisibility()
                }
                return@execute
            }

            val memoryReply = if (imageUris.isEmpty() && !hasAttachmentContextForRequest) {
                LocalMemoryStore.handleExplicitCommand(context, prompt)
            } else null
            if (memoryReply != null) {
                Log.i("IvanPerf", "stage=memory_command elapsed_ms=${(SystemClock.elapsedRealtimeNanos() - preparationStartedAt) / 1_000_000}")
                handler.post {
                    if (preparationEpoch != requestPreparationEpoch.get()) return@post
                    isGeneratingReply = false
                    finishAssistantReply(memoryReply)
                    updateStopButtonVisibility()
                }
                return@execute
            }

            val phoneCapture = if (imageUris.isEmpty() && !hasAttachmentContextForRequest) {
                LocalMemoryStore.captureConversationalFacts(context, prompt)
            } else null
            if (phoneCapture != null) {
                Log.i("IvanPerf", "stage=phone_memory_capture saved=${phoneCapture.saved}")
                handler.post {
                    if (preparationEpoch != requestPreparationEpoch.get()) return@post
                    isGeneratingReply = false
                    finishAssistantReply(phoneCapture.response)
                    updateStopButtonVisibility()
                }
                return@execute
            }
            val memoryContext = LocalMemoryStore.prepareRequestContext(context, prompt)
            Log.i("IvanPerf", "stage=memory_request_prepare elapsed_ms=${(SystemClock.elapsedRealtimeNanos() - preparationStartedAt) / 1_000_000}; revision=${memoryContext.revision}")
            handler.post {
                if (preparationEpoch != requestPreparationEpoch.get()) return@post
                Log.i("IvanGemma", "GEMMA_MULTIMODAL_DISPATCH: images=${imageBytes.size}; imageUris=${imageUris.size}")
                GemmaProvider.generate(
                    context.applicationContext,
                    GemmaModelStore.modelFile(context),
                    prompt,
                    onlineSearchEnabled = internetMode,
                    additionalContext = memoryContext.stableContext,
                    retrievalContext = memoryContext.retrievedContext,
                    memoryRevision = memoryContext.revision,
                    imageBytes = imageBytes,
                    clearImageContext = hasDocumentAttachments,
                    onPhaseChanged = { phase ->
                        handler.post { updateAssistantPhase(phase) }
                    },
                    onSiteActivityChanged = { activity ->
                        handler.post { addAssistantSiteActivity(activity) }
                    },
                    onGigaChatActivityChanged = { activity ->
                        handler.post { addAssistantGigaChatActivity(activity) }
                    }
                ) { answer, error ->
                    if (shouldIgnoreBusyGenerationNotice(
                            answer, localizedContext().getString(R.string.assistant_busy_wait)
                        ) || shouldIgnoreBusyGenerationNotice(
                            answer, context.getString(R.string.assistant_busy_wait)
                        ) || shouldIgnoreBusyGenerationNotice(
                            error, localizedContext().getString(R.string.assistant_busy_wait)
                        ) || shouldIgnoreBusyGenerationNotice(
                            error, context.getString(R.string.assistant_busy_wait)
                        )
                    ) {
                        Log.i("IvanGemma", "GENERATION_NOTICE_SUPPRESSED: reason=busy_reply_or_error")
                        // This request was rejected before generation started; release the
                        // overlay guard so the user can retry after the other request finishes.
                        isGeneratingReply = false
                        if (avatarState == AvatarState.THINKING) updateAvatarState(AvatarState.IDLE)
                        updateAssistantPhase(AssistantPhase.IDLE)
                        updateStopButtonVisibility()
                        return@generate
                    }
                    isGeneratingReply = false
                    if (answer != null || error != null) {
                        finishAssistantReply(answer?.takeIf { it.isNotBlank() } ?: error ?: localizedContext().getString(R.string.model_generation_failed))
                    }
                    updateStopButtonVisibility()
                }
            }
        }
    }

    fun openGameFromPlugin(gameId: String) {
        if (gameId !in setOf("tetris", "wolf_eggs", "spider_solitaire")) return
        val store = InstalledPluginStore(context)
        val pack = store.toysPackage() ?: return
        if (!com.ivan.ai.plugins.core.PluginPreferences(context).isEnabled(pack.id, true)) return
        if (gameId == "spider_solitaire") ToyGameRuntime.close()
        else ToyGameRuntime.start(context, if (gameId == "tetris") ToyGameId.TETRIS else ToyGameId.WOLF_EGGS)
        showPanel()
        upsertGameCard(gameId)
        val recycler = panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)
        if (gameId == "spider_solitaire") {
            recycler?.post {
                val adapter = recycler.adapter as? ChatAdapter
                adapter?.launchGameFullscreenFromPlugin(gameId, recycler)
            }
        } else {
            recycler?.post { if ((recycler.adapter?.itemCount ?: 0) > 0) recycler.scrollToPosition((recycler.adapter?.itemCount ?: 1) - 1) }
        }
        updateAssistantPhase(AssistantPhase.IDLE)
        updateAvatarState(AvatarState.IDLE)
        updateStopButtonVisibility()
    }

    private fun upsertGameCard(gameId: String) {
        if (!InstalledPluginStore(context).isInstalled(ToysPlugin.PLUGIN_ID)) {
            chatMessages.removeAll { it.type == ChatMessageType.GAME }
            persistChatMessages()
            return
        }
        val recycler = panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)
        val adapter = recycler?.adapter as? ChatAdapter
        if (adapter != null) {
            adapter.upsertGameCard(gameId)
            if (adapter.itemCount > 0) recycler.scrollToPosition(adapter.itemCount - 1)
        } else {
            chatMessages.removeAll { it.type == ChatMessageType.GAME }
            chatMessages.add(ChatMessage(gameId, ChatMessageType.GAME, false))
        }
        persistChatMessages()
    }

    private fun upsertTimersCard() {
        if (!InstalledPluginStore(context).isInstalled(PluginPackage.TIMER_PLUGIN_ID)) {
            chatMessages.removeAll { it.type == ChatMessageType.TIMERS }
            persistChatMessages()
            return
        }
        val recycler = panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)
        val adapter = recycler?.adapter as? ChatAdapter
        if (adapter != null) {
            adapter.upsertTimersCard()
            recycler.scrollToPosition(adapter.itemCount - 1)
        } else {
            val card = chatMessages.firstOrNull { it.type == ChatMessageType.TIMERS } ?: ChatMessage("", ChatMessageType.TIMERS, false)
            chatMessages.removeAll { it.type == ChatMessageType.TIMERS }
            chatMessages.add(card)
        }
        persistChatMessages()
    }
    private fun showNotesNavigation(command: com.ivan.ai.plugins.notes.NotesNavigationCommand) {
        when (command) {
            com.ivan.ai.plugins.notes.NotesNavigationCommand.OPEN -> upsertNotesCard()
            com.ivan.ai.plugins.notes.NotesNavigationCommand.CLOSE -> {
                val adapter = panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)?.adapter as? ChatAdapter
                if (adapter != null) adapter.closeNotesCard()
                else chatMessages.removeAll { it.type == ChatMessageType.NOTES }
                persistChatMessages()
            }
        }
    }

    private fun upsertNotesCard() {
        if (!InstalledPluginStore(context).isInstalled(NotesPackage.PLUGIN_ID)) {
            chatMessages.removeAll { it.type == ChatMessageType.NOTES }
            persistChatMessages()
            return
        }
        val recycler = panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)
        val adapter = recycler?.adapter as? ChatAdapter
        if (adapter != null) {
            adapter.upsertNotesCard()
            recycler.scrollToPosition(adapter.itemCount - 1)
        } else {
            val card = chatMessages.firstOrNull { it.type == ChatMessageType.NOTES }
                ?: ChatMessage("", ChatMessageType.NOTES, false)
            chatMessages.removeAll { it.type == ChatMessageType.NOTES }
            chatMessages.add(card)
        }
        persistChatMessages()
    }

    private fun upsertRadioCard() {
        if (!InstalledPluginStore(context).isInstalled(RadioPlugin.PLUGIN_ID)) {
            chatMessages.removeAll { it.type == ChatMessageType.RADIO }
            persistChatMessages()
            return
        }
        val recycler = panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)
        val adapter = recycler?.adapter as? ChatAdapter
        if (adapter != null) {
            adapter.upsertRadioCard()
            recycler.scrollToPosition(adapter.itemCount - 1)
        } else {
            val card = chatMessages.firstOrNull { it.type == ChatMessageType.RADIO }
                ?: ChatMessage("", ChatMessageType.RADIO, false)
            chatMessages.removeAll { it.type == ChatMessageType.RADIO }
            chatMessages.add(card)
        }
        persistChatMessages()
    }

    private fun openNotesWindow() {
        val restorePanel = panelAttached
        // Remove the chat overlay before starting NotesActivity, otherwise the
        // application overlay remains above the activity.
        hidePanel()
        runCatching { com.ivan.ai.plugins.ui.NotesScreenController.open(context) }
            .onFailure { error ->
                Log.e("IvanAI.Notes", "OPEN_NOTES_WINDOW_FAILED", error)
                if (restorePanel) runCatching { showPanel() }
            }
    }

    private fun openRadioWindow() {
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_OPEN_RADIO_WINDOW, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        // Do not detach/remove the chat panel here. MainActivity asks the foreground
        // service to hide both overlay surfaces while preserving their attached views,
        // so they can be restored after dismissing the Activity-owned radio dialog.
        runCatching { context.startActivity(intent) }
            .onFailure {
                Log.e("IvanAI.Radio", "OPEN_RADIO_WINDOW_FAILED", it)
                // The panel was intentionally left attached; this is a safe no-op when
                // it is already visible and a recovery path if it was detached elsewhere.
                runCatching { restorePanel() }
            }
    }

    private fun finishAssistantReply(text: String) {
        updateAssistantPhase(AssistantPhase.IDLE)
        val reply = ChatMessage(text)
        val recycler = panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)
        val adapter = recycler?.adapter as? ChatAdapter
        if (adapter != null) adapter.addMessage(reply) else chatMessages.add(reply)
        persistChatMessages()
        if (soundEnabled) {
            // Leave THINKING before TTS starts; if the TTS engine rejects the
            // utterance, the avatar must not remain stuck in THINKING.
            updateAvatarState(AvatarState.IDLE)
            isSpeechPlaying = true
            updateStopButtonVisibility()
            voiceController.speak(reply.content)
        } else {
            updateAvatarState(AvatarState.IDLE)
        }
        recycler?.let { if ((it.adapter?.itemCount ?: 0) > 0) it.scrollToPosition(it.adapter!!.itemCount - 1) }
        updateStopButtonVisibility()
    }

    private fun replayAssistantSpeech(text: String) {
        if (!soundEnabled) {
            Toast.makeText(
                localizedContext(),
                localizedContext().getString(R.string.speech_disabled_notice),
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        voiceController.speak(text)
    }

    private fun stopCurrentResponse() {
        requestPreparationEpoch.incrementAndGet()
        GemmaProvider.cancelGeneration()
        isGeneratingReply = false
        voiceController.stopSpeaking()
        isSpeechPlaying = false
        stateResetRunnable?.let(handler::removeCallbacks)
        stateResetRunnable = null
        stateResetAt = 0L
        preferences.edit().remove(KEY_STATE_RESET_AT).apply()
        updateAvatarState(AvatarState.IDLE)
        updateAssistantPhase(AssistantPhase.IDLE)
        updateStopButtonVisibility()
    }

    private fun updateStopButtonVisibility() {
        stopButton?.visibility = if (isGeneratingReply || isSpeechPlaying) View.VISIBLE else View.GONE
    }

    private fun scheduleIdleReset(delayMs: Long) {
        stateResetRunnable?.let(handler::removeCallbacks)
        stateResetAt = System.currentTimeMillis() + delayMs
        preferences.edit().putLong(KEY_STATE_RESET_AT, stateResetAt).apply()

        val idleRunnable = Runnable {
            stateResetRunnable = null
            stateResetAt = 0L
            preferences.edit().remove(KEY_STATE_RESET_AT).apply()
            if (avatarState == AvatarState.SPEAKING) {
                updateAvatarState(AvatarState.IDLE)
            }
        }
        stateResetRunnable = idleRunnable
        handler.postDelayed(idleRunnable, delayMs.coerceAtLeast(0L))
    }

    private fun restorePendingUiState() {
        if (pendingReplyAt > 0L) {
            pendingReplyAt = 0L
            preferences.edit().remove(KEY_PENDING_REPLY_AT).apply()
        }
        if (avatarState == AvatarState.SPEAKING && stateResetAt > 0L) {
            scheduleIdleReset(stateResetAt - System.currentTimeMillis())
        } else if (avatarState == AvatarState.THINKING || avatarState == AvatarState.SPEAKING) {
            stateResetAt = 0L
            preferences.edit().remove(KEY_STATE_RESET_AT).apply()
            updateAvatarState(AvatarState.IDLE)
        }
    }

    private fun loadChatMessages(): MutableList<ChatMessage> {
        val savedJson = preferences.getString(KEY_CHAT_MESSAGES, null)
        val pluginStore = InstalledPluginStore(context)
        val notesInstalled = pluginStore.isInstalled(NotesPackage.PLUGIN_ID)
        val radioInstalled = pluginStore.isInstalled(RadioPlugin.PLUGIN_ID)
        val timersInstalled = pluginStore.isInstalled(PluginPackage.TIMER_PLUGIN_ID)
        val toysInstalled = pluginStore.isInstalled(ToysPlugin.PLUGIN_ID)
        if (savedJson.isNullOrBlank()) {
            return mutableListOf(ChatMessage(localizedContext().getString(R.string.welcome_message)))
        }

        return try {
            val jsonArray = JSONArray(savedJson)
            val restoredMessages = mutableListOf<ChatMessage>()
            for (index in 0 until jsonArray.length()) {
                val item = jsonArray.getJSONObject(index)
                val type = runCatching {
                    ChatMessageType.valueOf(item.optString(JSON_TYPE, ChatMessageType.TEXT.name))
                }.getOrDefault(ChatMessageType.TEXT)
                if ((type == ChatMessageType.NOTES && !notesInstalled) ||
                    (type == ChatMessageType.RADIO && !radioInstalled) ||
                    (type == ChatMessageType.TIMERS && !timersInstalled) ||
                    (type == ChatMessageType.GAME && !toysInstalled)) continue
                restoredMessages.add(
                    ChatMessage(
                        content = item.optString(JSON_CONTENT),
                        type = type,
                        isFromUser = item.optBoolean(JSON_IS_FROM_USER, false)
                    )
                )
            }
            if (restoredMessages.size != jsonArray.length()) {
                val cleaned = JSONArray()
                restoredMessages.forEach { message ->
                    cleaned.put(JSONObject()
                        .put(JSON_CONTENT, message.content)
                        .put(JSON_TYPE, message.type.name)
                        .put(JSON_IS_FROM_USER, message.isFromUser))
                }
                preferences.edit().putString(KEY_CHAT_MESSAGES, cleaned.toString()).apply()
            }
            if (restoredMessages.isEmpty()) {
                mutableListOf(ChatMessage(localizedContext().getString(R.string.welcome_message)))
            } else restoredMessages
        } catch (_: Exception) {
            mutableListOf(ChatMessage(localizedContext().getString(R.string.welcome_message)))
        }
    }

    private fun persistChatMessages() {
        val jsonArray = JSONArray()
        chatMessages.forEach { message ->
            jsonArray.put(
                JSONObject()
                    .put(JSON_CONTENT, message.content)
                    .put(JSON_TYPE, message.type.name)
                    .put(JSON_IS_FROM_USER, message.isFromUser)
            )
        }
        preferences.edit().putString(KEY_CHAT_MESSAGES, jsonArray.toString()).apply()
    }

    private fun loadAvatarState(): AvatarState {
        val savedState = preferences.getString(KEY_AVATAR_STATE, AvatarState.IDLE.name)
        return runCatching { AvatarState.valueOf(savedState ?: AvatarState.IDLE.name) }
            .getOrDefault(AvatarState.IDLE)
    }

    private fun soundButtonLabel(): String =
        if (soundEnabled) localizedContext().getString(R.string.sound_enabled)
        else localizedContext().getString(R.string.sound_disabled)

    private fun modeButtonLabel(): String =
        if (internetMode) localizedContext().getString(R.string.mode_internet_test)
        else localizedContext().getString(R.string.mode_offline)

    private fun modeButtonDescription(): String =
        if (internetMode) localizedContext().getString(R.string.mode_internet_description) +
            " " + localizedContext().getString(R.string.mode_activation_test_description)
        else localizedContext().getString(R.string.mode_offline_description)

    private fun updateInternetButtonVisual(button: Button) {
        button.text = modeButtonLabel()
        button.contentDescription = modeButtonDescription()
        val backgroundColor = if (internetMode) {
            android.graphics.Color.rgb(22, 163, 74)
        } else {
            android.graphics.Color.rgb(100, 116, 139)
        }
        button.setTextColor(android.graphics.Color.WHITE)
        button.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setColor(backgroundColor)
        }
    }

    private fun updateAssistantPhase(phase: AssistantPhase) {
        assistantPhase = phase
        if (phase != AssistantPhase.IDLE && assistantActivityEvents.lastOrNull()?.phase != phase) {
            assistantActivityEvents.add(AssistantActivityEvent(phase = phase))
            while (assistantActivityEvents.size > 32) assistantActivityEvents.removeAt(0)
        }
        updateAssistantActivityPanel()
    }

    private fun addAssistantSiteActivity(activity: AssistantSiteActivity) {
        // Keep FOUND → OPENING → READ/FAILED as separate timeline events.
        // This is the user's requested navigation trail, not just a latest-state summary.
        if (assistantActivityEvents.lastOrNull()?.site != activity) {
            assistantActivityEvents.add(AssistantActivityEvent(site = activity))
            while (assistantActivityEvents.size > 32) assistantActivityEvents.removeAt(0)
        }
        updateAssistantActivityPanel()
    }

    private fun addAssistantGigaChatActivity(activity: AssistantGigaChatActivity) {
        if (assistantActivityEvents.lastOrNull()?.gigaChat != activity) {
            assistantActivityEvents.add(AssistantActivityEvent(gigaChat = activity))
            while (assistantActivityEvents.size > 32) assistantActivityEvents.removeAt(0)
        }
        updateAssistantActivityPanel()
    }

    private fun addAssistantResourceActivity(activity: AssistantResourceActivity) {
        if (assistantActivityEvents.lastOrNull()?.resource != activity) {
            assistantActivityEvents.add(AssistantActivityEvent(resource = activity))
            while (assistantActivityEvents.size > 32) assistantActivityEvents.removeAt(0)
        }
        updateAssistantActivityPanel()
    }

    private fun stageAssistantResourceActivity(activity: AssistantResourceActivity) {
        if (stagedResourceActivities.lastOrNull() != activity) {
            stagedResourceActivities.add(activity)
            while (stagedResourceActivities.size > 16) stagedResourceActivities.removeAt(0)
        }
    }

    private fun updateAssistantActivityPanel() {
        assistantActivityPanel?.update(assistantPhase, assistantActivityEvents.toList())
    }

    private fun updateAvatarState(state: AvatarState) {
        avatarState = state
        preferences.edit().putString(KEY_AVATAR_STATE, state.name).apply()
        panelView?.findViewById<CharacterAvatarView>(R.id.headerAvatar)?.avatarState = state
        panelView?.findViewById<CharacterAvatarView>(R.id.speakingAvatar)?.avatarState = state
        panelView?.findViewById<TextView>(R.id.avatarStateLabel)?.text = when (state) {
            AvatarState.IDLE -> localizedContext().getString(R.string.avatar_state_idle)
            AvatarState.LISTENING -> localizedContext().getString(R.string.avatar_state_listening)
            AvatarState.THINKING -> localizedContext().getString(R.string.avatar_state_thinking)
            AvatarState.SPEAKING -> localizedContext().getString(R.string.avatar_state_speaking)
        }
        (panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)?.adapter as? ChatAdapter)
            ?.setAvatarState(state)
        setSpeakingLayoutExpanded(state == AvatarState.SPEAKING || state == AvatarState.LISTENING)
    }

    private fun setSpeakingLayoutExpanded(expanded: Boolean) {
        val root = panelView as? android.view.ViewGroup ?: return
        val stage = root.findViewById<View>(R.id.avatarStage) ?: return
        val recycler = root.findViewById<RecyclerView>(R.id.chatRecyclerView) ?: return
        val headerAvatar = root.findViewById<CharacterAvatarView>(R.id.headerAvatar)
        if (speakingLayoutExpanded == expanded && stage.visibility == if (expanded) View.VISIBLE else View.GONE) return

        // Show only one in-panel avatar at a time: the large stage replaces the
        // small header portrait while listening/speaking, preventing duplicates.
        speakingLayoutExpanded = expanded
        headerAvatar?.visibility = if (expanded) View.INVISIBLE else View.VISIBLE
        stage.visibility = if (expanded) View.VISIBLE else View.GONE
        // RecyclerView is nested inside the chat FrameLayout in view_overlay_panel.xml.
        // Its own LayoutParams are FrameLayout.LayoutParams, not LinearLayout.LayoutParams.
        // Resize the FrameLayout child of the root LinearLayout instead.
        val chatContainer = recycler.parent as? android.view.ViewGroup ?: run {
            Log.e("IvanAI.Overlay", "SPEAKING_LAYOUT_FAILED: chat RecyclerView has no container")
            return
        }
        val stageParams = stage.layoutParams as? android.widget.LinearLayout.LayoutParams ?: run {
            Log.e("IvanAI.Overlay", "SPEAKING_LAYOUT_FAILED: avatar stage params are not LinearLayout.LayoutParams")
            return
        }
        val chatParams = chatContainer.layoutParams as? android.widget.LinearLayout.LayoutParams ?: run {
            Log.e("IvanAI.Overlay", "SPEAKING_LAYOUT_FAILED: chat container params are not LinearLayout.LayoutParams")
            return
        }
        if (expanded) {
            stageParams.height = 0
            stageParams.weight = 1f
            chatParams.height = dp(SPEAKING_CHAT_HEIGHT_DP)
            chatParams.weight = 0f
        } else {
            stageParams.height = 0
            stageParams.weight = 0f
            chatParams.height = 0
            chatParams.weight = 1f
        }
        stage.layoutParams = stageParams
        chatContainer.layoutParams = chatParams
        recycler.post {
            val count = recycler.adapter?.itemCount ?: 0
            if (count > 0) recycler.scrollToPosition(count - 1)
        }
    }

    private fun openLink(url: String) {
        if (url.isBlank() || url.any { it.isWhitespace() || it.isISOControl() }) return

        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
        val scheme = uri.scheme
        if (!(scheme.equals("http", ignoreCase = true) ||
                scheme.equals("https", ignoreCase = true)) ||
            uri.host.isNullOrBlank()
        ) return

        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        val restorePanel = panelAttached
        hidePanel()
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            if (restorePanel) runCatching { showPanel() }
        } catch (_: SecurityException) {
            if (restorePanel) runCatching { showPanel() }
        } catch (_: RuntimeException) {
            if (restorePanel) runCatching { showPanel() }
        }
    }

    private fun shouldOpenStudyAssistant(text: String): Boolean =
        com.ivan.ai.plugins.catalog.StudyAssistantNavigationCommand.parse(text) ==
            com.ivan.ai.plugins.catalog.StudyAssistantNavigationCommand.Action.OPEN &&
            com.ivan.ai.plugins.catalog.InstalledPluginStore(context).studyAssistantPackage() != null &&
            com.ivan.ai.plugins.core.PluginPreferences(context).isEnabled(
                com.ivan.ai.plugins.catalog.PluginPackage.STUDY_ASSISTANT_PLUGIN_ID, true
            )

    private fun launchStudyAssistant() {
        stopCurrentResponse()
        val intent = Intent(context, com.ivan.ai.plugins.ui.StudyAssistantActivity::class.java).apply {
            putExtra(com.ivan.ai.plugins.ui.StudyAssistantActivity.EXTRA_RESTORE_OVERLAY, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            context.startActivity(intent)
            hidePanel()
        } catch (error: RuntimeException) {
            Log.e("IvanAI.StudyAssistant", "STUDY_ASSISTANT_LAUNCH_FAILED", error)
            Toast.makeText(context, "Не удалось открыть учебный помощник.", Toast.LENGTH_LONG).show()
        }
    }

    fun restorePanel() {
        showPanel()
    }

    private fun hidePanel() {
        val view = panelView ?: return
        if (panelAttached) {
            try {
                windowManager.removeView(view)
            } catch (_: IllegalArgumentException) {
                panelAttached = false
            }
        }
        panelView = null
        assistantActivityPanel = null
        panelAttached = false
        microphoneButton = null
        microphoneButtonDefaultBackground = null
        stopButton = null
    }

    fun destroy() {
        hidePanel()
        voiceController.destroy()
        stateResetRunnable?.let(handler::removeCallbacks)
        stateResetRunnable = null

        val view = handleView
        if (view != null && handleAttached) {
            try {
                windowManager.removeView(view)
            } catch (_: IllegalArgumentException) {
                handleAttached = false
            }
        }
        handleView = null
        handleParams = null
        handleAttached = false
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    companion object {
        private const val PREFERENCES_NAME = "ivan_overlay_preferences"
        private const val KEY_HANDLE_LEFT = "handle_left"
        private const val KEY_HANDLE_Y = "handle_y"
        private const val KEY_CHAT_MESSAGES = "chat_messages_json"
        private const val KEY_AVATAR_STATE = "avatar_state"
        private const val KEY_PENDING_REPLY_AT = "pending_reply_at"
        private const val KEY_STATE_RESET_AT = "state_reset_at"
        private const val KEY_ONLINE_SEARCH_ENABLED = "online_search_enabled"
        private const val KEY_TTS_PITCH = "tts_pitch"
        private const val KEY_TTS_RATE = "tts_speech_rate"
        private const val KEY_TTS_VOICE_ID = "tts_voice_id"
        private const val KEY_ACTIVATION_FILE_URI = "activation_file_uri"
        private const val KEY_ACTIVATION_STATUS = "activation_status"
        private val SUPPORTED_TEXT_EXTENSIONS = setOf("txt", "md", "csv", "json", "xml", "html", "htm", "log", "docx", "pdf")
        private val SUPPORTED_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
        private val SUPPORTED_TEXT_MIME_TYPES = setOf("text/plain", "text/markdown", "text/csv", "application/json", "application/xml", "text/xml", "text/html", "application/pdf", "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
        private const val MAX_MULTIMODAL_IMAGES_PER_REQUEST = 2
        private const val JSON_CONTENT = "content"
        private const val JSON_TYPE = "type"
        private const val JSON_IS_FROM_USER = "isFromUser"
        private const val HANDLE_WIDTH_DP = 64
        private const val HANDLE_HEIGHT_DP = 76
        private const val DRAG_THRESHOLD_DP = 10
        private const val PANEL_WIDTH_DP = 340
        private const val PANEL_HEIGHT_DP = 560
        private const val PANEL_MARGIN_DP = 8
        private const val MIN_PANEL_HEIGHT_DP = 160
        private const val SPEAKING_CHAT_HEIGHT_DP = 76
    }
}
