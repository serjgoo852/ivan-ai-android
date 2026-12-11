package com.ivan.ai.ui

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.ivan.ai.R
import com.ivan.ai.model.AvatarState
import com.ivan.ai.model.ChatMessage
import com.ivan.ai.model.ChatMessageType
import com.ivan.ai.llm.GemmaModelStore
import com.ivan.ai.llm.LocalMemoryStore
import com.ivan.ai.llm.GemmaProvider
import com.ivan.ai.llm.OnlineContextProvider
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.hypot

class OverlayController(private val context: Context) {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val inflater = LayoutInflater.from(context)
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private var microphoneButton: Button? = null
    private var stopButton: Button? = null
    private var isGeneratingReply = false
    private var isSpeechPlaying = false
    private var microphoneButtonDefaultBackground: android.graphics.drawable.Drawable? = null
    private var microphoneUiState = VoiceUiState.IDLE
    private val voiceController = VoiceController(
        context = context,
        onRecognized = { recognizedText -> submitUserText(recognizedText) },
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
        onDiagnosticChanged = {
            // Diagnostics remain in Logcat and are intentionally hidden from chat UI.
        },
        onSpeechStateChanged = { speaking ->
            isSpeechPlaying = speaking
            if (speaking) {
                stateResetRunnable?.let(handler::removeCallbacks)
                stateResetRunnable = null
                stateResetAt = 0L
                preferences.edit().remove(KEY_STATE_RESET_AT).apply()
                updateAvatarState(AvatarState.SPEAKING)
            } else if (avatarState == AvatarState.SPEAKING) {
                updateAvatarState(AvatarState.IDLE)
            }
            updateStopButtonVisibility()
        }
    )

    private var handleView: View? = null
    private var handleParams: WindowManager.LayoutParams? = null
    private var panelView: View? = null
    private var panelAttached = false
    private var handleAttached = false
    private var handleIsOnLeft = preferences.getBoolean(KEY_HANDLE_LEFT, false)
    private var handleY = preferences.getInt(KEY_HANDLE_Y, 0)
    private val chatMessages = loadChatMessages()
    private var avatarState = loadAvatarState()
    private var soundEnabled = true
    private var internetMode = preferences.getBoolean(KEY_ONLINE_SEARCH_ENABLED, true)
    private var pendingReplyAt = preferences.getLong(KEY_PENDING_REPLY_AT, 0L)
    private var stateResetAt = preferences.getLong(KEY_STATE_RESET_AT, 0L)
    private var stateResetRunnable: Runnable? = null
    private var speakingLayoutExpanded = false

    private var downRawX = 0f
    private var downRawY = 0f
    private var downWindowX = 0
    private var downWindowY = 0
    private var isDragging = false

    init {
        restorePendingUiState()
    }

    fun showHandle() {
        if (handleAttached) return

        val view = inflater.inflate(R.layout.view_overlay_handle, null)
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

        val view = inflater.inflate(R.layout.view_overlay_panel, null)
        val recyclerView = view.findViewById<RecyclerView>(R.id.chatRecyclerView)
        val input = view.findViewById<EditText>(R.id.chatInput)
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
        val adapter = ChatAdapter(chatMessages) { text -> voiceController.replayOrResume(text) }

        recyclerView.layoutManager = LinearLayoutManager(context)
        recyclerView.adapter = adapter

        soundButton.text = soundButtonLabel()
        updateInternetButtonVisual(modeButton)
        soundButton.setOnClickListener {
            soundEnabled = !soundEnabled
            soundButton.text = soundButtonLabel()
            voiceController.setSpeechEnabled(soundEnabled)
        }
        modeButton.setOnClickListener {
            internetMode = !internetMode
            preferences.edit().putBoolean(KEY_ONLINE_SEARCH_ENABLED, internetMode).apply()
            updateInternetButtonVisual(modeButton)
        }
        microphoneButton.setOnClickListener {
            voiceController.toggleListening()
        }

        sendButton.setOnClickListener {
            sendMessage(input, adapter, recyclerView)
        }
        input.setOnEditorActionListener { _, actionId, event ->
            val enterPressed = event?.let {
                it.keyCode == KeyEvent.KEYCODE_ENTER && it.action == KeyEvent.ACTION_DOWN
            } == true
            if (actionId == EditorInfo.IME_ACTION_SEND || enterPressed) {
                sendMessage(input, adapter, recyclerView)
                true
            } else {
                false
            }
        }
        collapseButton.setOnClickListener { hidePanel() }

        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels
        // Fill the display area; Android status/navigation bars remain system-owned.
        val panelWidth = screenWidth
        val panelHeight = screenHeight
        val panelX = 0
        val panelY = 0

        val params = WindowManager.LayoutParams(
            panelWidth,
            panelHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = panelX
            y = panelY
            softInputMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            } else {
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            }
        }

