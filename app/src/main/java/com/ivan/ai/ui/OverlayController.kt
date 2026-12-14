package com.ivan.ai.ui

import android.content.Context
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.SeekBar
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.IOException
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.ivan.ai.R
import com.ivan.ai.model.AvatarState
import com.ivan.ai.model.ChatMessage
import com.ivan.ai.model.ChatMessageType
import com.ivan.ai.llm.GemmaModelStore
import com.ivan.ai.llm.LocalMemoryStore
import com.ivan.ai.llm.OnlineContextProvider
import com.ivan.ai.llm.GemmaProvider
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
        onRecognized = { recognizedText -> appendRecognizedTextToComposer(recognizedText) },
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
    private var internetMode = preferences.getBoolean(KEY_ONLINE_SEARCH_ENABLED, false)
    private var pitchValue = TtsPitch.normalize(preferences.getFloat(KEY_TTS_PITCH, TtsPitch.DEFAULT))
    private var pendingReplyAt = preferences.getLong(KEY_PENDING_REPLY_AT, 0L)
    private var stateResetAt = preferences.getLong(KEY_STATE_RESET_AT, 0L)
    private var stateResetRunnable: Runnable? = null
    private var speakingLayoutExpanded = false
    private val pendingAttachmentContexts = mutableListOf<String>()
    private val pendingAttachmentMessages = mutableListOf<ChatMessage>()
    private val pendingAttachmentNames = mutableListOf<String>()

    private var downRawX = 0f
    private var downRawY = 0f
    private var downWindowX = 0
    private var downWindowY = 0
    private var isDragging = false

    init {
        voiceController.setPitch(pitchValue)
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
        val clearAttachmentsButton = view.findViewById<Button>(R.id.clearAttachmentsButton)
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
        val importFileButton = view.findViewById<Button>(R.id.importFileButton)
        val activationFileButton = view.findViewById<Button>(R.id.activationFileButton)
        val activationStatus = view.findViewById<TextView>(R.id.activationStatus)
        val pitchSeekBar = view.findViewById<SeekBar>(R.id.pitchSeekBar)
        val pitchValueLabel = view.findViewById<TextView>(R.id.pitchValueLabel)
        val pitchResetButton = view.findViewById<Button>(R.id.pitchResetButton)
        val pitchPreviewButton = view.findViewById<Button>(R.id.pitchPreviewButton)
        val stopOverlayButton = view.findViewById<Button>(R.id.stopOverlayButton)
        val adapter = ChatAdapter(chatMessages, ::openLink, ::submitUserText, ::replayAssistantSpeech)

        recyclerView.layoutManager = LinearLayoutManager(context)
        recyclerView.adapter = adapter

        soundButton.text = soundButtonLabel()
        updateInternetButtonVisual(modeButton)
        activationStatus.text = activationStatusText()
        settingsButton.setOnClickListener {
            settingsPanel.visibility = if (settingsPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        importFileButton.setOnClickListener { launchFilePicker(isActivation = false) }
        clearAttachmentsButton.setOnClickListener {
            pendingAttachmentContexts.clear()
            pendingAttachmentMessages.clear()
            pendingAttachmentNames.clear()
            updatePendingAttachmentUi()
        }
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
        pitchResetButton.setOnClickListener { pitchSeekBar.progress = 25 }
        pitchPreviewButton.setOnClickListener { voiceController.speak(context.getString(R.string.pitch_preview_text)) }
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
            else Toast.makeText(context, R.string.activation_test_mode_notice, Toast.LENGTH_LONG).show()
        }
        microphoneButton.setOnClickListener {
            voiceController.toggleListening()
        }

        sendButton.setOnClickListener {
            sendMessage(input, adapter, recyclerView)
        }
        collapseButton.setOnClickListener { hidePanel() }

        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels
        // The expanded chat is a true full-screen overlay. The floating handle
        // remains available after the user collapses the panel.
        val panelWidth = screenWidth
        val panelHeight = screenHeight
        val panelY = 0

        val params = WindowManager.LayoutParams(
            panelWidth,
            panelHeight,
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
        updatePendingAttachmentUi()
        if (adapter.itemCount > 0) {
            recyclerView.scrollToPosition(adapter.itemCount - 1)
        }
    }

    private fun launchFilePicker(isActivation: Boolean) {
        val intent = Intent(context, com.ivan.ai.MainActivity::class.java).apply {
            action = if (isActivation) com.ivan.ai.service.OverlayImportContract.ACTION_PICK_ACTIVATION
                else com.ivan.ai.service.OverlayImportContract.ACTION_PICK_DOCUMENT
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, R.string.file_picker_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    fun importFile(
        uri: Uri,
        isActivation: Boolean,
        analysisContext: String? = null,
        analysisError: String? = null
    ) {
        val displayName = queryDisplayName(uri)
        if (isActivation) {
            val status = context.getString(R.string.activation_file_pending, displayName)
            preferences.edit().putString(KEY_ACTIVATION_FILE_URI, uri.toString())
                .putString(KEY_ACTIVATION_STATUS, status).apply()
            panelView?.findViewById<TextView>(R.id.activationStatus)?.text = status
            Toast.makeText(context, R.string.activation_not_verified_notice, Toast.LENGTH_LONG).show()
            return
        }
        val mimeType = context.contentResolver.getType(uri).orEmpty()
        val extension = displayName.substringAfterLast('.', "").lowercase()
        if (mimeType.startsWith("image/", ignoreCase = true) || extension in SUPPORTED_IMAGE_EXTENSIONS) {
            val imageContext = when {
                !analysisContext.isNullOrBlank() ->
                    AttachmentPromptContext.imageAnalysis(displayName, analysisContext)
                !analysisError.isNullOrBlank() ->
                    AttachmentPromptContext.imageAnalysisError(displayName, analysisError)
                else -> AttachmentPromptContext.image(displayName)
            }
            pendingAttachmentContexts += imageContext
            pendingAttachmentMessages += ChatMessage(uri.toString(), ChatMessageType.IMAGE, true)
            pendingAttachmentNames += displayName
            updatePendingAttachmentUi()
            val imageNotice = if (analysisContext.isNullOrBlank() && !analysisError.isNullOrBlank()) {
                R.string.image_analysis_failed_notice
            } else {
                R.string.image_draft_notice
            }
            Toast.makeText(context, imageNotice, Toast.LENGTH_LONG).show()
            return
        }

        val isOcrDocument = extension in SUPPORTED_OCR_DOCUMENT_EXTENSIONS ||
            mimeType.equals("application/pdf", ignoreCase = true) ||
            mimeType.equals(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                ignoreCase = true
            )
        if (isOcrDocument) {
            if (analysisContext.isNullOrBlank()) {
                Toast.makeText(
                    context,
                    context.getString(
                        R.string.document_read_error,
                        displayName,
                        analysisError ?: "локальное распознавание не вернуло текст"
                    ),
                    Toast.LENGTH_LONG
                ).show()
                return
            }
            pendingAttachmentContexts += AttachmentPromptContext.document(displayName, analysisContext)
            pendingAttachmentMessages += ChatMessage(
                context.getString(R.string.file_attached_for_next_question, displayName),
                isFromUser = true
            )
            pendingAttachmentNames += displayName
            updatePendingAttachmentUi()
            Toast.makeText(context, R.string.document_analysis_ready, Toast.LENGTH_SHORT).show()
            return
        }

        if (extension !in SUPPORTED_TEXT_EXTENSIONS && mimeType !in SUPPORTED_TEXT_MIME_TYPES) {
            Toast.makeText(context, context.getString(R.string.unsupported_document_format, displayName), Toast.LENGTH_LONG).show()
            return
        }
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_IMPORTED_TEXT_BYTES) throw IOException("Файл превышает лимит 4 КБ")
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: throw IOException("Не удалось открыть файл")
            val text = String(bytes, Charsets.UTF_8).trim()
            if (text.isBlank()) throw IOException("Файл пустой или не содержит UTF-8 текста")
            pendingAttachmentContexts += AttachmentPromptContext.text(displayName, text)
            pendingAttachmentMessages += ChatMessage(
                context.getString(R.string.file_attached_for_next_question, displayName),
                isFromUser = true
            )
            pendingAttachmentNames += displayName
            updatePendingAttachmentUi()
        } catch (error: Exception) {
            Toast.makeText(
                context,
                context.getString(R.string.document_read_error, displayName, error.message ?: "ошибка чтения"),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun queryDisplayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: (uri.lastPathSegment ?: "файл")

    private fun updatePendingAttachmentUi() {
        val label = panelView?.findViewById<TextView>(R.id.pendingAttachmentsLabel) ?: return
        val clearButton = panelView?.findViewById<Button>(R.id.clearAttachmentsButton) ?: return
        val hasAttachments = pendingAttachmentNames.isNotEmpty()
        label.visibility = if (hasAttachments) View.VISIBLE else View.GONE
        clearButton.visibility = if (hasAttachments) View.VISIBLE else View.GONE
        label.text = if (hasAttachments) {
            context.getString(R.string.pending_attachments_label, pendingAttachmentNames.joinToString(", "))
        } else {
            ""
        }
    }

    private fun appendRecognizedTextToComposer(recognizedText: String) {
        handler.post {
            val input = panelView?.findViewById<EditText>(R.id.chatInput)
            if (input == null) {
                Toast.makeText(context, R.string.voice_text_not_added_notice, Toast.LENGTH_LONG).show()
                return@post
            }
            val existing = input.text.toString()
            input.append(if (existing.isBlank()) recognizedText else "\n$recognizedText")
            input.setSelection(input.text.length)
        }
    }

    private fun activationStatusText(): String = preferences.getString(KEY_ACTIVATION_STATUS, null)
        ?: context.getString(R.string.activation_status_default)

    private fun pitchLabel(value: Float): String = String.format(java.util.Locale.US, "%.2f", value)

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
        val (fillColor, strokeColor, description) = when (microphoneUiState) {
            VoiceUiState.STARTING -> Triple(0x66FFC247, android.graphics.Color.rgb(255, 194, 71), "Микрофон: запуск распознавания")
            VoiceUiState.STOPPING -> Triple(0x6699A3AD, android.graphics.Color.rgb(153, 163, 173), "Микрофон: остановка распознавания")
            VoiceUiState.LISTENING -> Triple(0x553BFFF1, android.graphics.Color.rgb(57, 255, 20), "Микрофон активен, идёт прослушивание")
            VoiceUiState.IDLE -> Triple(0x00000000, android.graphics.Color.TRANSPARENT, context.getString(R.string.microphone))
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

    private fun sendMessage(
        input: EditText,
        adapter: ChatAdapter,
        recyclerView: RecyclerView
    ) {
        val message = input.text.toString().trim()
        if (message.isEmpty() && pendingAttachmentMessages.isEmpty()) return

        input.text.clear()
        submitComposerMessage(message)
    }

    private fun submitUserText(message: String) {
        processUserMessage(message, includePendingAttachments = false)
    }

    private fun submitComposerMessage(message: String) {
        processUserMessage(message, includePendingAttachments = true)
    }

    private fun processUserMessage(message: String, includePendingAttachments: Boolean) {
        val hasPendingAttachments = includePendingAttachments && pendingAttachmentMessages.isNotEmpty()
        if (message.isBlank() && !hasPendingAttachments) return

        val attachmentContexts = if (includePendingAttachments) pendingAttachmentContexts.toList() else emptyList()
        val attachmentMessages = if (includePendingAttachments) pendingAttachmentMessages.toList() else emptyList()
        val requestPrompt = AttachmentPromptContext.combine(message, attachmentContexts)
        if (includePendingAttachments) {
            pendingAttachmentContexts.clear()
            pendingAttachmentMessages.clear()
            pendingAttachmentNames.clear()
            updatePendingAttachmentUi()
        }

        val activeRecycler = panelView?.findViewById<RecyclerView>(R.id.chatRecyclerView)
        val activeAdapter = activeRecycler?.adapter as? ChatAdapter
        if (activeAdapter != null) {
            if (message.isNotBlank()) activeAdapter.addMessage(ChatMessage(message, isFromUser = true))
            attachmentMessages.forEach(activeAdapter::addMessage)
            if (activeAdapter.itemCount > 0) activeRecycler.scrollToPosition(activeAdapter.itemCount - 1)
        } else {
            if (message.isNotBlank()) chatMessages.add(ChatMessage(message, isFromUser = true))
            chatMessages.addAll(attachmentMessages)
        }
        persistChatMessages()

        stateResetRunnable?.let(handler::removeCallbacks)
        stateResetRunnable = null
        stateResetAt = 0L
        preferences.edit().remove(KEY_STATE_RESET_AT).apply()

        updateAvatarState(AvatarState.THINKING)
        if (hasPendingAttachments && internetMode) {
            Toast.makeText(context, R.string.attachment_privacy_notice, Toast.LENGTH_LONG).show()
        }
        scheduleDemoReply(
            prompt = requestPrompt,
            allowOnlineSearch = AttachmentPromptContext.allowOnlineSearch(hasPendingAttachments),
            allowMemoryAccess = AttachmentPromptContext.allowMemoryAccess(hasPendingAttachments)
        )
    }

    private fun scheduleDemoReply(
        prompt: String,
        allowOnlineSearch: Boolean = true,
        allowMemoryAccess: Boolean = true
    ) {
        isGeneratingReply = true
        updateStopButtonVisibility()
        pendingReplyAt = 0L
        preferences.edit().remove(KEY_PENDING_REPLY_AT).apply()
        if (prompt.isBlank()) {
            finishAssistantReply(context.getString(R.string.model_generation_failed))
            return
        }
        if (allowMemoryAccess) {
            LocalMemoryStore.captureConversationalFacts(context, prompt)
            LocalMemoryStore.handleExplicitCommand(context, prompt)?.let { memoryReply ->
                isGeneratingReply = false
                finishAssistantReply(memoryReply)
                updateStopButtonVisibility()
                return
            }
        }
        val savedMemoryContext = if (allowMemoryAccess) {
            LocalMemoryStore.contextFor(context, prompt)
        } else {
            null
        }
        GemmaProvider.generate(
            context.applicationContext,
            GemmaModelStore.modelFile(context),
            prompt,
            onlineSearchEnabled = internetMode && allowOnlineSearch,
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

    private fun replayAssistantSpeech(text: String) {
        if (!soundEnabled) {
            Toast.makeText(
                context,
                "Озвучивание выключено. Включите звук в верхней части чата.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        voiceController.speak(text)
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

    private fun modeButtonLabel(): String =
        if (internetMode) context.getString(R.string.mode_internet_test)
        else context.getString(R.string.mode_offline)

    private fun modeButtonDescription(): String =
        if (internetMode) context.getString(R.string.mode_internet_description) +
            " Проверка активации не подключена: это тестовый режим, а не подтверждённая лицензия."
        else context.getString(R.string.mode_offline_description)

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
        private const val KEY_TTS_PITCH = "tts_pitch"
        private const val KEY_ACTIVATION_FILE_URI = "activation_file_uri"
        private const val KEY_ACTIVATION_STATUS = "activation_status"
        private const val MAX_IMPORTED_TEXT_BYTES = 4 * 1024
        private val SUPPORTED_TEXT_EXTENSIONS = setOf("txt", "md", "csv", "json", "xml", "html", "htm", "log")
        private val SUPPORTED_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
        private val SUPPORTED_OCR_DOCUMENT_EXTENSIONS = setOf("pdf", "docx")
        private val SUPPORTED_TEXT_MIME_TYPES = setOf("text/plain", "text/markdown", "text/csv", "application/json", "application/xml", "text/xml", "text/html")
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