        var imeAdjustmentApplied = false
        var imeAnimationRunning = false
        var latestImeInsets: WindowInsets? = null
        var originalWindowBottomOnScreen: Int? = null
        var imeApplyPosted = false

        // Keep one stable screen-space reference. view.height/location change after
        // updateViewLayout(), so recalculating the IME top from the resized view
        // would progressively drift on repeated inset dispatches.
        fun applyImeInsets(insets: WindowInsets?) {
            if (insets == null || !panelAttached || panelView !== view) return
            latestImeInsets = insets

            if (insets.isVisible(WindowInsets.Type.ime())) {
                val imeBottom = maxOf(
                    insets.getInsets(WindowInsets.Type.ime()).bottom,
                    insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                )
                if (imeBottom <= 0 || view.height <= 0) return

                if (originalWindowBottomOnScreen == null) {
                    val location = IntArray(2)
                    view.getLocationOnScreen(location)
                    originalWindowBottomOnScreen = location[1] + view.height
                }
                val imeTopOnScreen = (
                    (originalWindowBottomOnScreen ?: return) - imeBottom
                ).coerceAtLeast(0)

                // Preserve the header and input controls; use the 8dp margin only
                // between the panel bottom and the IME top.
                val minimumPanelHeight = dp(MIN_PANEL_HEIGHT_DP)
                val margin = dp(PANEL_MARGIN_DP)
                val targetY = minOf(
                    panelY,
                    (imeTopOnScreen - minimumPanelHeight - margin).coerceAtLeast(0)
                )
                val availableHeight = (imeTopOnScreen - targetY - margin).coerceAtLeast(0)
                val targetHeight = panelHeight.coerceAtMost(availableHeight)

                if (params.y != targetY || params.height != targetHeight) {
                    params.y = targetY
                    params.height = targetHeight
                    windowManager.updateViewLayout(view, params)
                }
                imeAdjustmentApplied = true
            } else if (imeAdjustmentApplied) {
                // Restore once when IME becomes hidden; reset the baseline so the
                // next keyboard session starts from the original, unmodified window.
                if (params.y != panelY || params.height != panelHeight) {
                    params.y = panelY
                    params.height = panelHeight
                    windowManager.updateViewLayout(view, params)
                }
                imeAdjustmentApplied = false
                originalWindowBottomOnScreen = null
            }
        }

        // Never mutate WindowManager geometry from inside an Insets dispatch callback.
        // Coalesce repeated IME callbacks into one main-thread layout update.
        fun scheduleImeInsets(insets: WindowInsets?) {
            if (insets != null) latestImeInsets = insets
            if (imeApplyPosted) return
            imeApplyPosted = true
            view.post {
                imeApplyPosted = false
                if (panelAttached && panelView === view) {
                    applyImeInsets(latestImeInsets ?: view.rootWindowInsets)
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Fallback path: apply insets even if the IME animation callback is not
            // dispatched by a particular overlay/keyboard combination.
            view.setOnApplyWindowInsetsListener { rootView, insets ->
                val systemBars = insets.getInsets(
                    WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
                )
                val left = dp(10)
                val top = dp(10) + systemBars.top
                val right = dp(10)
                // The IME inset already includes the area occupied by the
                // keyboard/navigation strip. Do not reserve the navigation bar twice.
                val bottom = dp(10) + if (insets.isVisible(WindowInsets.Type.ime())) {
                    0
                } else {
                    systemBars.bottom
                }
                if (rootView.paddingLeft != left || rootView.paddingTop != top ||
                    rootView.paddingRight != right || rootView.paddingBottom != bottom
                ) {
                    rootView.setPadding(left, top, right, bottom)
                }
                latestImeInsets = insets
                if (!imeAnimationRunning) scheduleImeInsets(insets)
                insets
            }

            view.setWindowInsetsAnimationCallback(
                object : WindowInsetsAnimation.Callback(
                    WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE
                ) {
                    override fun onPrepare(animation: WindowInsetsAnimation) {
                        super.onPrepare(animation)
                        if ((animation.typeMask and WindowInsets.Type.ime()) != 0) {
                            imeAnimationRunning = true
                        }
                    }

                    override fun onProgress(
                        insets: WindowInsets,
                        runningAnimations: MutableList<WindowInsetsAnimation>
                    ): WindowInsets {
                        // Apply each animation frame through the coalesced View.post path.
                        // This keeps the input row above the moving IME instead of resizing
                        // the overlay only after the keyboard has finished opening.
                        latestImeInsets = insets
                        scheduleImeInsets(insets)
                        return insets
                    }

                    override fun onEnd(animation: WindowInsetsAnimation) {
                        super.onEnd(animation)
                        if ((animation.typeMask and WindowInsets.Type.ime()) == 0) return
                        imeAnimationRunning = false
                        // Prefer the final insets delivered during animation; rootWindowInsets
                        // can still contain the previous visibility state at onEnd.
                        scheduleImeInsets(latestImeInsets ?: view.rootWindowInsets)
                    }
                }
            )
        }

        windowManager.addView(view, params)
        panelView = view
        panelAttached = true
        view.requestApplyInsets()
        updateAvatarState(avatarState)
        if (adapter.itemCount > 0) {
            recyclerView.scrollToPosition(adapter.itemCount - 1)
        }
    }

    private fun updateMicrophoneButtonVisual() {
        val button = microphoneButton ?: return
        val defaultBackground = microphoneButtonDefaultBackground ?: return
        if (microphoneUiState == VoiceUiState.IDLE) {
            button.background = defaultBackground
            button.contentDescription = context.getString(R.string.microphone)
            return
        }

        // Preserve the original teal button and make each STT phase immediately distinguishable.
        val base = defaultBackground.constantState
            ?.newDrawable(context.resources)?.mutate() ?: defaultBackground
        val (fillColor, description) = when (microphoneUiState) {
            VoiceUiState.STARTING -> 0x66FFC247 to "Микрофон: запуск распознавания"
            VoiceUiState.STOPPING -> 0x6699A3AD to "Микрофон: остановка распознавания"
            VoiceUiState.LISTENING -> 0x553BFFF1 to "Микрофон активен, идёт прослушивание"
            VoiceUiState.IDLE -> 0x00000000 to context.getString(R.string.microphone)
        }
        val activeOutline = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()
            setColor(if (microphoneUiState == VoiceUiState.LISTENING) 0x883BFFF1.toInt() else fillColor)
            setStroke(dp(4), 0xFF00E5FF.toInt())
        }
        button.background = LayerDrawable(arrayOf(base, activeOutline))
        button.contentDescription = description
    }

    private fun sendMessage(
        input: EditText,
        adapter: ChatAdapter,
        recyclerView: RecyclerView
    ) {
        val message = input.text.toString().trim()
        if (message.isEmpty()) return

        input.text.clear()
        submitUserText(message)
    }

    private fun submitUserText(message: String) {
        if (message.isBlank()) return

        val activeRecycler = panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)
        val activeAdapter = activeRecycler?.adapter as? ChatAdapter
        if (activeAdapter != null) {
            activeAdapter.addMessage(ChatMessage(message, isFromUser = true))
            activeRecycler.scrollToPosition(activeAdapter.itemCount - 1)
        } else {
            chatMessages.add(ChatMessage(message, isFromUser = true))
        }
        persistChatMessages()

        stateResetRunnable?.let(handler::removeCallbacks)
        stateResetRunnable = null
        stateResetAt = 0L
        preferences.edit().remove(KEY_STATE_RESET_AT).apply()

        updateAvatarState(AvatarState.THINKING)
        scheduleDemoReply()
    }

    private fun scheduleDemoReply() {
        isGeneratingReply = true
        updateStopButtonVisibility()
        pendingReplyAt = 0L
        preferences.edit().remove(KEY_PENDING_REPLY_AT).apply()
        val prompt = chatMessages.lastOrNull { it.isFromUser }?.content
        if (prompt.isNullOrBlank()) {
            isGeneratingReply = false
            finishAssistantReply(context.getString(R.string.model_generation_failed))
            return
        }
        LocalMemoryStore.captureConversationalFacts(context, prompt)
        LocalMemoryStore.handleExplicitCommand(context, prompt)?.let { memoryReply ->
            isGeneratingReply = false
            finishAssistantReply(memoryReply)
            updateStopButtonVisibility()
            return
        }
        OnlineContextProvider.directDeviceTimeAnswer(prompt)?.let { timeAnswer ->
            isGeneratingReply = false
            finishAssistantReply(timeAnswer)
            return
        }
        val savedMemoryContext = LocalMemoryStore.contextFor(context, prompt)
        GemmaProvider.generate(
            context.applicationContext,
            GemmaModelStore.modelFile(context),
            prompt,
            onlineSearchEnabled = internetMode,
            additionalContext = savedMemoryContext
        ) { answer, error ->
            isGeneratingReply = false
            if (answer != null || error != null) {
                finishAssistantReply(answer?.takeIf { it.isNotBlank() } ?: error ?: context.getString(R.string.model_generation_failed))
            }
            updateStopButtonVisibility()
        }
    }

    private fun finishAssistantReply(text: String) {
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

    private fun stopCurrentResponse() {
        GemmaProvider.cancelGeneration()
        isGeneratingReply = false
        voiceController.stopSpeaking()
        isSpeechPlaying = false
        stateResetRunnable?.let(handler::removeCallbacks)
        stateResetRunnable = null
        stateResetAt = 0L
        preferences.edit().remove(KEY_STATE_RESET_AT).apply()
        updateAvatarState(AvatarState.IDLE)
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
        if (savedJson.isNullOrBlank()) {
            return mutableListOf(ChatMessage(context.getString(R.string.welcome_message)))
        }

        return try {
            val jsonArray = JSONArray(savedJson)
            val restoredMessages = mutableListOf<ChatMessage>()
            for (index in 0 until jsonArray.length()) {
                val item = jsonArray.getJSONObject(index)
                val type = runCatching {
                    ChatMessageType.valueOf(item.optString(JSON_TYPE, ChatMessageType.TEXT.name))
                }.getOrDefault(ChatMessageType.TEXT)
                restoredMessages.add(
                    ChatMessage(
                        content = item.optString(JSON_CONTENT),
                        type = type,
                        isFromUser = item.optBoolean(JSON_IS_FROM_USER, false)
                    )
                )
            }
            if (restoredMessages.isEmpty()) {
                mutableListOf(ChatMessage(context.getString(R.string.welcome_message)))
            } else {
                restoredMessages
            }
        } catch (_: Exception) {
            mutableListOf(ChatMessage(context.getString(R.string.welcome_message)))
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
        if (soundEnabled) context.getString(R.string.sound_enabled)
        else context.getString(R.string.sound_disabled)

    private fun modeButtonLabel(): String = when {
        !internetMode -> context.getString(R.string.mode_offline)
        hasValidatedInternet() -> context.getString(R.string.mode_internet)
        else -> context.getString(R.string.mode_no_connection)
    }

    private fun updateInternetButtonVisual(button: Button) {
        val connected = internetMode && hasValidatedInternet()
        button.text = modeButtonLabel()
        button.contentDescription = modeButtonLabel()
        button.setBackgroundResource(
            if (connected) R.drawable.bg_button_teal else R.drawable.bg_button_light
        )
        button.setTextColor(
            context.resources.getColor(
                if (connected) R.color.white else R.color.blue_700,
                context.theme
            )
        )
    }

    private fun hasValidatedInternet(): Boolean {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun updateAvatarState(state: AvatarState) {
        avatarState = state
        preferences.edit().putString(KEY_AVATAR_STATE, state.name).apply()
        handleView?.findViewById<CharacterAvatarView>(R.id.handleAvatar)?.avatarState = state
        panelView?.findViewById<CharacterAvatarView>(R.id.headerAvatar)?.avatarState = state
        panelView?.findViewById<CharacterAvatarView>(R.id.speakingAvatar)?.avatarState = state
        panelView?.findViewById<TextView>(R.id.avatarStateLabel)?.text = when (state) {
            AvatarState.IDLE -> context.getString(R.string.avatar_state_idle)
            AvatarState.LISTENING -> context.getString(R.string.avatar_state_listening)
            AvatarState.THINKING -> context.getString(R.string.avatar_state_thinking)
            AvatarState.SPEAKING -> context.getString(R.string.avatar_state_speaking)
        }
        (panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)?.adapter as? ChatAdapter)
            ?.setAvatarState(state)
        setSpeakingLayoutExpanded(state == AvatarState.SPEAKING)
    }

    private fun setSpeakingLayoutExpanded(expanded: Boolean) {
        val root = panelView as? android.view.ViewGroup ?: return
        val stage = root.findViewById<View>(R.id.avatarStage) ?: return
        val recycler = root.findViewById<RecyclerView>(R.id.chatRecyclerView) ?: return
        if (speakingLayoutExpanded == expanded && stage.visibility == if (expanded) View.VISIBLE else View.GONE) return

        // Apply the single speaking-state layout change immediately; animated
        // relayouts caused visible flicker on the compact floating panel.
        speakingLayoutExpanded = expanded
        stage.visibility = if (expanded) View.VISIBLE else View.GONE
        val stageParams = stage.layoutParams as android.widget.LinearLayout.LayoutParams
        val chatParams = recycler.layoutParams as android.widget.LinearLayout.LayoutParams
        if (expanded) {
            stageParams.height = 0
            stageParams.weight = 1f
            chatParams.height = dp(SPEAKING_CHAT_HEIGHT_DP)
            chatParams.weight = 0f
        } else {
            stageParams.height = 0
            stageParams.weight = 1f
            chatParams.height = 0
            chatParams.weight = 1f
        }
        stage.layoutParams = stageParams
        recycler.layoutParams = chatParams
        recycler.post {
            val count = recycler.adapter?.itemCount ?: 0
            if (count > 0) recycler.scrollToPosition(count - 1)
        }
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
        private const val JSON_CONTENT = "content"
        private const val JSON_TYPE = "type"
        private const val JSON_IS_FROM_USER = "isFromUser"
        private const val HANDLE_WIDTH_DP = 64
        private const val HANDLE_HEIGHT_DP = 76
        private const val DRAG_THRESHOLD_DP = 10
        private const val PANEL_MARGIN_DP = 8
        private const val MIN_PANEL_HEIGHT_DP = 160
        private const val SPEAKING_CHAT_HEIGHT_DP = 76
    }
}
